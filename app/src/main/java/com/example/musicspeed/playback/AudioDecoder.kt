package com.example.musicspeed.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DecodedAudio(
    val pcmStereo: FloatArray,
    val numFrames: Int,
    val sampleRate: Int,
    val durationMs: Long
)

object AudioDecoder {
    private const val TARGET_SAMPLE_RATE = 44100

    suspend fun decodeToStereoFloat(
        context: Context,
        uriString: String,
        targetSampleRate: Int = TARGET_SAMPLE_RATE
    ): DecodedAudio = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val extractor = MediaExtractor()
        try {
            if (uri.scheme == "file" && uri.path != null) {
                extractor.setDataSource(uri.path!!)
            } else {
                extractor.setDataSource(context, uri, null)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            require(audioTrackIndex >= 0 && inputFormat != null) { "No audio track found in file" }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            var srcSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else targetSampleRate
            var srcChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val estFrames = if (durationUs > 0) {
                ((durationUs / 1_000_000.0) * srcSampleRate).toInt().coerceAtLeast(4096)
            } else 44100 * 30

            var rawStereo = FloatArray(min(estFrames * 2, 44100 * 2 * 600))
            var rawFramesWritten = 0

            fun appendStereoSamples(src: FloatArray, frames: Int) {
                val needed = (rawFramesWritten + frames) * 2
                if (needed > rawStereo.size) {
                    val newCap = max(needed, rawStereo.size * 2)
                    rawStereo = rawStereo.copyOf(newCap)
                }
                System.arraycopy(src, 0, rawStereo, rawFramesWritten * 2, frames * 2)
                rawFramesWritten += frames
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var tempStereo = FloatArray(16384)

            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val totalShorts = shortBuf.remaining()
                                val frames = totalShorts / max(1, srcChannels)
                                if (tempStereo.size < frames * 2) {
                                    tempStereo = FloatArray(frames * 2)
                                }
                                if (srcChannels == 1) {
                                    for (f in 0 until frames) {
                                        val s = shortBuf.get() / 32768.0f
                                        tempStereo[f * 2] = s
                                        tempStereo[f * 2 + 1] = s
                                    }
                                } else {
                                    for (f in 0 until frames) {
                                        val l = shortBuf.get() / 32768.0f
                                        val r = shortBuf.get() / 32768.0f
                                        for (c in 2 until srcChannels) shortBuf.get()
                                        tempStereo[f * 2] = l
                                        tempStereo[f * 2 + 1] = r
                                    }
                                }
                                appendStereoSamples(tempStereo, frames)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFmt = codec.outputFormat
                            if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                srcSampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                srcChannels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            val trimmed = rawStereo.copyOf(rawFramesWritten * 2)
            val finalPcm = if (srcSampleRate != targetSampleRate && rawFramesWritten > 2) {
                resampleLinearStereo(trimmed, rawFramesWritten, srcSampleRate, targetSampleRate)
            } else {
                trimmed
            }
            val finalFrames = finalPcm.size / 2
            val finalDurationMs = ((finalFrames.toDouble() / targetSampleRate.toDouble()) * 1000.0).toLong()
            DecodedAudio(finalPcm, finalFrames, targetSampleRate, finalDurationMs)
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun resampleLinearStereo(src: FloatArray, srcFrames: Int, srcRate: Int, dstRate: Int): FloatArray {
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val dstFrames = max(1, (srcFrames / ratio).toInt())
        val out = FloatArray(dstFrames * 2)
        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = min(srcFrames - 1, idx0 + 1)
            val frac = (pos - idx0).toFloat()
            out[i * 2] = src[idx0 * 2] * (1f - frac) + src[idx1 * 2] * frac
            out[i * 2 + 1] = src[idx0 * 2 + 1] * (1f - frac) + src[idx1 * 2 + 1] * frac
        }
        return out
    }

    fun computeWaveformPeaks(pcmStereo: FloatArray, numFrames: Int, targetPeaks: Int = 720): FloatArray {
        if (numFrames <= 0 || targetPeaks <= 0) return FloatArray(0)
        val peaks = FloatArray(targetPeaks)
        val framesPerBin = max(1.0, numFrames.toDouble() / targetPeaks.toDouble())
        for (b in 0 until targetPeaks) {
            val start = (b * framesPerBin).toInt().coerceIn(0, numFrames - 1)
            val end = ((b + 1) * framesPerBin).toInt().coerceIn(start + 1, numFrames)
            val step = max(1, (end - start) / 64)
            var peak = 0f
            var idx = start
            while (idx < end) {
                val amp = max(abs(pcmStereo[idx * 2]), abs(pcmStereo[idx * 2 + 1]))
                if (amp > peak) peak = amp
                idx += step
            }
            peaks[b] = peak.coerceIn(0f, 1f)
        }
        return peaks
    }

    fun savePeaksToFile(file: File, peaks: FloatArray) {
        file.parentFile?.mkdirs()
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(peaks.size)
            for (p in peaks) out.writeFloat(p)
        }
    }

    fun loadPeaksFromFile(file: File): FloatArray? {
        if (!file.exists()) return null
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { inp ->
                val count = inp.readInt().coerceIn(0, 10000)
                FloatArray(count) { inp.readFloat() }
            }
        }.getOrNull()
    }

    suspend fun extractAlbumArt(context: Context, uriString: String): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file" && uri.path != null) {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            val bytes = retriever.embeddedPicture ?: return@withContext null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var sampleSize = 1
            while (opts.outWidth / sampleSize > 512 || opts.outHeight / sampleSize > 512) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
