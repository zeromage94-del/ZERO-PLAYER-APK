package moe.rukamori.archivetune.spotify.parser

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class SpotifyTextTest {
    @Test
    fun removesLinksAndDecodesEntities() {
        val raw = "O melhor de <a href=spotify:playlist:37i9dQZF1EIX7qYlI4kyij>The Strokes</a> &amp; mais &#x27;indie&#x27;"
        assertEquals("O melhor de The Strokes & mais 'indie'", SpotifyText.plain(raw))
    }

    @Test
    fun cutTagAtTheEndIsDropped() {
        assertEquals("Mix", SpotifyText.plain("Mix <a href=spotify:playlist:37i9"))
    }

    @Test
    fun blankBecomesNull() {
        assertNull(SpotifyText.plain("  <br/> "))
    }
}
