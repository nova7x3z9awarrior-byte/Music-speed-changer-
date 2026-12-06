package com.example.musicspeed.playback

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

enum class RecordingStatus {
    IDLE,
    RECORDING,
    PAUSED
}

data class RecorderUiState(
    val status: RecordingStatus = RecordingStatus.IDLE,
    val elapsedMs: Long = 0L,
    val levelAmplitude: Float = 0f,
    val inputGain: Float = 1.0f,
    val outputFormat: String = "WAV",
    val lastSavedFile: File? = null
)

class AudioRecorderManager(private val context: Context) {
    private val _state = MutableStateFlow(RecorderUiState())
    val state: StateFlow<RecorderUiState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null
    private var activeFile: File? = null
    private var totalPcmBytesWritten = 0L
    private var accumulatedMs = 0L
    private var segmentStartTimeMs = 0L

    fun getRecordingsDir(): File {
        val dir = File(context.filesDir, "recordings")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun setOutputFormat(format: String) {
        if (_state.value.status == RecordingStatus.IDLE) {
            _state.value = _state.value.copy(outputFormat = format)
        }
    }

    fun setInputGain(gain: Float) {
        _state.value = _state.value.copy(inputGain = gain.coerceIn(0.1f, 3.0f))
    }

    @SuppressLint("MissingPermission")
    fun startRecording(fileName: String) {
        if (_state.value.status != RecordingStatus.IDLE) return

        val sampleRate = 44100
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return
        }

        val cleanName = fileName.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim()
            .ifEmpty { "Rec_${System.currentTimeMillis()}" }
        val wavFile = File(getRecordingsDir(), "$cleanName.wav")
        activeFile = wavFile
        totalPcmBytesWritten = 0L
        accumulatedMs = 0L

        // Reserve 44-byte WAV header
        RandomAccessFile(wavFile, "rw").use { raf ->
            raf.setLength(0)
            raf.write(ByteArray(44))
        }

        audioRecord = recorder
        recorder.startRecording()
        segmentStartTimeMs = System.currentTimeMillis()
        _state.value = _state.value.copy(
            status = RecordingStatus.RECORDING,
            elapsedMs = 0L,
            levelAmplitude = 0f
        )

        captureJob = scope.launch {
            val shortBuf = ShortArray(minBuf / 2)
            val byteBuf = ByteArray(shortBuf.size * 2)
            RandomAccessFile(wavFile, "rw").use { raf ->
                raf.seek(44L)
                while (isActive && _state.value.status != RecordingStatus.IDLE) {
                    if (_state.value.status == RecordingStatus.PAUSED) {
                        delay(40)
                        continue
                    }
                    val read = recorder.read(shortBuf, 0, shortBuf.size)
                    if (read > 0) {
                        val gain = _state.value.inputGain
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val scaled = (shortBuf[i] * gain).toInt().coerceIn(-32768, 32767)
                            val norm = scaled / 32768.0
                            sumSq += norm * norm
                            byteBuf[i * 2] = (scaled and 0xFF).toByte()
                            byteBuf[i * 2 + 1] = ((scaled shr 8) and 0xFF).toByte()
                        }
                        raf.write(byteBuf, 0, read * 2)
                        totalPcmBytesWritten += read * 2L
                        val rms = sqrt(sumSq / read).toFloat().coerceIn(0f, 1f)
                        val elapsed = accumulatedMs + (System.currentTimeMillis() - segmentStartTimeMs)
                        _state.value = _state.value.copy(
                            elapsedMs = elapsed,
                            levelAmplitude = rms
                        )
                    }
                }
            }
        }
    }

    fun pauseRecording() {
        if (_state.value.status != RecordingStatus.RECORDING) return
        accumulatedMs += (System.currentTimeMillis() - segmentStartTimeMs)
        _state.value = _state.value.copy(status = RecordingStatus.PAUSED, levelAmplitude = 0f)
    }

    fun resumeRecording() {
        if (_state.value.status != RecordingStatus.PAUSED) return
        segmentStartTimeMs = System.currentTimeMillis()
        _state.value = _state.value.copy(status = RecordingStatus.RECORDING)
    }

    suspend fun stopAndSave(finalName: String? = null): File? = withContext(Dispatchers.IO) {
        val prevStatus = _state.value.status
        if (prevStatus == RecordingStatus.IDLE) return@withContext null

        _state.value = _state.value.copy(status = RecordingStatus.IDLE, levelAmplitude = 0f)
        captureJob?.cancelAndJoin()
        captureJob = null

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        val rawWav = activeFile ?: return@withContext null
        finalizeWavHeader(rawWav, 44100, 1, totalPcmBytesWritten.toInt())

        val targetBase = finalName?.replace(Regex("[^a-zA-Z0-9._ -]"), "_")?.trim()?.takeIf { it.isNotEmpty() }
        val finalWav = if (targetBase != null && "$targetBase.wav" != rawWav.name) {
            val dest = File(getRecordingsDir(), "$targetBase.wav")
            if (rawWav.renameTo(dest)) dest else rawWav
        } else {
            rawWav
        }

        val finalOutput = if (_state.value.outputFormat == "M4A" && AudioExporter.isFormatSupported(com.example.musicspeed.domain.model.ExportFormat.M4A)) {
            val decoded = AudioDecoder.decodeToStereoFloat(context, android.net.Uri.fromFile(finalWav).toString())
            val m4aFile = File(getRecordingsDir(), "${finalWav.nameWithoutExtension}.m4a")
            // Convert WAV to M4A cleanly via MediaMuxer/MediaCodec
            val pcm = decoded.pcmStereo
            val expDir = finalWav.parentFile!!
            val out = convertWavToM4a(m4aFile, pcm, 44100)
            if (out != null) {
                finalWav.delete()
                out
            } else finalWav
        } else {
            finalWav
        }

        activeFile = null
        _state.value = _state.value.copy(lastSavedFile = finalOutput, elapsedMs = 0L)
        finalOutput
    }

    private fun finalizeWavHeader(file: File, sampleRate: Int, channels: Int, dataSize: Int) {
        val byteRate = sampleRate * channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray())
        header.putInt(dataSize)
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0L)
            raf.write(header.array())
        }
    }

    private suspend fun convertWavToM4a(outFile: File, pcmStereo: FloatArray, sampleRate: Int): File? {
        return runCatching {
            val codec = android.media.MediaCodec.createEncoderByType("audio/mp4a-latm")
            val format = android.media.MediaFormat.createAudioFormat("audio/mp4a-latm", sampleRate, 2).apply {
                setInteger(android.media.MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(android.media.MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            }
            val muxer = android.media.MediaMuxer(outFile.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var started = false
            var track = -1
            try {
                codec.configure(format, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                val info = android.media.MediaCodec.BufferInfo()
                var offset = 0
                var inDone = false
                var outDone = false
                while (!outDone) {
                    if (!inDone) {
                        val iIdx = codec.dequeueInputBuffer(10_000)
                        if (iIdx >= 0) {
                            val buf = codec.getInputBuffer(iIdx)!!
                            buf.clear()
                            if (offset >= pcmStereo.size) {
                                codec.queueInputBuffer(iIdx, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inDone = true
                            } else {
                                val count = minOf(buf.capacity() / 2, pcmStereo.size - offset)
                                val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                for (i in 0 until count) {
                                    sb.put((pcmStereo[offset + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                                }
                                val pts = ((offset / 2).toDouble() / sampleRate * 1_000_000.0).toLong()
                                codec.queueInputBuffer(iIdx, 0, count * 2, pts, 0)
                                offset += count
                            }
                        }
                    }
                    val oIdx = codec.dequeueOutputBuffer(info, 10_000)
                    if (oIdx == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && !started) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        started = true
                    } else if (oIdx >= 0) {
                        val ob = codec.getOutputBuffer(oIdx)
                        if (ob != null && info.size > 0 && (info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            if (!started) {
                                track = muxer.addTrack(codec.outputFormat)
                                muxer.start()
                                started = true
                            }
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            muxer.writeSampleData(track, ob, info)
                        }
                        codec.releaseOutputBuffer(oIdx, false)
                        if ((info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
                if (started) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
            outFile
        }.getOrNull()
    }
}
