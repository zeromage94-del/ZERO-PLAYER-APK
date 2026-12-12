/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import androidx.media3.exoplayer.offline.Download
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The decisions of the notification of [moe.rukamori.archivetune.playback.ExoDownloadService]. */
class DownloadNotificationControllerTest {
    private class FakeView : DownloadNotificationController.View {
        val shown = mutableListOf<List<Download>>()
        var removals = 0
        var scheduledIn: Long? = null

        override fun show(
            downloads: List<Download>,
            alreadyShown: Boolean,
        ) {
            shown += downloads
        }

        override fun remove() {
            removals++
        }

        override fun scheduleUpdate(delayMs: Long) {
            scheduledIn = delayMs
        }

        override fun cancelScheduledUpdate() {
            scheduledIn = null
        }
    }

    private val view = FakeView()
    private val controller = DownloadNotificationController(view, intervalMs = 1_000L)
    private val downloading = testDownload("a", Download.STATE_DOWNLOADING)

    @Test
    fun nothingIsShownWithoutADownloadBeingTransferred() {
        controller.onDownloadsChanged(emptyList(), isIdle = true, nowMs = 0L)
        controller.onDownloadsChanged(listOf(testDownload("a", Download.STATE_QUEUED)), isIdle = true, nowMs = 10L)
        controller.onDownloadsChanged(listOf(testDownload("a", Download.STATE_REMOVING)), isIdle = false, nowMs = 20L)

        assertTrue(view.shown.isEmpty())
    }

    @Test
    fun goingIdleRemovesTheNotificationAndItsPendingUpdate() {
        controller.onDownloadsChanged(listOf(downloading), isIdle = false, nowMs = 0L)
        assertTrue(controller.isDisplayed)

        controller.clear()

        assertFalse(controller.isDisplayed)
        assertEquals(1, view.removals)
        assertNull(view.scheduledIn)
    }

    /** The ghost: the update scheduled during the last download ran after it and posted it again. */
    @Test
    fun updateThatRunsAfterTheLastDownloadRemovesInsteadOfPosting() {
        controller.onDownloadsChanged(listOf(downloading), isIdle = false, nowMs = 0L)

        controller.onScheduledUpdate(emptyList(), isIdle = true, nowMs = 1_000L)

        assertEquals(1, view.shown.size)
        assertEquals(1, view.removals)
        assertNull(view.scheduledIn)
    }

    @Test
    fun removingEverythingDoesNotPostWhileTheRemovalRuns() {
        controller.onDownloadsChanged(listOf(downloading), isIdle = false, nowMs = 0L)
        controller.clear()

        controller.onDownloadsChanged(listOf(testDownload("a", Download.STATE_REMOVING)), isIdle = false, nowMs = 2_000L)
        controller.onDownloadsChanged(emptyList(), isIdle = true, nowMs = 2_001L)

        assertEquals(1, view.shown.size)
        assertFalse(controller.isDisplayed)
    }

    @Test
    fun staysWhileTheQueueMovesToTheNextDownload() {
        controller.onDownloadsChanged(listOf(downloading), isIdle = false, nowMs = 0L)

        controller.onScheduledUpdate(listOf(testDownload("b", Download.STATE_QUEUED)), isIdle = false, nowMs = 1_000L)
        assertEquals(0, view.removals)
        assertEquals(1_000L, view.scheduledIn)

        controller.onScheduledUpdate(listOf(testDownload("b", Download.STATE_DOWNLOADING)), isIdle = false, nowMs = 2_000L)
        assertEquals(2, view.shown.size)
    }

    /** Android requires a notification at once; without a download it goes away on the next check. */
    @Test
    fun foregroundStartWithoutDownloadsIsRemovedOnTheNextCheck() {
        controller.onStartedInForeground(emptyList(), nowMs = 0L)
        assertEquals(1_000L, view.scheduledIn)

        controller.onScheduledUpdate(emptyList(), isIdle = true, nowMs = 1_000L)

        assertEquals(1, view.shown.size)
        assertEquals(1, view.removals)
        assertFalse(controller.isDisplayed)
    }

    @Test
    fun burstOfChangesPostsAtMostOncePerInterval() {
        repeat(50) { controller.onDownloadsChanged(listOf(downloading), isIdle = false, nowMs = it.toLong()) }

        assertEquals(1, view.shown.size)
    }
}
