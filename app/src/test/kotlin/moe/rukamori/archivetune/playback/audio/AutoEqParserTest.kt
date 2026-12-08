package moe.rukamori.archivetune.playback.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqParserTest {
    @Test
    fun `parses standard AutoEQ ParametricEQ text into 10 bands and safe preamp`() {
        val sample = """
            Preamp: -5.4 dB
            Filter 1: ON LSC Fc 105 Hz Gain 3.5 dB Q 0.70
            Filter 2: ON PK Fc 1000 Hz Gain -2.0 dB Q 1.41
            Filter 3: ON HSC Fc 8000 Hz Gain 2.5 dB Q 0.70
        """.trimIndent()
        val profile = AutoEqParser.parseParametricText(sample, "Fone Teste")
        assertNotNull(profile)
        assertEquals(10, profile!!.bandGainsDb.size)
        assertEquals(-5.4f, profile.preampDb, 0.01f)
        assertTrue(profile.bandGainsDb[0] > 2.0f) // low shelf boosted 31 Hz
        assertTrue(profile.bandGainsDb[5] < -1.0f) // peak dip at 1000 Hz
        assertTrue(profile.bandGainsDb[8] > 1.5f) // high shelf boosted 8000 Hz
    }

    @Test
    fun `returns null on invalid or empty input and has built-in catalog`() {
        assertNull(AutoEqParser.parseParametricText("not an eq file"))
        assertTrue(AutoEqParser.builtInProfiles.size >= 8)
        assertTrue(AutoEqParser.builtInProfiles.all { it.bandGainsDb.size == 10 && it.preampDb <= 0f })
    }
}
