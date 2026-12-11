package moe.rukamori.archivetune.flaccore.qobuz

import moe.rukamori.archivetune.flaccore.model.TrackQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QobuzYouTubeNoiseTest {
    @Test
    fun `normalize strips topic and vevo channel suffixes`() {
        assertEquals("adele", QobuzCandidateMatcher.normalize("Adele - Topic"))
        assertEquals("adele", QobuzCandidateMatcher.normalize("AdeleVEVO"))
        assertEquals("taylor swift", QobuzCandidateMatcher.normalize("Taylor Swift VEVO"))
    }

    @Test
    fun `normalize strips video markers and diacritics`() {
        assertEquals("cafe com leite", QobuzCandidateMatcher.normalize("Café Com Leite (Official Video)"))
        assertEquals("coracao", QobuzCandidateMatcher.normalize("Coração [HD]"))
        assertEquals("song", QobuzCandidateMatcher.normalize("Song - Official Music Video"))
        assertEquals("song", QobuzCandidateMatcher.normalize("Song [4K]"))
    }

    @Test
    fun `youtube metadata matches qobuz catalog entry`() {
        val score =
            QobuzCandidateMatcher.confidence(
                query = TrackQuery(artist = "Anitta - Topic", title = "Envolver (Official Video)", durationMs = 193_000),
                candTitle = "Envolver",
                candArtist = "Anitta",
                candIsrc = null,
                candDurationSec = 193,
                candStreamable = true,
            )
        assertTrue("score=$score", score >= QobuzCandidateMatcher.MIN_CONFIDENCE)
    }

    @Test
    fun `accented and unaccented titles match`() {
        val score =
            QobuzCandidateMatcher.confidence(
                query = TrackQuery(artist = "Beyonce", title = "Cafe", durationMs = 200_000),
                candTitle = "Café",
                candArtist = "Beyoncé",
                candIsrc = null,
                candDurationSec = 200,
                candStreamable = true,
            )
        assertEquals(1.0f, score, 0.0001f)
    }

    @Test
    fun `search terms drop youtube noise`() {
        val query = TrackQuery(artist = "Coldplay - Topic", title = "Yellow (Official Video) [HD]")
        assertEquals("Coldplay Yellow", query.searchTerms().first())
        assertEquals("Coldplay", TrackQuery.stripArtistNoise("ColdplayVEVO"))
        // Só ruído: devolve o original em vez de string vazia.
        assertEquals("VEVO", TrackQuery.stripArtistNoise("VEVO"))
    }
}