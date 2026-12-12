/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.downloads

import android.content.Context
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadService
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import moe.rukamori.archivetune.download.DownloadUtil
import moe.rukamori.archivetune.download.testDownload
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The X of a playlist or album in progress keeps the songs that are already downloaded. */
class CancelCollectionDownloadsTest {
    private val context = mockk<Context>(relaxed = true)
    private val downloadUtil = mockk<DownloadUtil>()
    private val repository = Media3DownloadRepository(context, mockk(), downloadUtil, mockk())
    private val removed = mutableListOf<String>()

    @Before
    fun setUp() {
        val downloads =
            listOf(
                testDownload("done", Download.STATE_COMPLETED),
                testDownload("active", Download.STATE_DOWNLOADING),
                testDownload("queued", Download.STATE_QUEUED),
                testDownload("paused", Download.STATE_STOPPED),
                testDownload("failed", Download.STATE_FAILED),
                testDownload("other playlist", Download.STATE_QUEUED),
            )
        every { downloadUtil.downloads } returns MutableStateFlow(downloads.associateBy { it.request.id })
        mockkStatic(DownloadService::class)
        every { DownloadService.sendRemoveDownload(any(), any(), any(), any()) } answers { removed += thirdArg<String>() }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun onlyTheUnfinishedSongsOfTheCollectionAreRemoved() {
        repository.cancel(listOf("done", "active", "queued", "paused", "failed", "never requested"))

        // The one being transferred goes last, so that removing it does not start the next of the queue.
        assertEquals(listOf("queued", "paused", "failed", "active"), removed)
    }

    /** The trash button of the "Downloaded" tab still removes everything it is asked to. */
    @Test
    fun removingStillDeletesDownloadedSongs() {
        repository.remove(listOf("done"))

        assertEquals(listOf("done"), removed)
    }
}
