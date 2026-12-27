/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.collection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import re.muwmix.yuma.download.DownloadedTrack
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadSnapshot
import re.muwmix.yuma.download.PlaylistOfflineStatus
import re.muwmix.yuma.ui.utils.HeaderDownloadState

class CollectionDownloadTest {
    @Test
    fun `a collection fully in flac is downloaded even though YouTube Music knows nothing about it`() {
        val state = collectionDownload(HeaderDownloadState.None, false, null, CollectionFiles(missing = 0, isAllFlac = true))

        assertEquals(CollectionDownload.Done(isRemovable = false), state)
    }

    @Test
    fun `only a collection downloaded from YouTube Music can be removed from the header`() {
        val state = collectionDownload(HeaderDownloadState.Completed, false, null, CollectionFiles(missing = 0, isAllFlac = false))

        assertEquals(CollectionDownload.Done(isRemovable = true), state)
    }

    @Test
    fun `a flac request in progress wins over what is already on the phone`() {
        val state = collectionDownload(HeaderDownloadState.Completed, false, snapshot(0.4f, canCancel = true), CollectionFiles(0, true))

        assertEquals(CollectionDownload.Running(0.4f), state)
    }

    @Test
    fun `a running request without progress yet shows no number`() {
        assertEquals(
            CollectionDownload.Running(null),
            collectionDownload(HeaderDownloadState.None, false, snapshot(0f, canCancel = true), null),
        )
    }

    @Test
    fun `a finished request falls back to the files on the phone`() {
        val finished = snapshot(1f, canCancel = false)

        assertEquals(CollectionDownload.Done(false), collectionDownload(HeaderDownloadState.None, false, finished, CollectionFiles(0, true)))
        assertEquals(CollectionDownload.Available, collectionDownload(HeaderDownloadState.None, false, finished, CollectionFiles(2, false)))
    }

    @Test
    fun `half downloaded and stopped offers the download again`() {
        val partial = HeaderDownloadState.Partial(0.5f)

        assertEquals(CollectionDownload.Available, collectionDownload(partial, false, null, CollectionFiles(3, false)))
        assertEquals(CollectionDownload.Running(0.5f), collectionDownload(partial, true, null, CollectionFiles(3, false)))
    }

    @Test
    fun `nothing is announced as downloaded before the files are read`() {
        assertEquals(CollectionDownload.Available, collectionDownload(HeaderDownloadState.None, false, null, null))
    }

    @Test
    fun `a Spotify collection is never removable from the header`() {
        assertEquals(CollectionDownload.Done(false), spotifyCollectionDownload(HeaderDownloadState.Completed, null, null))
    }

    @Test
    fun `files are counted by song and the seal needs every one in flac`() {
        val downloaded =
            DownloadedTracks(
                listOf(
                    DownloadedTrack("Elephant", "Tame Impala", 211, codec = "flac"),
                    DownloadedTrack("Work", "DJ Antoine", 180, codec = "opus"),
                ),
            )
        val elephant = CollectionTrack("Elephant", "Tame Impala", 211, null)
        val work = CollectionTrack("Work", "DJ Antoine", 180, null)
        val absent = CollectionTrack("Money", "The Drums", 233, null)

        assertEquals(CollectionFiles(missing = 0, isAllFlac = true), downloaded.filesOf(listOf(elephant)))
        assertEquals(CollectionFiles(missing = 0, isAllFlac = false), downloaded.filesOf(listOf(elephant, work)))
        assertEquals(CollectionFiles(missing = 1, isAllFlac = false), downloaded.filesOf(listOf(elephant, absent)))
        assertEquals(CollectionFiles(missing = 0, isAllFlac = false), downloaded.filesOf(emptyList()))
    }

    @Test
    fun `duration is rounded to the minute and never shows zero`() {
        assertNull(hoursAndMinutes(0))
        assertEquals(0 to 1, hoursAndMinutes(10))
        assertEquals(0 to 41, hoursAndMinutes(41 * 60 + 12))
        assertEquals(4 to 23, hoursAndMinutes(4 * 3600 + 22 * 60 + 42))
        assertEquals(1 to 0, hoursAndMinutes(59 * 60 + 45))
    }

    @Test
    fun `the mosaic uses the first four different covers`() {
        assertEquals(listOf("a", "b", "c", "d"), mosaicCovers(listOf("a", null, "a", "", "b", "c", "d", "e")))
        assertEquals(emptyList<String>(), mosaicCovers(listOf(null, " ")))
    }

    private fun snapshot(
        progress: Float,
        canCancel: Boolean,
    ) = PlaylistDownloadSnapshot(
        status = if (canCancel) PlaylistOfflineStatus.DOWNLOADING else PlaylistOfflineStatus.COMPLETED,
        format = PlaylistDownloadFormat.FLAC,
        total = 10,
        identifying = 0,
        alreadyDownloaded = 0,
        completedInSession = 0,
        downloading = 0,
        queued = 0,
        failed = 0,
        notFound = 0,
        cancelled = 0,
        progressFraction = progress,
        speedBytesPerSec = 0,
        averageSpeedBytesPerSec = 0,
        bytesTransferred = 0,
        estimatedTotalBytes = 0,
        estimatedRemainingSeconds = null,
        activeTracks = emptyList(),
        failedTracks = emptyList(),
        failedSongIds = emptyList(),
        canCancel = canCancel,
        canRetry = false,
        canDismiss = !canCancel,
    )
}
