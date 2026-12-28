package re.muwmix.yuma.flaccore.qobuz

import re.muwmix.yuma.flaccore.model.TrackQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * Ported from Stash (GPL-3.0)
 * Original source: com.stash.data.download.lossless.qobuz.QobuzCandidateMatcherTest.kt
 */

class QobuzCandidateMatcherTest {

    @Test fun `part numbers are compared even between parentheses`() {
        fun score(title: String, seconds: Int) =
            QobuzCandidateMatcher.confidence(
                query = TrackQuery(artist = "Pink Floyd", title = "Shine On You Crazy Diamond (Pts. I-V)", durationMs = 812_000),
                candTitle = title,
                candArtist = "Pink Floyd",
                candIsrc = null,
                candDurationSec = seconds,
                candStreamable = true,
            )
        assertEquals(1f, score("Shine On You Crazy Diamond (Pts. 1-5)", 812), 0.0001f)
        assertEquals(0f, score("Shine On You Crazy Diamond (Pts. 6-9)", 743), 0.0001f)
    }

    @Test fun `ISRC match short-circuits to 0_95`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(
                artist = "John Frusciante",
                title = "Murderers",
                isrc = "USWB10003085",
                durationMs = 160_000,
            ),
            candTitle = "Murderers",
            candArtist = "John Frusciante",
            candIsrc = "USWB10003085",
            candDurationSec = 160,
            candStreamable = true,
        )
        assertEquals(0.95f, score, 0.0001f)
    }

    @Test fun `ISRC match is case-insensitive`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(artist = "x", title = "y", isrc = "uswb10003085"),
            candTitle = "totally different",
            candArtist = "someone else",
            candIsrc = "USWB10003085",
            candDurationSec = 0,
            candStreamable = true,
        )
        assertEquals(0.95f, score, 0.0001f)
    }

    @Test fun `perfect title+artist+duration agreement scores 1_0`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(
                artist = "John Frusciante",
                title = "Murderers",
                durationMs = 160_000,
            ),
            candTitle = "Murderers",
            candArtist = "John Frusciante",
            candIsrc = null,
            candDurationSec = 160,
            candStreamable = true,
        )
        // titleSim 1.0 * artistSim 1.0 * durationFactor 1.0
        assertEquals(1.0f, score, 0.0001f)
    }

    @Test fun `dramatic duration mismatch is rejected`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(
                artist = "John Frusciante",
                title = "Murderers",
                durationMs = 160_000,
            ),
            candTitle = "Murderers",
            candArtist = "John Frusciante",
            candIsrc = null,
            candDurationSec = 200, // 25% drift → rejeitada
            candStreamable = true,
        )
        assertEquals(0f, score, 0.0001f)
    }

    @Test fun `19 percent longer cut is rejected (real case 4m05 vs 4m52)`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(
                artist = "Gotye",
                title = "Somebody That I Used To Know (feat. Kimbra)",
                durationMs = 245_000,
            ),
            candTitle = "Somebody That I Used To Know (feat. Kimbra)",
            candArtist = "Gotye",
            candIsrc = null,
            candDurationSec = 292,
            candStreamable = true,
        )
        assertTrue(score < QobuzCandidateMatcher.MIN_CONFIDENCE)
    }

    @Test fun `same ISRC is accepted even with different duration`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(
                artist = "Gotye",
                title = "Somebody That I Used To Know",
                durationMs = 245_000,
                isrc = "AUZS21100013",
            ),
            candTitle = "Somebody That I Used To Know",
            candArtist = "Gotye",
            candIsrc = "AUZS21100013",
            candDurationSec = 292,
            candStreamable = true,
        )
        assertTrue(score >= QobuzCandidateMatcher.MIN_CONFIDENCE)
    }

    @Test fun `non-streamable candidate scores 0`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(
                artist = "John Frusciante",
                title = "Murderers",
                isrc = "USWB10003085",
                durationMs = 160_000,
            ),
            candTitle = "Murderers",
            candArtist = "John Frusciante",
            candIsrc = "USWB10003085",
            candDurationSec = 160,
            candStreamable = false,
        )
        assertEquals(0f, score, 0.0001f)
    }

    @Test fun `unknown query duration skips the duration penalty`() {
        val score = QobuzCandidateMatcher.confidence(
            query = TrackQuery(artist = "John Frusciante", title = "Murderers", durationMs = null),
            candTitle = "Murderers",
            candArtist = "John Frusciante",
            candIsrc = null,
            candDurationSec = 999,
            candStreamable = true,
        )
        // durationFactor forced to 1.0 → 1.0 * 1.0 * 1.0
        assertEquals(1.0f, score, 0.0001f)
    }

    @Test fun `MIN_CONFIDENCE threshold value is preserved`() {
        assertEquals(0.5f, QobuzCandidateMatcher.MIN_CONFIDENCE, 0.0001f)
    }

    private fun score(queryTitle: String, candTitle: String, candVersion: String? = null) =
        QobuzCandidateMatcher.confidence(
            query = TrackQuery(artist = "Drake", title = queryTitle, durationMs = 200_000),
            candTitle = candTitle,
            candArtist = "Drake",
            candIsrc = null,
            candDurationSec = 200,
            candStreamable = true,
            candVersion = candVersion,
        )

    @Test fun `benign soundtrack and remaster dash suffixes still match canonical title`() {
        assertTrue(score("Psychosocial - 2012 Remaster", "Psychosocial") >= 0.99f)
        assertTrue(score("First Step - From \"Interstellar\"", "First Step") >= 0.99f)
        assertTrue(score("Happiness - Single Version", "Happiness") >= 0.99f)
        assertTrue(score("Sunflower - Spider-Man: Into the Spider-Verse", "Sunflower") >= 0.99f)
    }

    @Test fun `versao ao vivo no campo version do Qobuz e recusada`() {
        assertEquals(0f, score("Quebec", "Quebec", candVersion = "Live"), 0.0001f)
    }

    @Test fun `remix entre parenteses e recusado mesmo com titulo igual depois do normalize`() {
        assertEquals(0f, score("Quebec", "Quebec (Remix)"), 0.0001f)
        assertEquals(0f, score("Quebec", "Quebec - Sped Up"), 0.0001f)
        assertEquals(0f, score("Quebec", "Quebec (Acoustic Version)"), 0.0001f)
        assertEquals(0f, score("Quebec", "Quebec", candVersion = "Instrumental"), 0.0001f)
    }

    @Test fun `quando o pedido e a versao ao vivo so a versao ao vivo serve`() {
        assertEquals(0f, score("Quebec (Live)", "Quebec"), 0.0001f)
        assertTrue(score("Quebec (Live)", "Quebec", candVersion = "Live") >= QobuzCandidateMatcher.MIN_CONFIDENCE)
    }

    @Test fun `remaster e titulo com a palavra live continuam aceitos`() {
        assertEquals(1f, score("Quebec", "Quebec", candVersion = "Remastered 2024"), 0.0001f)
        assertEquals(1f, score("Live Your Life", "Live Your Life"), 0.0001f)
    }

    @Test fun `remix no formato Spotify com hifen casa com campo version do Qobuz`() {
        assertEquals(
            1f,
            score("Weightless - jamesjamesjames Remix", "Weightless", candVersion = "jamesjamesjames Remix"),
            0.0001f,
        )
        assertEquals(
            1f,
            score("Lie Alone - 16BL Remix", "Lie Alone", candVersion = "16BL Remix"),
            0.0001f,
        )
    }

    @Test fun `remix com hifen casa com o catalogo que escreve o remix entre parenteses`() {
        assertEquals(1f, score("Weightless - jamesjamesjames Remix", "Weightless (jamesjamesjames Remix)"), 0.0001f)
        assertEquals(1f, score("Weightless (jamesjamesjames Remix)", "Weightless - jamesjamesjames Remix"), 0.0001f)
        assertEquals(1f, score("Weightless (jamesjamesjames Remix)", "Weightless", candVersion = "jamesjamesjames Extended Remix"), 0.0001f)
    }

    @Test fun `remix de outra pessoa ou de outra musica e recusado`() {
        assertEquals(0f, score("Weightless - jamesjamesjames Remix", "Weightless (Nora En Pure Remix)"), 0.0001f)
        assertEquals(0f, score("Weightless (jamesjamesjames Remix)", "Weightless", candVersion = "Nora En Pure Remix"), 0.0001f)
        assertEquals(0f, score("Breathing - jamesjamesjames Remix", "Weightless (jamesjamesjames Remix)"), 0.0001f)
        assertEquals(0f, score("Weightless - jamesjamesjames Remix", "Weightless"), 0.0001f)
    }

    @Test fun `sufixo Album Mix e Radio Mix no formato com hifen sao aceitos`() {
        assertTrue(score("Disconnected - Album Mix", "Disconnected") >= 0.99f)
        assertTrue(score("Disconnected - Radio Mix", "Disconnected") >= 0.99f)
    }
}
