/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import androidx.media3.exoplayer.offline.Download

/**
 * Decides when the notification of the YouTube Music downloads is shown, updated and removed. It is
 * never updated while nothing is being transferred: an update that arrived after the last download
 * used to bring the notification back with no download behind it. Main thread only.
 */
internal class DownloadNotificationController(
    private val view: View,
    private val intervalMs: Long,
) {
    interface View {
        fun show(
            downloads: List<Download>,
            alreadyShown: Boolean,
        )

        fun remove()

        fun scheduleUpdate(delayMs: Long)

        fun cancelScheduledUpdate()
    }

    private val throttle = UpdateThrottle(intervalMs)
    private var scheduled = false

    var isDisplayed = false
        private set

    /** A download was added, removed or changed state. */
    fun onDownloadsChanged(
        downloads: List<Download>,
        isIdle: Boolean,
        nowMs: Long,
    ) {
        if (downloads.any(::isTransferring)) {
            val delay = throttle.delayFrom(nowMs)
            when {
                delay == 0L -> post(downloads, nowMs)
                !scheduled -> schedule(delay)
            }
        } else if (isDisplayed && isIdle) {
            clear()
        }
    }

    /** The service was started with startForegroundService(): Android requires a notification right away. */
    fun onStartedInForeground(
        downloads: List<Download>,
        nowMs: Long,
    ) {
        if (!isDisplayed) post(downloads, nowMs)
    }

    fun onScheduledUpdate(
        downloads: List<Download>,
        isIdle: Boolean,
        nowMs: Long,
    ) {
        scheduled = false
        when {
            downloads.any(::isTransferring) -> post(downloads, nowMs)
            isIdle -> clear()
            // Between two downloads, or still loading the list: keep what is shown and look again.
            isDisplayed -> schedule(intervalMs)
        }
    }

    fun clear() {
        view.cancelScheduledUpdate()
        scheduled = false
        isDisplayed = false
        view.remove()
    }

    private fun post(
        downloads: List<Download>,
        nowMs: Long,
    ) {
        view.show(downloads, alreadyShown = isDisplayed)
        isDisplayed = true
        throttle.onUpdated(nowMs)
        schedule(intervalMs)
    }

    private fun schedule(delayMs: Long) {
        view.cancelScheduledUpdate()
        scheduled = true
        view.scheduleUpdate(delayMs)
    }

    private fun isTransferring(download: Download) =
        download.state == Download.STATE_DOWNLOADING || download.state == Download.STATE_RESTARTING
}
