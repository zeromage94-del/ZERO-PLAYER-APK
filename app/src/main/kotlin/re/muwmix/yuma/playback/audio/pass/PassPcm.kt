/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import re.muwmix.yuma.playback.audio.AudioDecoderPolicy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToLong

@UnstableApi
internal object PassPcm {

    val Encodings = setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT)

    fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        else -> 4
    }

    /** Profundidade exata do arquivo (STREAMINFO do FLAC / config do ALAC) quando o container informa. */
    fun sourceBits(encoding: Int, source: Format?): Int =
        AudioDecoderPolicy.sourceBitDepth(source) ?: sourceBits(encoding, source?.pcmEncoding)

    fun sourceBits(encoding: Int, fileEncoding: Int?): Int = when (fileEncoding) {
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_24BIT -> 24
        C.ENCODING_PCM_32BIT -> 32
        else -> when (encoding) {
            C.ENCODING_PCM_16BIT -> 16
            C.ENCODING_PCM_32BIT -> 32
            else -> 24
        }
    }

    fun convert(
        input: ByteBuffer,
        encoding: Int,
        channels: Int,
        sourceBits: Int,
        outBits: Int,
        output: ByteBuffer,
        muted: Boolean,
        outChannels: Int = channels,
        gain: Float = 1f,
    ): Boolean {
        input.order(ByteOrder.LITTLE_ENDIAN)
        output.order(ByteOrder.LITTLE_ENDIAN)
        val inBytes = bytesPerSample(encoding)
        // Upmix lossless Mono -> Estéreo (L = R) para DACs que só expõem 2 canais.
        val copies = if (channels == 1 && outChannels == 2) 2 else 1
        val frames = minOf(input.remaining() / (inBytes * channels), output.remaining() / (outBits / 8 * channels * copies))
        val samples = frames * channels
        val floatScale = (1L shl (minOf(sourceBits, 24) - 1)).toDouble()
        val floatShift = 32 - minOf(sourceBits, 24)
        val clampedGain = gain.coerceIn(0f, 1f)
        val effectivelyMuted = muted || clampedGain <= 0.0001f
        // Som Puro bit-clean: em ganho 1.0 (>= 0.9999f) nenhuma multiplicação toca as amostras PCM.
        val applyGain = !effectivelyMuted && clampedGain < 0.9999f
        val gainDouble = clampedGain.toDouble()
        var exact = !applyGain
        repeat(samples) {
            val sample = when (encoding) {
                C.ENCODING_PCM_16BIT -> input.short.toInt() shl 16
                C.ENCODING_PCM_24BIT -> {
                    val low = input.get().toInt() and 0xff
                    val mid = input.get().toInt() and 0xff
                    val high = input.get().toInt()
                    ((high shl 16) or (mid shl 8) or low) shl 8
                }
                C.ENCODING_PCM_32BIT -> input.int
                else -> {
                    val value = input.float.toDouble()
                    if (!value.isFinite()) {
                        0
                    } else {
                        val step = (value * floatScale).roundToLong().coerceIn(-floatScale.toLong(), floatScale.toLong() - 1)
                        if (exact && abs(value * floatScale - step) > 1e-3) exact = false
                        step.toInt() shl floatShift
                    }
                }
            }
            val finalSample =
                when {
                    effectivelyMuted -> 0
                    applyGain ->
                        (sample.toDouble() * gainDouble)
                            .roundToLong()
                            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                            .toInt()
                    else -> sample
                }
            repeat(copies) { put(output, finalSample, outBits) }
        }
        return exact
    }

    /** O transporte aberto com [transportChannels] consegue tocar uma fonte de [sourceChannels]? */
    fun canCarry(sourceChannels: Int, transportChannels: Int): Boolean =
        sourceChannels == transportChannels || (sourceChannels == 1 && transportChannels == 2)

    private fun put(output: ByteBuffer, sample: Int, bits: Int) {
        when (bits) {
            16 -> output.putShort((sample shr 16).toShort())
            24 -> {
                output.put((sample shr 8).toByte())
                output.put((sample shr 16).toByte())
                output.put((sample shr 24).toByte())
            }
            else -> output.putInt(sample)
        }
    }
}
