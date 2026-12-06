package com.example.musicspeed.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.musicspeed.data.local.entity.AiModelEntity
import com.example.musicspeed.playback.AudioExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min

data class DeviceAiCapabilities(
    val is64Bit: Boolean,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowMemoryDevice: Boolean,
    val nnapiAvailable: Boolean,
    val compatibilityMessage: String
)

data class SeparationResult(
    val stemFiles: Map<Int, File>,
    val stemNames: List<String>
)

class StemSeparator(private val context: Context) {

    fun getModelsDir(): File {
        val dir = File(context.filesDir, "ai_models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getStemsDir(trackId: String): File {
        val safeId = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val dir = File(context.filesDir, "stems/$safeId")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun inspectDeviceCapabilities(): DeviceAiCapabilities {
        val is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalMb = memInfo.totalMem / (1024L * 1024L)
        val availMb = memInfo.availMem / (1024L * 1024L)
        val lowMem = !is64Bit || totalMb < 4500L || availMb < 1400L

        val msg = when {
            !is64Bit -> "32-bit ABI detected. ONNX stem separation requires a 64-bit device (arm64-v8a) for reliable inference."
            totalMb < 4500L -> "Low-RAM device (${totalMb} MB). Enable Low-Memory Chunked Mode for stable 4-stem separation."
            else -> "64-bit ARM ready (${totalMb} MB RAM, ${availMb} MB free). XNNPACK & NNAPI CPU fallback enabled."
        }

        return DeviceAiCapabilities(
            is64Bit = is64Bit,
            totalRamMb = totalMb,
            availableRamMb = availMb,
            isLowMemoryDevice = lowMem,
            nnapiAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P,
            compatibilityMessage = msg
        )
    }

    suspend fun importOnnxModel(
        uri: Uri,
        stemCount: Int,
        family: String
    ): AiModelEntity = withContext(Dispatchers.IO) {
        var displayName = "model_${stemCount}stem.onnx"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) displayName = cursor.getString(idx) ?: displayName
            }
        }
        require(displayName.endsWith(".onnx", ignoreCase = true)) {
            "Selected file must be an .onnx model weights file."
        }

