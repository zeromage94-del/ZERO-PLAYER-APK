package re.muwmix.yuma.playback.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqCatalogTest {
    private val index = """
        # Index
        This is a list of all equalization profiles.

        - [1MORE Aero (ANC Off)](./HypetheSonics/GRAS%20RA0045%20in-ear/1MORE%20Aero%20(ANC%20Off)) by HypetheSonics on GRAS RA0045
        - [Beats Studio Buds +](./Rtings/HMS%20II.3%20in-ear/Beats%20Studio%20Buds%20+) by Rtings on HMS II.3
        - [Sony WH-1000XM5](./Rtings/HMS%20II.3%20over-ear/Sony%20WH-1000XM5) by Rtings on HMS II.3
        - [Sony WH-1000XM5](./oratory1990/over-ear/Sony%20WH-1000XM5) by oratory1990
        - [Sony WH-1000XM5 (ANC Off)](./oratory1990/over-ear/Sony%20WH-1000XM5%20(ANC%20Off)) by oratory1990
    """.trimIndent()
    private val entries = AutoEqCatalog.parseIndex(index)

    @Test
    fun `index lines keep names and paths with brackets`() {
        assertEquals(5, entries.size)
        assertEquals(
            AutoEqEntry("1MORE Aero (ANC Off)", "HypetheSonics on GRAS RA0045", "HypetheSonics/GRAS%20RA0045%20in-ear/1MORE%20Aero%20(ANC%20Off)"),
            entries.first(),
        )
        assertTrue(
            AutoEqCatalog.fixedBandUrl(entries.first())
                .endsWith("/1MORE%20Aero%20(ANC%20Off)/1MORE%20Aero%20(ANC%20Off)%20FixedBandEQ.txt"),
        )
    }

    @Test
    fun `search ignores hyphens and word order and prefers careful sources`() {
        val found = AutoEqCatalog.search(entries, "xm5 sony")
        assertEquals(listOf("oratory1990", "Rtings on HMS II.3", "oratory1990"), found.map { it.source })
        assertEquals("Sony WH-1000XM5 (ANC Off)", found.last().name)
        assertEquals(3, AutoEqCatalog.search(entries, "wh1000xm5").size)
        assertTrue(AutoEqCatalog.search(entries, "  ").isEmpty())
        assertTrue(AutoEqCatalog.search(entries, "hd 600").isEmpty())
    }

    @Test
    fun `fixed band gains reach the ten bands untouched`() {
        val gains = listOf("6.7", "0.8", "-4.2", "-5.4", "-1.4", "2.8", "1.9", "-0.4", "7.2", "-12.0")
        val text = buildString {
            appendLine("Preamp: -6.6 dB")
            AutoEqParser.STANDARD_BANDS_HZ.forEachIndexed { i, hz ->
                appendLine("Filter ${i + 1}: ON PK Fc ${hz.toInt()} Hz Gain ${gains[i]} dB Q 1.41")
            }
        }
        val profile = AutoEqParser.parseParametricText(text, "1MORE Quad Driver")!!
        assertEquals(gains.map { it.toFloat() }, profile.bandGainsDb)
        assertEquals(-6.6f, profile.preampDb)
    }
}
