package re.muwmix.yuma.innertube.pages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewCountParserTest {
    @Test
    fun englishSuffixes() {
        assertEquals(1_200_000L, parseViewCount("1.2M views"))
        assertEquals(350_000L, parseViewCount("350K views"))
        assertEquals(2_000_000_000L, parseViewCount("2B views"))
        assertEquals(1_234_567L, parseViewCount("1,234,567 views"))
    }

    @Test
    fun portugueseSuffixes() {
        assertEquals(350_000L, parseViewCount("350 mil visualizações"))
        assertEquals(1_200_000L, parseViewCount("1,2 mi de visualizações"))
        assertEquals(43_000_000L, parseViewCount("Tocou 43 mi vezes"))
        assertEquals(1_500_000_000L, parseViewCount("1,5 bi de visualizações"))
        assertEquals(12L, parseViewCount("12 visualizações"))
    }

    @Test
    fun thousandsSortBelowMillions() {
        val thousands = parseViewCount("350 mil visualizações")!!
        val millions = parseViewCount("1,2 mi de visualizações")!!
        assert(thousands < millions)
    }

    @Test
    fun aNumberWithNothingAfterIsNotACount() {
        assertNull(parseViewCount("Maroon 5"))
        assertNull(parseViewCount("Blink-182"))
        assertNull(parseViewCount("Legião Urbana"))
    }
}
