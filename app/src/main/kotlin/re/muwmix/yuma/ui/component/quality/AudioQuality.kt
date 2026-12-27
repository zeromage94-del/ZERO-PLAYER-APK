package re.muwmix.yuma.ui.component.quality

import androidx.compose.runtime.Immutable
import re.muwmix.yuma.playback.audio.AudioSignalPathState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Aparência do selo. O texto já diz tudo; a cor só reforça. */
enum class QualityTier { HIGH_RES, LOSSLESS, LOSSY }

/**
 * O formato que toca de verdade, nunca o pedido nas Configurações nem o prometido pelo catálogo.
 * Regras em `docs/redesign/design-system.md`, seção d.
 */
@Immutable
data class AudioQuality(
    val codec: String,
    val bits: Int = 0,
    val sampleRateHz: Int = 0,
    val bitrateKbps: Int = 0,
    val isLossless: Boolean = false,
) {
    val tier: QualityTier
        get() =
            when {
                !isLossless -> QualityTier.LOSSY
                bits >= HIGH_RES_BITS -> QualityTier.HIGH_RES
                else -> QualityTier.LOSSLESS
            }

    /** Lista e mini-player: "FLAC 24-bit", "Opus 160". */
    val shortLabel: String
        get() =
            when {
                isLossless && bits > 0 -> "$codec $bits-bit"
                !isLossless && bitrateKbps > 0 -> "$codec $bitrateKbps"
                else -> codec
            }

    /** Player: "FLAC 24-bit · 96 kHz", "Opus · 160 kbps". */
    fun fullLabel(locale: Locale): String =
        if (isLossless) {
            listOfNotNull(shortLabel, sampleRateHz.takeIf { it > 0 }?.let { formatKhz(it, locale) })
                .joinToString(" · ")
        } else {
            listOfNotNull(codec, bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" }).joinToString(" · ")
        }
}

/** Nulo enquanto não há formato confirmado: nesse caso não existe selo. */
fun audioQualityOf(source: AudioSignalPathState.SourceStage): AudioQuality? =
    audioQualityOf(
        codec = source.codec,
        mimeType = source.mimeType,
        bits = source.bitsPerSample,
        sampleRateHz = source.sampleRateHz,
        bitrateBps = source.bitrateBps,
    )

fun audioQualityOf(
    codec: String,
    mimeType: String = "",
    bits: Int = 0,
    sampleRateHz: Int = 0,
    bitrateBps: Int = 0,
): AudioQuality? {
    val name = codecName(codec) ?: codecName(mimeType.substringAfter('/')) ?: return null
    val lossless = name in LosslessNames
    return AudioQuality(
        codec = name,
        bits = if (lossless) bits.coerceAtLeast(0) else 0,
        sampleRateHz = sampleRateHz.coerceAtLeast(0),
        bitrateKbps = if (lossless) 0 else snapBitrate(bitrateBps),
        isLossless = lossless,
    )
}

private fun codecName(raw: String): String? {
    val value = raw.uppercase(Locale.ROOT)
    return when {
        value.isBlank() || value == "UNKNOWN" -> null
        "ALAC" in value -> "ALAC"
        "FLAC" in value -> "FLAC"
        "WAV" in value || value == "RAW" || value == "PCM" -> "WAV"
        "AIFF" in value -> "AIFF"
        "OPUS" in value -> "Opus"
        "VORBIS" in value || "OGG" in value -> "OGG"
        "AAC" in value || "MP4A" in value || "M4A" in value -> "AAC"
        "MP3" in value || "MPEG" in value -> "MP3"
        else -> null
    }
}

/** Perto de um valor padrão arredonda para ele; fora disso fica o número medido. */
private fun snapBitrate(bps: Int): Int {
    if (bps <= 0) return 0
    val kbps = bps / 1000f
    val standard = StandardBitrates.minBy { abs(it - kbps) }
    return if (abs(standard - kbps) <= standard * SNAP_TOLERANCE) standard else kbps.roundToInt()
}

private fun formatKhz(hz: Int, locale: Locale): String {
    val khz = hz / 1000.0
    return if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(locale, "%.1f kHz", khz)
}

private const val HIGH_RES_BITS = 24
private const val SNAP_TOLERANCE = 0.03f
private val LosslessNames = setOf("FLAC", "ALAC", "WAV", "AIFF")
private val StandardBitrates = listOf(48, 64, 96, 128, 160, 192, 256, 320)
