package re.muwmix.yuma.ui.skin

import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.ui.component.quality.AudioQuality

/** O ponteiro do Receiver tem de concordar com o selo: nunca aponta mais do que o arquivo entrega. */
class QualityMeterTest {
    private fun position(
        bits: Int,
        sampleRateHz: Int,
        isLossless: Boolean = true,
    ) = qualityMeterPosition(
        AudioQuality(codec = "FLAC", bits = bits, sampleRateHz = sampleRateHz, bitrateKbps = 900, isLossless = isLossless),
    )

    @Test
    fun `each label of the dial is where its format points`() {
        assertEquals(0f, position(16, 44_100), 0.001f)
        assertEquals(1f / 3f, position(24, 48_000), 0.001f)
        assertEquals(2f / 3f, position(24, 96_000), 0.001f)
        assertEquals(1f, position(24, 192_000), 0.001f)
    }

    @Test
    fun `formats between two labels point between them`() {
        assertEquals(true, position(24, 44_100) in 0.2f..0.33f)
        assertEquals(true, position(24, 88_200) in 0.34f..0.66f)
        assertEquals(1f, position(24, 384_000), 0.001f)
    }

    @Test
    fun `lossy and unknown audio rest before the scale`() {
        assertEquals(METER_REST, qualityMeterPosition(null), 0f)
        assertEquals(METER_REST, position(0, 48_000, isLossless = false), 0f)
    }
}
