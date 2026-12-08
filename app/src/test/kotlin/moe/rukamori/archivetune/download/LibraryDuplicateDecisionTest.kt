package moe.rukamori.archivetune.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryDuplicateDecisionTest {
    @Test
    fun `cover and bbc session are not treated as duplicates of studio track`() {
        assertFalse(LibraryCheck.sameTrack("The Look", "The Look (BBC 6Music Session)"))
        assertFalse(LibraryCheck.sameTrack("Creep", "Creep (Cover)"))
        assertTrue(LibraryCheck.sameTrack("The Look", "The Look (feat. Guest)"))
    }

    @Test
    fun `duplicateDecisions preserves highest resolution valid FLAC and calculates reclaimable bytes`() {
        val hiRes = ScannedTrack(
            path = "Music/Metronomy - The Look.flac",
            size = 45_000_000L,
            problem = LibraryCheck.Problem.OK,
            info = LibraryCheck.FlacInfo(sampleRate = 96_000, bitsPerSample = 24, channels = 2, totalSamples = 20_000_000L),
        )
        val cdQuality = ScannedTrack(
            path = "Music/Metronomy - The Look (1).flac",
            size = 27_000_000L,
            problem = LibraryCheck.Problem.OK,
            info = LibraryCheck.FlacInfo(sampleRate = 44_100, bitsPerSample = 16, channels = 2, totalSamples = 10_000_000L),
        )
        val report = LibraryReport(
            tracks = listOf(hiRes, cdQuality),
            duplicates = listOf(listOf(cdQuality, hiRes)),
            broken = emptyList(),
        )
        val decisions = report.duplicateDecisions
        assertEquals(1, decisions.size)
        assertEquals(hiRes, decisions.first().keep)
        assertEquals(listOf(cdQuality), decisions.first().extras)
        assertEquals(27_000_000L, decisions.first().reclaimBytes)
        assertEquals(27_000_000L, report.reclaimableBytes)
        assertTrue(decisions.first().reason.contains("resolução"))
    }
}