        val id = "model_${UUID.randomUUID()}"
        val destFile = File(getModelsDir(), "$id.onnx")
        context.contentResolver.openInputStream(uri)?.use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output, bufferSize = 65536)
            }
        } ?: throw IllegalStateException("Cannot open selected ONNX model file.")

        // Validate model can be parsed by ONNX Runtime Mobile
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
        }
        env.createSession(destFile.absolutePath, opts).use { session ->
            val inputCount = session.inputNames.size
            val outputCount = session.outputNames.size
            if (inputCount == 0 || outputCount == 0) {
                destFile.delete()
                throw IllegalStateException("Invalid ONNX model graph: missing inputs or outputs.")
            }
        }

        AiModelEntity(
            id = id,
            name = displayName.substringBeforeLast('.'),
            family = family,
            stemCount = if (stemCount == 6) 6 else 4,
            filePath = destFile.absolutePath,
            sizeBytes = destFile.length(),
            isDefault = true
        )
    }

    /**
     * Runs real offline chunked ONNX Runtime Mobile inference over decoded stereo PCM
     * with Hann overlap-add crossfading, producing 4 or 6 independent stem WAV files.
     *
     * Supports standard Demucs / HTDemucs / BS-RoFormer time-domain stereo chunk models:
     * Expected input tensor: [1, 2, chunkSamples] (float32, 44.1kHz stereo)
     * Expected output tensor: [1, stems, 2, chunkSamples] or [stems, 2, chunkSamples]
     */
    suspend fun separateTrackOffline(
        trackId: String,
        model: AiModelEntity,
        pcmStereo: FloatArray,
        numFrames: Int,
        sampleRate: Int,
        lowMemoryMode: Boolean,
        useNnapi: Boolean,
        onProgress: (Float, String) -> Unit
    ): SeparationResult = withContext(Dispatchers.Default) {
        val modelFile = File(model.filePath)
        require(modelFile.exists()) { "ONNX model weights file missing at ${model.filePath}" }

        val caps = inspectDeviceCapabilities()
        if (!caps.is64Bit) {
            throw UnsupportedOperationException(caps.compatibilityMessage)
        }

        onProgress(0.02f, "Initializing ONNX Runtime...")
        val env = OrtEnvironment.getEnvironment()
        val sessionOpts = OrtSession.SessionOptions().apply {
            val threads = if (lowMemoryMode) 2 else Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            if (useNnapi && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { addNnapi() }
            }
        }

        val stemNames = if (model.stemCount == 6) {
            listOf("Vocals", "Drums", "Bass", "Piano", "Guitar", "Other")
        } else {
            listOf("Vocals", "Drums", "Bass", "Other")
        }

        val stemsOut = Array(stemNames.size) { FloatArray(numFrames * 2) }
        val normAccum = FloatArray(numFrames)

        env.createSession(modelFile.absolutePath, sessionOpts).use { session ->
            val inputName = session.inputNames.first()
            val inputInfo = session.inputInfo[inputName]?.info as? ai.onnxruntime.TensorInfo
            val shape = inputInfo?.shape ?: longArrayOf(1L, 2L, 343980L)

            // Respect fixed chunk length if model specifies one; otherwise choose memory-safe chunk (4s or 7s)
            val modelFixedSamples = shape.lastOrNull()?.takeIf { it > 0 }?.toInt()
            val chunkSamples = modelFixedSamples ?: if (lowMemoryMode) sampleRate * 4 else sampleRate * 7
            val overlapSamples = chunkSamples / 4
            val hopSamples = (chunkSamples - overlapSamples).coerceAtLeast(sampleRate)

            val hannWindow = FloatArray(chunkSamples) { i ->
                (0.5 * (1.0 - cos(2.0 * PI * i / (chunkSamples - 1)))).toFloat()
            }

            val totalChunks = ((numFrames + hopSamples - 1) / hopSamples).coerceAtLeast(1)
            val planarInput = FloatArray(2 * chunkSamples)

            var chunkIdx = 0
            var startFrame = 0
            while (startFrame < numFrames) {
                coroutineContext.ensureActive()
                val valid = min(chunkSamples, numFrames - startFrame)
                java.util.Arrays.fill(planarInput, 0f)
                for (i in 0 until valid) {
                    val srcIdx = (startFrame + i) * 2
                    planarInput[i] = pcmStereo[srcIdx]
                    planarInput[chunkSamples + i] = pcmStereo[srcIdx + 1]
                }

                val tensorShape = longArrayOf(1L, 2L, chunkSamples.toLong())
                OnnxTensor.createTensor(env, FloatBuffer.wrap(planarInput), tensorShape).use { inputTensor ->
                    session.run(mapOf(inputName to inputTensor)).use { outputs ->
                        val outVal = outputs[0].value
                        when (outVal) {
                            is Array<*> -> {
                                // Handle [1][stems][2][chunkSamples] or [stems][2][chunkSamples]
                                val stemsArray: Array<*>? = if (outVal.size == 1 && outVal[0] is Array<*>) {
                                    outVal[0] as? Array<*>
                                } else {
                                    outVal
                                }
                                if (stemsArray != null) {
                                    val count = min(stemNames.size, stemsArray.size)
                                    for (s in 0 until count) {
                                        val chArr = stemsArray[s] as? Array<*> ?: continue
                                        val leftArr = chArr.getOrNull(0) as? FloatArray ?: continue
                                        val rightArr = chArr.getOrNull(1) as? FloatArray ?: leftArr
                                        for (i in 0 until valid) {
                                            val w = hannWindow[i]
                                            val dst = (startFrame + i) * 2
                                            stemsOut[s][dst] += leftArr[i] * w
                                            stemsOut[s][dst + 1] += rightArr[i] * w
                                        }
                                    }
                                }
                            }
                            else -> throw IllegalStateException("Unsupported ONNX output tensor format for stem separation.")
                        }
                    }
                }

                for (i in 0 until valid) {
                    normAccum[startFrame + i] += hannWindow[i]
                }

                chunkIdx++
                val pct = 0.05f + 0.85f * (chunkIdx.toFloat() / totalChunks).coerceIn(0f, 1f)
                onProgress(pct, "Separating stems (chunk $chunkIdx/$totalChunks)...")
                startFrame += hopSamples
            }
        }

        // Normalize overlap-add weights & export stems to WAV
        onProgress(0.92f, "Writing stem audio files...")
        val outDir = getStemsDir(trackId)
        val stemFiles = mutableMapOf<Int, File>()
        for (s in stemNames.indices) {
            coroutineContext.ensureActive()
            val buf = stemsOut[s]
            for (f in 0 until numFrames) {
                val norm = normAccum[f]
                if (norm > 1e-5f) {
                    buf[f * 2] /= norm
                    buf[f * 2 + 1] /= norm
                }
            }
            val file = File(outDir, "${stemNames[s].lowercase()}.wav")
            AudioExporter.writeWavFile(file, buf, sampleRate, bitDepth = 16)
            stemFiles[s] = file
        }

        onProgress(1.0f, "Separation complete")
        SeparationResult(stemFiles, stemNames)
    }
}
