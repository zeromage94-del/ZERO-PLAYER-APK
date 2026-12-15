package moe.rukamori.archivetune.download

import android.content.Context
import io.mockk.mockk
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.ui.combineSourceAndFormat
import moe.rukamori.archivetune.viewmodels.DownloadFormatFilter
import moe.rukamori.archivetune.viewmodels.groupQobuzByAlbum
import moe.rukamori.archivetune.viewmodels.matches
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class QolFeaturesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        FlacBatchSummaryTracker.resetForTest()
    }

    @Test
    fun `combineSourceAndFormat removes duplicate FLAC prefix`() {
        assertEquals(
            "FLAC Offline · 16-bit / 44.1 kHz",
            combineSourceAndFormat("FLAC Offline", "FLAC · 16-bit / 44.1 kHz"),
        )
        assertEquals(
            "FLAC Offline · 24-bit / 96 kHz",
            combineSourceAndFormat("FLAC Offline", "FLAC | 24-bit / 96 kHz"),
        )
        assertEquals(
            "FLAC · 24-bit / 96 kHz",
            combineSourceAndFormat("FLAC", "FLAC · 24-bit / 96 kHz"),
        )
        assertEquals(
            "YouTube · OPUS · 160 kbps",
            combineSourceAndFormat("YouTube", "OPUS · 160 kbps"),
        )
        assertEquals("FLAC Offline", combineSourceAndFormat("FLAC Offline", ""))
    }

    @Test
    fun `FlacLyricsSidecar validates lyrics and writes lrc next to audio without overwriting`() {
        assertFalse(FlacLyricsSidecar.isUsefulLyrics(null))
        assertFalse(FlacLyricsSidecar.isUsefulLyrics(""))
        assertFalse(FlacLyricsSidecar.isUsefulLyrics("short"))
        assertFalse(FlacLyricsSidecar.isUsefulLyrics(LyricsEntity.LYRICS_NOT_FOUND))

        val lrc = "[00:12.30] Cheri Cheri Lady\n[00:16.00] Going through a motion"
        assertTrue(FlacLyricsSidecar.isUsefulLyrics(lrc))

        val folder = AlbumFolder.FileFolder(mockk<Context>(relaxed = true), tempFolder.root, writable = true)
        assertTrue(FlacLyricsSidecar.writeSidecar(folder, "01 - Cheri Cheri Lady", lrc))
        val out = File(tempFolder.root, "01 - Cheri Cheri Lady.lrc")
        assertTrue(out.exists())
        assertEquals(lrc, out.readText(Charsets.UTF_8))

        // Does not overwrite existing non-empty .lrc
        assertTrue(FlacLyricsSidecar.writeSidecar(folder, "01 - Cheri Cheri Lady", "[00:01.00] Different lyrics text here"))
        assertEquals(lrc, out.readText(Charsets.UTF_8))
    }

    @Test
    fun `HIRES_24BIT filter and groupQobuzByAlbum work cleanly`() {
        val hiRes = QobuzDownloadedItem("1", "Track A", "Artist 1", "Album Z", null, "FLAC 24-bit", 80_000_000L)
        val cd = QobuzDownloadedItem("2", "Track B", "Artist 1", "Album Z", null, "FLAC 16-bit", 25_000_000L)
        val mp3 = QobuzDownloadedItem("3", "Track C", "Artist 2", "", null, "MP3 320", 9_000_000L)

        assertTrue(hiRes.matches(DownloadFormatFilter.HIRES_24BIT, ""))
        assertFalse(cd.matches(DownloadFormatFilter.HIRES_24BIT, ""))
        assertFalse(mp3.matches(DownloadFormatFilter.HIRES_24BIT, ""))

        val groups = groupQobuzByAlbum(listOf(mp3, cd, hiRes))
        assertEquals(2, groups.size)
        // Sorted alphabetically: "Album Z" before "Singles"
        assertEquals("Album Z", groups[0].album)
        assertEquals(2, groups[0].tracks.size)
        assertEquals(105_000_000L, groups[0].totalBytes)
        assertEquals("FLAC 24-bit", groups[0].topBadge)

        assertEquals("Singles", groups[1].album)
        assertEquals(1, groups[1].tracks.size)
        assertEquals("MP3 320", groups[1].topBadge)
    }

    @Test
    fun `PlaylistDeltaCalculator detects new tracks only when playlist is partially offline`() {
        val none = PlaylistDeltaCalculator.compute(listOf("a", "b", "c"), emptySet())
        assertFalse(none.hasNewTracksToSync)
        assertEquals(3, none.missingCount)

        val all = PlaylistDeltaCalculator.compute(listOf("a", "b"), setOf("a", "b"))
        assertFalse(all.hasNewTracksToSync)
        assertEquals(0, all.missingCount)

        val partial = PlaylistDeltaCalculator.compute(listOf("a", "b", "c", "c"), setOf("a"))
        assertTrue(partial.hasNewTracksToSync)
        assertEquals(1, partial.downloadedCount)
        assertEquals(2, partial.missingCount)
        assertEquals(3, partial.totalCount)

        val spotifyDelta =
            PlaylistDeltaCalculator.computeWithAliases(
                trackIdGroups = listOf(
                    listOf("spotify:s1", "s1", "yt1"),
                    listOf("spotify:s2", "s2", "spotify:s2"),
                ),
                downloadedIds = setOf("yt1"),
            )
        assertTrue(spotifyDelta.hasNewTracksToSync)
        assertEquals(1, spotifyDelta.downloadedCount)
        assertEquals(1, spotifyDelta.missingCount)
    }

    @Test
    fun `FlacBatchSummaryTracker aggregates multi-track batch and resets when finished`() {
        // Single-track download does not trigger batch summary notification
        FlacBatchSummaryTracker.recordFlac(30_000_000L)
        assertNull(FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 0))

        // Multi-track batch stays pending while remainingQueued > 0
        FlacBatchSummaryTracker.recordFlac(500_000_000L)
        FlacBatchSummaryTracker.recordFlac(600_000_000L)
        FlacBatchSummaryTracker.recordYoutubeFallback()
        assertNull(FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 1))

        val summary = FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 0)
        assertNotNull(summary)
        assertEquals(2, summary!!.flacCount)
        assertEquals(0, summary.mp3Count)
        assertEquals(1, summary.fallbackYoutubeCount)
        assertEquals(0, summary.failedCount)
        assertEquals(1_100_000_000L, summary.totalBytes)

        val line =
            FlacBatchSummaryTracker.formatLine(
                summary = summary,
                flacLabel = { "$it in FLAC" },
                mp3Label = { "$it in MP3" },
                fallbackLabel = { "$it via YouTube (fallback)" },
                failedLabel = { "$it failed" },
                locale = Locale.US,
            )
        assertEquals("2 in FLAC · 1 via YouTube (fallback) · 1.02 GB", line)

        // Reset after consumption
        assertNull(FlacBatchSummaryTracker.consumeIfBatchFinished(remainingQueued = 0))
    }
}
