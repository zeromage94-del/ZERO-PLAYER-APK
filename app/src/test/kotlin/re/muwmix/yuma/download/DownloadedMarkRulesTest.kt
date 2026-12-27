package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.localmedia.FileState

/** The downloaded mark leaves only with proof that no file of the song is on the phone. */
class DownloadedMarkRulesTest {
    private fun orphaned(
        completedYoutubeIds: Set<String>? = emptySet(),
        fileNames: List<String> = emptyList(),
        everyFolderRead: Boolean = true,
        registered: FileState? = null,
    ): List<String> =
        OfflineConsistencyPlanner
            .findOrphanedDownloads(
                songsMarkedDownloaded = listOf(OfflineCandidateSong(id = "track", title = "Song", isLocal = false)),
                completedYoutubeIds = completedYoutubeIds,
                healthyLocalTrackNames = fileNames,
                everyFolderRead = everyFolderRead,
                registeredFile = { registered },
            ).map { it.id }

    @Test
    fun `a song with no file loses the mark`() {
        assertEquals(listOf("track"), orphaned())
        assertEquals(listOf("track"), orphaned(fileNames = listOf("Song (Live).flac")))
        assertEquals(emptyList<String>(), orphaned(completedYoutubeIds = setOf("track")))
    }

    @Test
    fun `without the download index no mark is removed`() {
        assertEquals(emptyList<String>(), orphaned(completedYoutubeIds = null))
    }

    @Test
    fun `with a folder that did not answer no mark is removed`() {
        assertEquals(emptyList<String>(), orphaned(everyFolderRead = false))
    }

    @Test
    fun `the registered file keeps the mark unless it is gone`() {
        assertEquals(emptyList<String>(), orphaned(registered = FileState.PRESENT))
        assertEquals(emptyList<String>(), orphaned(registered = FileState.UNKNOWN))
        assertEquals(listOf("track"), orphaned(registered = FileState.GONE))
    }

    @Test
    fun `a FLAC that did not open keeps the mark and a broken one does not`() {
        val size = 30_000_000L

        assertTrue(OfflineConsistencyPlanner.keepsMark("Song.flac", size) { ByteArray(0) })
        assertFalse(OfflineConsistencyPlanner.keepsMark("Song.flac", size) { ByteArray(42) })
        assertFalse(OfflineConsistencyPlanner.keepsMark("Song.flac", 1_000L) { ByteArray(0) })
    }

    @Test
    fun `the other formats need a plausible size`() {
        for (name in listOf("Song.mp3", "Song.M4A", "Song.ogg")) {
            assertTrue(name, OfflineConsistencyPlanner.keepsMark(name, 5_000_000L) { ByteArray(0) })
            assertFalse(name, OfflineConsistencyPlanner.keepsMark(name, 1_000L) { ByteArray(0) })
        }
        assertFalse(OfflineConsistencyPlanner.keepsMark("Song.lrc", 5_000_000L) { ByteArray(0) })
    }
}
