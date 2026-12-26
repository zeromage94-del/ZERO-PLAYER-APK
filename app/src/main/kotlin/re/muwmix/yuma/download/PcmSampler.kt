package re.muwmix.yuma.download

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodifica um trecho (do meio da faixa, ~12 s, mono) para a análise espectral.
 * Usa o decodificador do próprio Android; nada é gravado.
 */
object PcmSampler {
    data class Sample(val samples: FloatArray, val sampleRate: Int)

    internal const val MIN_SAMPLE_RATE = 8_000
    internal const val MAX_SAMPLE_RATE = 384_000
    internal const val MIN_CHANNELS = 1
    internal const val MAX_CHANNELS = 8
    internal const val MIN_SECONDS = 1
    internal const val MAX_SECONDS = 60
    internal const val MAX_TARGET_SAMPLES = 4_800_000

    internal const val PCM_16BIT = AudioFormat.ENCODING_PCM_16BIT
    internal const val PCM_FLOAT = AudioFormat.ENCODING_PCM_FLOAT
    // Constantes do Android 12+ (API 31): AudioFormat.ENCODING_PCM_24BIT_PACKED e ENCODING_PCM_32BIT.
    internal const val PCM_24BIT_PACKED = 21
    internal const val PCM_32BIT = 22

    internal fun computeTargetSamples(sampleRate: Int, channels: Int, seconds: Int): Int? {
        if (sampleRate !in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE) return null
        if (channels !in MIN_CHANNELS..MAX_CHANNELS) return null
        if (seconds !in MIN_SECONDS..MAX_SECONDS) return null
        val requested = sampleRate.toLong() * seconds.toLong()
        if (requested <= 0L) return null
        return requested.coerceAtMost(MAX_TARGET_SAMPLES.toLong()).toInt()
    }

    /**
     * Converte um buffer PCM little-endian para mono float [-1f, 1f].
     * Retorna a quantidade de frames escritos em [out] a partir de [offset], ou -1 se o encoding for desconhecido.
     */
    internal fun decodePcmChunk(
        buf: ByteBuffer,
        encoding: Int,
        channels: Int,
        out: FloatArray,
        offset: Int,
        target: Int,
    ): Int {
        if (channels !in MIN_CHANNELS..MAX_CHANNELS) return -1
        val limit = target.coerceAtMost(out.size)
        if (offset >= limit) return 0
        var written = 0
        val invChannels = 1f / channels
        when (encoding) {
            PCM_16BIT -> {
                buf.order(ByteOrder.LITTLE_ENDIAN)
                val frameBytes = channels * 2
                while (buf.remaining() >= frameBytes && offset + written < limit) {
                    var sum = 0f
                    repeat(channels) { sum += buf.getShort() / 32_768f }
                    out[offset + written] = sum * invChannels
                    written++
                }
            }

            PCM_FLOAT -> {
                buf.order(ByteOrder.LITTLE_ENDIAN)
                val frameBytes = channels * 4
                while (buf.remaining() >= frameBytes && offset + written < limit) {
                    var sum = 0f
                    repeat(channels) { sum += buf.getFloat() }
                    out[offset + written] = sum * invChannels
                    written++
                }
            }

            PCM_24BIT_PACKED -> {
                val frameBytes = channels * 3
                while (buf.remaining() >= frameBytes && offset + written < limit) {
                    var sum = 0f
                    repeat(channels) {
                        val b0 = buf.get().toInt() and 0xFF
                        val b1 = buf.get().toInt() and 0xFF
                        val b2 = buf.get().toInt()
                        val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                        sum += sample24 / 8_388_608f
                    }
                    out[offset + written] = sum * invChannels
                    written++
                }
            }

            PCM_32BIT -> {
                buf.order(ByteOrder.LITTLE_ENDIAN)
                val frameBytes = channels * 4
                while (buf.remaining() >= frameBytes && offset + written < limit) {
                    var sum = 0.0
                    repeat(channels) {
                        sum += buf.getInt().toDouble() / 2_147_483_648.0
                    }
                    out[offset + written] = (sum * invChannels).toFloat()
                    written++
                }
            }

            else -> return -1
        }
        return written
    }

    fun decode(context: Context, file: File?, uri: Uri?, seconds: Int = 12): Sample? {
        if (seconds !in MIN_SECONDS..MAX_SECONDS) return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            when {
                file != null -> extractor.setDataSource(file.absolutePath)
                uri != null -> extractor.setDataSource(context, uri, null)
                else -> return null
            }
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            if (!format.containsKey(MediaFormat.KEY_SAMPLE_RATE) || !format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                return null
            }
            var sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var target = computeTargetSamples(sr, channels, seconds) ?: return null
            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                val durUs = format.getLong(MediaFormat.KEY_DURATION)
                extractor.seekTo((durUs / 2 - seconds * 500_000L).coerceAtLeast(0), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            var out = FloatArray(target)
            var filled = 0
            var inputDone = false
            val info = MediaCodec.BufferInfo()
            var outEncoding = PCM_16BIT
            var idle = 0
            while (filled < target && idle < 200) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: return null
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outEncoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            val newSr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (newSr !in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE) return null
                            sr = newSr
                        }
                        if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            val newCh = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            if (newCh !in MIN_CHANNELS..MAX_CHANNELS) return null
                            channels = newCh
                        }
                        val updatedTarget = computeTargetSamples(sr, channels, seconds) ?: return null
                        if (filled == 0 && updatedTarget != out.size) {
                            target = updatedTarget
                            out = FloatArray(target)
                        } else if (updatedTarget < target) {
                            target = updatedTarget
                        }
                    }
                    outIdx >= 0 -> {
                        idle = 0
                        val written = try {
                            val buf = codec.getOutputBuffer(outIdx) ?: return null
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            decodePcmChunk(buf, outEncoding, channels, out, filled, target)
                        } finally {
                            codec.releaseOutputBuffer(outIdx, false)
                        }
                        if (written < 0) return null
                        filled += written
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    else -> idle++
                }
            }
            Sample(out.copyOf(filled), sr)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }
}
