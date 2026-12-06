package com.example.musicspeed.playback

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import com.example.musicspeed.domain.model.ExportFormat
import com.example.musicspeed.dsp.NativeAudioEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.min

data class ExportConfig(
    val fileName: String,
    val format: ExportFormat,
    val startMs: Double,
    val endMs: Double,
    val bitrateKbps: Int = 256,
    val wavBitDepth: Int = 16,
    val sampleRate: Int = 44100
)

data class ExportOutcome(
    val outputFile: File,
    val sizeBytes: Long
)

object AudioExporter {

    fun isFormatSupported(format: ExportFormat): Boolean {
        return when (format) {
            ExportFormat.WAV -> true
            ExportFormat.M4A -> hasEncoder("audio/mp4a-latm")
            ExportFormat.FLAC -> hasEncoder("audio/flac")
            ExportFormat.OGG -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasEncoder("audio/opus")
            ExportFormat.MP3 -> hasEncoder("audio/mpeg")
        }
    }

    private fun hasEncoder(mime: String): Boolean {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        return list.codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
    }

    fun getExportsDirectory(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        val dir = File(base, "MusicSpeedExports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun exportProcessedAudio(
        context: Context,
        config: ExportConfig,
        onProgress: (Float) -> Unit
    ): ExportOutcome = withContext(Dispatchers.IO) {
        onProgress(0.05f)
        coroutineContext.ensureActive()

        val rendered = NativeAudioEngine.renderOffline(config.startMs, config.endMs)
            ?: throw IllegalStateException("No decoded audio buffer loaded to export.")
        if (rendered.isEmpty()) {
            throw IllegalStateException("Rendered audio buffer is empty.")
        }

        onProgress(0.35f)
        coroutineContext.ensureActive()

        val cleanBaseName = config.fileName
            .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            .trim()
            .ifEmpty { "export_${System.currentTimeMillis()}" }
        val outDir = getExportsDirectory(context)
        val outFile = File(outDir, "$cleanBaseName.${config.format.extension}")

        when (config.format) {
            ExportFormat.WAV -> writeWavFile(outFile, rendered, config.sampleRate, config.wavBitDepth, onProgress)
            ExportFormat.M4A -> encodeWithMediaMuxer(
                outFile = outFile,
                pcmStereo = rendered,
                sampleRate = config.sampleRate,
                mime = "audio/mp4a-latm",
                muxerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                bitrateBps = config.bitrateKbps * 1000,
                onProgress = onProgress
            )
            ExportFormat.OGG -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    throw UnsupportedOperationException("OGG/Opus muxing requires Android 10 (API 29) or newer.")
                }
                encodeWithMediaMuxer(
                    outFile = outFile,
                    pcmStereo = rendered,
                    sampleRate = config.sampleRate,
                    mime = "audio/opus",
                    muxerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG,
                    bitrateBps = config.bitrateKbps * 1000,
                    onProgress = onProgress
                )
            }
            ExportFormat.FLAC -> encodeRawMediaCodec(
                outFile = outFile,
                pcmStereo = rendered,
                sampleRate = config.sampleRate,
                mime = "audio/flac",
                bitrateBps = config.bitrateKbps * 1000,
                onProgress = onProgress
            )
            ExportFormat.MP3 -> {
                if (!hasEncoder("audio/mpeg")) {
                    throw UnsupportedOperationException(
                        "This Android device does not include a system MP3 encoder. Use AAC (.m4a), FLAC, or WAV."
                    )
                }
                encodeRawMediaCodec(
                    outFile = outFile,
                    pcmStereo = rendered,
                    sampleRate = config.sampleRate,
                    mime = "audio/mpeg",
                    bitrateBps = config.bitrateKbps * 1000,
                    onProgress = onProgress
                )
            }
        }

