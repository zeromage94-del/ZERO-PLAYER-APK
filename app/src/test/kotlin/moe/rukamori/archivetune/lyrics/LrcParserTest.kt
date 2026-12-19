package moe.rukamori.archivetune.lyrics

import moe.rukamori.archivetune.lyrics.model.LyricsEntry
import moe.rukamori.archivetune.lyrics.parsing.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun `parseLyrics parses LRC line-synced lyrics`() {
        val lrc = "[00:12.34] Hello world"
        val parsed = LrcParser.parseLyrics(lrc)
        assertEquals(1, parsed.size)
        assertEquals(12340L, parsed[0].time)
        assertEquals("Hello world", parsed[0].text)
    }

    @Test
    fun `parseLyrics parses YRC word-synced lyrics`() {
        val yrc = "[123,456](0,100)Hello"
        val parsed = LrcParser.parseLyrics(yrc)
        assertEquals(1, parsed.size)
        assertEquals(123L, parsed[0].time)
        assertEquals("Hello", parsed[0].text)
    }

    @Test
    fun `parseTtml parses TTML lyrics`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
                <body>
                    <div>
                        <p begin="00:00:12.340" end="00:00:15.000">Hello TTML</p>
                    </div>
                </body>
            </tt>
        """.trimIndent()
        val parsed = LrcParser.parseTtml(ttml)
        assertEquals(1, parsed.size)
        assertEquals(12340L, parsed[0].time)
        assertEquals("Hello TTML", parsed[0].text)
    }

    @Test
    fun `parseLyrics merges duplicate timestamps with translations`() {
        val lrc = """
            [00:12.34] Hello world
            [00:12.34] Привет мир
        """.trimIndent()
        val parsed = LrcParser.parseLyrics(lrc)
        assertEquals(1, parsed.size)
        assertEquals(12340L, parsed[0].time)
        assertEquals("Hello world", parsed[0].text)
        assertEquals("Привет мир", parsed[0].providerTranslationText)
    }

    @Test
    fun `insertInstrumentalBreaks inserts breaks correctly`() {
        val entries = listOf(
            LyricsEntry(time = 10000L, text = "First line"),
            LyricsEntry(time = 20000L, text = "Last line")
        )
        val withBreaks = LrcParser.insertInstrumentalBreaks(entries, 30000L)
        
        // Intro break: 10000 - 1000 = 9000ms (> 5000ms threshold)
        // Outro break: 30000 - (20000 + 2500) = 7500ms (> 5000ms threshold)
        
        assertEquals(4, withBreaks.size)
        
        assertTrue(withBreaks[0].isInstrumental)
        assertEquals(1000L, withBreaks[0].time)
        assertEquals(9000L, withBreaks[0].durationMs)
        
        assertEquals("First line", withBreaks[1].text)
        assertEquals("Last line", withBreaks[2].text)
        
        assertTrue(withBreaks[3].isInstrumental)
        assertEquals(22500L, withBreaks[3].time)
        assertEquals(7500L, withBreaks[3].durationMs)
    }

    @Test
    fun `parseLyrics honors positive and negative LRC offset metadata tag`() {
        val positive = LrcParser.parseLyrics(
            """
            [offset:500]
            [00:01.00] First line
            [00:00.20] Clamped line
            """.trimIndent(),
        )
        assertEquals(2, positive.size)
        assertEquals(0L, positive[0].time)
        assertEquals("Clamped line", positive[0].text)
        assertEquals(500L, positive[1].time)
        assertEquals("First line", positive[1].text)

        val negative = LrcParser.parseLyrics(
            """
            [offset:-300]
            [00:02.00] Delayed line
            """.trimIndent(),
        )
        assertEquals(1, negative.size)
        assertEquals(2300L, negative[0].time)
        assertEquals("Delayed line", negative[0].text)
    }

    private fun ttml(bodyDur: String?, lastEnd: String) =
        """<?xml version="1.0" encoding="UTF-8"?><tt xmlns="http://www.w3.org/ns/ttml" itunes:timing="Line">""" +
            """<body${bodyDur?.let { " dur=\"$it\"" }.orEmpty()}><div><p begin="00:01.000" end="00:04.000">One</p>""" +
            """<p begin="00:10.000" end="$lastEnd">Two</p></div></body></tt>"""

    @Test
    fun `matchesTrackDuration rejects TTML from a longer version`() {
        // Can't Stop: letra de 5:04 numa faixa de 4:29 (atrasa ~35 s).
        assertFalse(LrcParser.matchesTrackDuration(ttml("05:03.996", "05:00.000"), 269))
    }

    @Test
    fun `matchesTrackDuration rejects TTML from a shorter version`() {
        // Till I Collapse: letra de 3:44 numa faixa de 4:58 (termina antes, aparece toda lida).
        assertFalse(LrcParser.matchesTrackDuration(ttml("03:44.000", "03:40.000"), 298))
    }

    @Test
    fun `matchesTrackDuration accepts TTML within tolerance or without declared duration`() {
        assertTrue(LrcParser.matchesTrackDuration(ttml("04:31.500", "04:20.000"), 269))
        assertTrue(LrcParser.matchesTrackDuration(ttml(null, "04:20.000"), 269))
        assertTrue(LrcParser.matchesTrackDuration(ttml("05:03.996", "05:00.000"), 0))
    }

    @Test
    fun `matchesTrackDuration rejects LRC whose lines run past the track end`() {
        val lrc = "[00:10.00] a\n[03:30.50] b"
        assertTrue(LrcParser.matchesTrackDuration(lrc, 215))
        assertFalse(LrcParser.matchesTrackDuration(lrc, 180))
    }

    @Test
    fun `parseTtmlClockMs handles clock and offset forms`() {
        assertEquals(303_996L, LrcParser.parseTtmlClockMs("05:03.996"))
        assertEquals(3_723_500L, LrcParser.parseTtmlClockMs("1:02:03.5"))
        assertEquals(303_900L, LrcParser.parseTtmlClockMs("303.9s"))
        assertEquals(1_500L, LrcParser.parseTtmlClockMs("1500ms"))
        assertEquals(null, LrcParser.parseTtmlClockMs("abc"))
    }
}
