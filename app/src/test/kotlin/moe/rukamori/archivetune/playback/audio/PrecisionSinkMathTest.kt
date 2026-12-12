package moe.rukamori.archivetune.playback.audio

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PrecisionSinkMathTest {

    @Test
    fun hiResAllowed_keeps24And32Bit() {
        assertEquals(C.ENCODING_PCM_24BIT, PrecisionSink.outputEncodingFor(C.ENCODING_PCM_24BIT, hiRes = true, keepHiRes = true, resampling = false))
        assertEquals(C.ENCODING_PCM_32BIT, PrecisionSink.outputEncodingFor(C.ENCODING_PCM_32BIT, hiRes = true, keepHiRes = true, resampling = false))
    }

    @Test
    fun hiResAllowedWithResampler_goesFloat() {
        assertEquals(C.ENCODING_PCM_FLOAT, PrecisionSink.outputEncodingFor(C.ENCODING_PCM_24BIT, hiRes = true, keepHiRes = true, resampling = true))
    }

    @Test
    fun hiResBlocked_dithersTo16() {
        assertEquals(C.ENCODING_PCM_16BIT, PrecisionSink.outputEncodingFor(C.ENCODING_PCM_24BIT, hiRes = true, keepHiRes = false, resampling = false))
    }

    @Test
    fun quantize16_isLinearBelowFullScale_noTanh() {
        val q = PrecisionSink.quantize16(0.99f, 0f).toInt()
        assertTrue(abs(q - (0.99f * 32768f).toInt()) <= 1)
        assertEquals(16384, PrecisionSink.quantize16(0.5f, 0f).toInt())
    }

    @Test
    fun quantize16_clampsOvershootAndNaN() {
        assertEquals(32767, PrecisionSink.quantize16(1.5f, 0f).toInt())
        assertEquals(-32768, PrecisionSink.quantize16(-1.5f, 0f).toInt())
        assertEquals(0, PrecisionSink.quantize16(Float.NaN, 0f).toInt())
    }
}