        onProgress(1.0f)
        ExportOutcome(outFile, outFile.length())
    }

    fun writeWavFile(
        outFile: File,
        pcmStereo: FloatArray,
        sampleRate: Int,
        bitDepth: Int = 16,
        onProgress: (Float) -> Unit = {}
    ) {
        val bytesPerSample = if (bitDepth == 24) 3 else 2
        val channels = 2
        val totalFrames = pcmStereo.size / channels
        val dataSize = totalFrames * channels * bytesPerSample
        val byteRate = sampleRate * channels * bytesPerSample
        val blockAlign = channels * bytesPerSample

        BufferedOutputStream(FileOutputStream(outFile), 65536).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray())
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray())
            header.put("fmt ".toByteArray())
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(channels.toShort())
            header.putInt(sampleRate)
            header.putInt(byteRate)
            header.putShort(blockAlign.toShort())
            header.putShort((bytesPerSample * 8).toShort())
            header.put("data".toByteArray())
            header.putInt(dataSize)
            out.write(header.array())

            val chunkSamples = 8192
            val chunkBytes = ByteArray(chunkSamples * bytesPerSample)
            var idx = 0
            while (idx < pcmStereo.size) {
                val count = min(chunkSamples, pcmStereo.size - idx)
                var bOff = 0
                if (bytesPerSample == 2) {
                    for (i in 0 until count) {
                        val s = (pcmStereo[idx + i].coerceIn(-1f, 1f) * 32767f).toInt()
                        chunkBytes[bOff++] = (s and 0xFF).toByte()
                        chunkBytes[bOff++] = ((s shr 8) and 0xFF).toByte()
                    }
                } else {
                    for (i in 0 until count) {
                        val s = (pcmStereo[idx + i].coerceIn(-1f, 1f) * 8388607f).toInt()
                        chunkBytes[bOff++] = (s and 0xFF).toByte()
                        chunkBytes[bOff++] = ((s shr 8) and 0xFF).toByte()
                        chunkBytes[bOff++] = ((s shr 16) and 0xFF).toByte()
                    }
                }
                out.write(chunkBytes, 0, bOff)
                idx += count
                onProgress(0.35f + 0.60f * (idx.toFloat() / pcmStereo.size))
            }
        }
    }

    private suspend fun encodeWithMediaMuxer(
        outFile: File,
        pcmStereo: FloatArray,
        sampleRate: Int,
        mime: String,
        muxerFormat: Int,
        bitrateBps: Int,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createAudioFormat(mime, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            if (mime == "audio/mp4a-latm") {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }

        val codec = MediaCodec.createEncoderByType(mime)
        val muxer = MediaMuxer(outFile.absolutePath, muxerFormat)
        var muxerStarted = false
        var trackIndex = -1

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val totalSamples = pcmStereo.size
            var sampleOffset = 0
            var inputDone = false
            var outputDone = false
            val framesPerSec = sampleRate.toDouble()

            while (!outputDone) {
                coroutineContext.ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        if (sampleOffset >= totalSamples) {
                            val ptsUs = ((sampleOffset / 2) / framesPerSec * 1_000_000.0).toLong()
                            codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val maxSamples = inBuf.capacity() / 2
                            val toWrite = min(maxSamples, totalSamples - sampleOffset)
                            val ptsUs = ((sampleOffset / 2) / framesPerSec * 1_000_000.0).toLong()
                            val shortBuf = inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            for (i in 0 until toWrite) {
                                shortBuf.put((pcmStereo[sampleOffset + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                            }
                            codec.queueInputBuffer(inIdx, 0, toWrite * 2, ptsUs, 0)
                            sampleOffset += toWrite
                            onProgress(0.35f + 0.60f * (sampleOffset.toFloat() / totalSamples))
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(codec.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private suspend fun encodeRawMediaCodec(
        outFile: File,
        pcmStereo: FloatArray,
        sampleRate: Int,
        mime: String,
        bitrateBps: Int,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createAudioFormat(mime, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            if (mime == "audio/flac") {
                setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
            }
        }

        val codec = MediaCodec.createEncoderByType(mime)
        BufferedOutputStream(FileOutputStream(outFile), 65536).use { out ->
            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()

                val info = MediaCodec.BufferInfo()
                val totalSamples = pcmStereo.size
                var sampleOffset = 0
                var inputDone = false
                var outputDone = false
                val bytesTmp = ByteArray(65536)

                while (!outputDone) {
                    coroutineContext.ensureActive()

                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            inBuf.clear()
                            if (sampleOffset >= totalSamples) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val maxSamples = inBuf.capacity() / 2
                                val toWrite = min(maxSamples, totalSamples - sampleOffset)
                                val shortBuf = inBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                for (i in 0 until toWrite) {
                                    shortBuf.put((pcmStereo[sampleOffset + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                                }
                                val ptsUs = ((sampleOffset / 2).toDouble() / sampleRate * 1_000_000.0).toLong()
                                codec.queueInputBuffer(inIdx, 0, toWrite * 2, ptsUs, 0)
                                sampleOffset += toWrite
                                onProgress(0.35f + 0.60f * (sampleOffset.toFloat() / totalSamples))
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val chunk = if (info.size <= bytesTmp.size) bytesTmp else ByteArray(info.size)
                            outBuf.get(chunk, 0, info.size)
                            out.write(chunk, 0, info.size)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        }
    }
}
