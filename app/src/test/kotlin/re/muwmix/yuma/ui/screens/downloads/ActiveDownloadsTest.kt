/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.media3.exoplayer.offline.Download
import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.downloads.DownloadSectionUiModel
import re.muwmix.yuma.downloads.QobuzFailedItem
import re.muwmix.yuma.downloads.QobuzQueueUiModel
import re.muwmix.yuma.downloads.QobuzQueuedTrack

class ActiveDownloadsTest {
    private fun entry(
        id: String,
        state: Int = Download.STATE_DOWNLOADING,
        paused: Boolean = false,
        failed: Boolean = false,
        songIds: List<String> = listOf(id),
    ) = DownloadEntryUiModel(
        id = id,
        title = id,
        supportingText = null,
        thumbnailUrl = null,
        destinationRoute = null,
        playbackMetadata = null,
        durationSeconds = null,
        songIds = songIds,
        totalCount = songIds.size,
        modifiedAtMs = 0L,
        progress = 0f,
        percent = 0,
        speedBytesPerSecond = 0L,
        paused = paused,
        failed = failed,
        downloadState = state,
    )

    private fun songs(vararg entries: DownloadEntryUiModel) =
        listOf(DownloadSectionUiModel(DownloadMediaType.SONG, entries.toList()))

    private fun flac(id: String, isRunning: Boolean) = QobuzQueuedTrack(id, id, "Artist", isRunning = isRunning)

    @Test
    fun `what is downloading comes first, then the failures, then the wait`() {
        val queue =
            QobuzQueueUiModel(
                count = 2,
                progress = null,
                speedBytesPerSecond = 0L,
                items = listOf(flac("waiting", isRunning = false), flac("running", isRunning = true)),
                failedItems = listOf(QobuzFailedItem("lost", "lost", "Artist", reason = null, httpCode = null)),
            )
        val sections =
            songs(
                entry("queued", state = Download.STATE_QUEUED),
                entry("broken", state = Download.STATE_FAILED, failed = true),
                entry("active"),
            )

        assertEquals(
            listOf(
                "active_flac:running",
                "active_youtube:active",
                "active_failed:lost",
                "active_youtube:broken",
                "active_flac:waiting",
                "active_youtube:queued",
            ),
            activeDownloadsOf(queue, sections).map { it.key },
        )
    }

    @Test
    fun `a song that is in two sections shows up once`() {
        val sections = songs(entry("a")) + DownloadSectionUiModel(DownloadMediaType.ALBUM, listOf(entry("a")))

        assertEquals(1, activeDownloadsOf(QobuzQueueUiModel.Empty, sections).size)
    }

    @Test
    fun `retry covers only the songs that failed, never the whole collection`() {
        val album = entry("album", failed = true, songIds = listOf("ok", "broken"))
        val sections =
            songs(entry("ok"), entry("broken", failed = true)) +
                DownloadSectionUiModel(DownloadMediaType.ALBUM, listOf(album))

        assertEquals(listOf("broken"), failedSongIdsOf(sections))
    }
}
