/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.flaccore.community

import java.util.Locale

data class MonochromeSessionToken(val token: String, val expiresSec: Long)

object MonochromeSessionParser {
    const val MILLIS_THRESHOLD = 10_000_000_000L
    const val DEFAULT_MIN_VALID_MARGIN_SEC = 30L
    val TOKEN_REGEX = Regex("^[0-9]{10}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}$")

    fun parseAndValidate(
        rawToken: String,
        rawExpires: String,
        nowSec: Long = System.currentTimeMillis() / 1000L,
        minMarginSec: Long = DEFAULT_MIN_VALID_MARGIN_SEC,
    ): MonochromeSessionToken? {
        val token = rawToken.trim()
        if (!TOKEN_REGEX.matches(token)) return null
        val expiresSec = normalizeExpirySec(token, rawExpires)
        if (expiresSec <= nowSec + minMarginSec) return null
        return MonochromeSessionToken(token, expiresSec)
    }

    fun normalizeExpirySec(token: String, rawExpires: String): Long {
        val parsed = rawExpires.trim().toLongOrNull()
        return when {
            parsed != null && parsed > MILLIS_THRESHOLD -> parsed / 1000L
            parsed != null && parsed > 0L -> parsed
            else -> token.substringBefore('.').toLongOrNull() ?: 0L
        }
    }
}

data class FlacStreamHeaderInfo(val bitsPerSample: Int, val sampleRateHz: Int) {
    val isHiRes: Boolean get() = bitsPerSample > 16 || sampleRateHz > 48_000
    val shortLabel: String get() = if (isHiRes) "Hi-Res FLAC" else "FLAC"
    val label: String
        get() {
            val rate = if (sampleRateHz % 1000 == 0) {
                "${sampleRateHz / 1000}"
            } else {
                String.format(Locale.US, "%.1f", sampleRateHz / 1000.0)
            }
            return "$shortLabel · $bitsPerSample-bit / $rate kHz"
        }

    companion object {
        fun parse(bytes: ByteArray): FlacStreamHeaderInfo? {
            if (bytes.size < 4 || bytes.copyOfRange(0, 4).decodeToString() != "fLaC") return null
            if (bytes.size < 4 + 4 + 18) return FlacStreamHeaderInfo(16, 44_100)
            val b = bytes.copyOfRange(8, 26).map { it.toInt() and 0xff }
            val sampleRate = (b[10] shl 12) or (b[11] shl 4) or (b[12] shr 4)
            val bits = (((b[12] and 0x01) shl 4) or (b[13] shr 4)) + 1
            return if (sampleRate in 8_000..768_000 && bits in 8..32) {
                FlacStreamHeaderInfo(bits, sampleRate)
            } else {
                FlacStreamHeaderInfo(16, 44_100)
            }
        }
    }
}
