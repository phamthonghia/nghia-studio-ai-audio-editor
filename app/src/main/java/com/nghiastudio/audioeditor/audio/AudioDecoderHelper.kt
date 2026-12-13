package com.nghiastudio.audioeditor.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

object AudioDecoderHelper {

    fun decodeUriToMonoPcm16(
        context: Context,
        uri: Uri,
        outRawPcmFile: File,
        targetSampleRate: Int = 44100
    ): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            } ?: return false

            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return false

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return false
            val srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                targetSampleRate
            }
            val srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else {
                1
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }

            val pcmBuffer = ByteArrayOutputStream()
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inBuf: ByteBuffer? = codec.getInputBuffer(inIndex)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIndex, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                if (outIndex >= 0) {
                    val outBuf: ByteBuffer? = codec.getOutputBuffer(outIndex)
                    if (outBuf != null && bufferInfo.size > 0) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        val chunk = ByteArray(bufferInfo.size)
                        outBuf.get(chunk)
                        val monoShort = extractMonoShort(chunk, srcChannels)
                        for (s in monoShort) {
                            pcmBuffer.write(s.toInt() and 0xFF)
                            pcmBuffer.write((s.toInt() ushr 8) and 0xFF)
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }

            val rawMonoBytes = pcmBuffer.toByteArray()
            if (rawMonoBytes.size < 2) return false

            val resampled = resampleMonoPcm16(rawMonoBytes, srcRate, targetSampleRate)
            outRawPcmFile.parentFile?.mkdirs()
            FileOutputStream(outRawPcmFile).use { fos ->
                fos.write(resampled)
                fos.flush()
            }
            return outRawPcmFile.exists() && outRawPcmFile.length() >= 2
        } catch (_: Exception) {
            return false
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    fun convertWavMonoPcm16ToRaw(wavFile: File, outRawPcmFile: File): Boolean {
        if (!wavFile.exists() || wavFile.length() <= 44) return false
        return try {
            val bytes = wavFile.readBytes()
            var dataOffset = -1
            var dataSize = 0
            var i = 12
            while (i + 8 <= bytes.size) {
                val id = String(bytes, i, 4, Charsets.US_ASCII)
                val sz = ByteBuffer.wrap(bytes, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (id == "data") {
                    dataOffset = i + 8
                    dataSize = sz.coerceAtMost(bytes.size - dataOffset)
                    break
                }
                i += 8 + sz.coerceAtLeast(0) + (sz and 1)
            }
            if (dataOffset < 0 || dataSize <= 0) return false
            outRawPcmFile.parentFile?.mkdirs()
            outRawPcmFile.writeBytes(bytes.copyOfRange(dataOffset, dataOffset + dataSize))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun extractMonoShort(pcm16Bytes: ByteArray, channels: Int): ShortArray {
        val bb = ByteBuffer.wrap(pcm16Bytes).order(ByteOrder.LITTLE_ENDIAN)
        val totalShorts = pcm16Bytes.size / 2
        if (channels <= 1) {
            return ShortArray(totalShorts) { bb.short }
        }
        val frames = totalShorts / channels
        return ShortArray(frames) {
            var sum = 0
            for (c in 0 until channels) {
                sum += bb.short.toInt()
            }
            (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun resampleMonoPcm16(monoBytes: ByteArray, srcRate: Int, dstRate: Int): ByteArray {
        val srcCount = monoBytes.size / 2
        if (srcCount == 0 || srcRate <= 0 || srcRate == dstRate) return monoBytes

        val srcBb = ByteBuffer.wrap(monoBytes).order(ByteOrder.LITTLE_ENDIAN)
        val srcSamples = ShortArray(srcCount) { srcBb.short }

        val dstCount = ((srcCount.toLong() * dstRate.toLong()) / srcRate.toLong()).toInt().coerceAtLeast(1)
        val dstBb = ByteBuffer.allocate(dstCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        val ratio = srcRate.toDouble() / dstRate.toDouble()

        for (i in 0 until dstCount) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcCount - 1)
            val idx1 = (idx0 + 1).coerceIn(0, srcCount - 1)
            val frac = (pos - idx0).toFloat()
            val v = srcSamples[idx0] * (1f - frac) + srcSamples[idx1] * frac
            dstBb.putShort(v.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        return dstBb.array()
    }
}
