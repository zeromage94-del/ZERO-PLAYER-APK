/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback

import moe.rukamori.archivetune.download.DownloadUtil
import moe.rukamori.archivetune.download.UpdateThrottle

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.getSystemService
import androidx.media3.common.C
import androidx.media3.common.util.NotificationUtil
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Scheduler
import dagger.hilt.android.AndroidEntryPoint
import moe.rukamori.archivetune.R
import javax.inject.Inject

/**
 * Shows its own foreground notification instead of the one built into [DownloadService]: that one
 * is posted again on every state change of every download, so batch downloads went over Android's
 * limit of 5 updates per second and the system dropped updates ("Shedding"). Here they are merged
 * into at most one per [NOTIFICATION_INTERVAL_MS].
 */
@AndroidEntryPoint
class ExoDownloadService : DownloadService(FOREGROUND_NOTIFICATION_ID_NONE) {
    @Inject
    lateinit var downloadUtil: DownloadUtil

    private val handler = Handler(Looper.getMainLooper())
    private val throttle = UpdateThrottle(NOTIFICATION_INTERVAL_MS)
    private val notificationRunnable = Runnable(::postNotification)
    private var notificationDisplayed = false
    private var notificationScheduled = false
    private var periodicUpdates = false

    private val downloadListener =
        object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) = onDownloadsAvailable()

            override fun onDownloadChanged(
                downloadManager: DownloadManager,
                download: Download,
                finalException: Exception?,
            ) {
                if (needsForeground(download)) {
                    periodicUpdates = true
                    requestNotificationUpdate()
                } else if (notificationDisplayed) {
                    requestNotificationUpdate()
                }
            }

            override fun onDownloadRemoved(
                downloadManager: DownloadManager,
                download: Download,
            ) {
                if (notificationDisplayed) requestNotificationUpdate()
            }

            override fun onIdle(downloadManager: DownloadManager) {
                periodicUpdates = false
            }

            override fun onWaitingForRequirementsChanged(
                downloadManager: DownloadManager,
                waitingForRequirements: Boolean,
            ) = updateRestartSchedule()
        }

    override fun onCreate() {
        super.onCreate()
        NotificationUtil.createNotificationChannel(
            this,
            CHANNEL_ID,
            R.string.downloading,
            0,
            NotificationUtil.IMPORTANCE_LOW,
        )
        downloadManager.addListener(downloadListener)
        if (downloadManager.isInitialized) onDownloadsAvailable()
        if (downloadManager.isWaitingForRequirements) updateRestartSchedule()
    }

    override fun onDestroy() {
        downloadManager.removeListener(downloadListener)
        handler.removeCallbacks(notificationRunnable)
        super.onDestroy()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == REMOVE_ALL_PENDING_DOWNLOADS) {
            downloadManager.currentDownloads.forEach { download ->
                downloadManager.removeDownload(download.request.id)
            }
        }
        // Started with startForegroundService(): Android requires startForeground() in a few seconds.
        val startedInForeground =
            intent?.action == ACTION_RESTART || intent?.getBooleanExtra(KEY_FOREGROUND, false) == true
        if (startedInForeground && !notificationDisplayed) postNotification()
        return super.onStartCommand(intent, flags, startId)
    }

    private fun needsForeground(download: Download) =
        download.state == Download.STATE_DOWNLOADING ||
            download.state == Download.STATE_REMOVING ||
            download.state == Download.STATE_RESTARTING

    private fun onDownloadsAvailable() {
        if (downloadManager.currentDownloads.any(::needsForeground)) {
            periodicUpdates = true
            requestNotificationUpdate()
        }
    }

    private fun requestNotificationUpdate() {
        if (notificationScheduled) return
        val delay = throttle.delayFrom(SystemClock.elapsedRealtime())
        if (delay == 0L) postNotification() else scheduleNotification(delay)
    }

    private fun scheduleNotification(delayMs: Long) {
        notificationScheduled = true
        handler.postDelayed(notificationRunnable, delayMs)
    }

    private fun postNotification() {
        handler.removeCallbacks(notificationRunnable)
        notificationScheduled = false
        val notification =
            getForegroundNotification(downloadManager.currentDownloads, downloadManager.notMetRequirements)
        if (notificationDisplayed) {
            getSystemService<NotificationManager>()?.notify(NOTIFICATION_ID, notification)
        } else {
            Util.setForegroundServiceNotification(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                "dataSync",
            )
            notificationDisplayed = true
        }
        throttle.onUpdated(SystemClock.elapsedRealtime())
        if (periodicUpdates) scheduleNotification(NOTIFICATION_INTERVAL_MS)
    }

    /**
     * [DownloadService] only uses [getScheduler] together with its own notification. As it does,
     * restart the downloads when the network is back, where Android lets a service start from the
     * background.
     */
    private fun updateRestartSchedule() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        if (downloadManager.isWaitingForRequirements) {
            scheduler.schedule(downloadManager.requirements, packageName, ACTION_RESTART)
        } else {
            scheduler.cancel()
        }
    }

    override fun getDownloadManager() = downloadUtil.downloadManager

    override fun getScheduler(): Scheduler = PlatformScheduler(this, JOB_ID)

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int,
    ): Notification {
        val activeDownloads = downloads.filter { it.state != Download.STATE_REMOVING }
        val totalPercentage =
            activeDownloads
                .sumOf { download ->
                    if (download.getPercentDownloaded() != C.PERCENTAGE_UNSET.toFloat()) {
                        download.getPercentDownloaded().toDouble()
                    } else {
                        0.0
                    }
                }.toInt()
        val hasKnownProgress = activeDownloads.any { it.getPercentDownloaded() != C.PERCENTAGE_UNSET.toFloat() }
        val contentText =
            if (downloads.size == 1) {
                Util.fromUtf8Bytes(downloads[0].request.data)
            } else {
                resources.getQuantityString(R.plurals.n_song, downloads.size, downloads.size)
            }
        return Notification
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.download)
            .setContentTitle(getString(R.string.downloading))
            .setContentText(contentText)
            .setProgress(
                100 * activeDownloads.size,
                totalPercentage,
                !hasKnownProgress && activeDownloads.isNotEmpty(),
            ).setOngoing(true)
            .setShowWhen(false)
            .addAction(
                Notification.Action
                    .Builder(
                        Icon.createWithResource(this, R.drawable.close),
                        getString(android.R.string.cancel),
                        PendingIntent.getService(
                            this,
                            0,
                            Intent(this, ExoDownloadService::class.java).setAction(REMOVE_ALL_PENDING_DOWNLOADS),
                            PendingIntent.FLAG_IMMUTABLE,
                        ),
                    ).build(),
            ).build()
    }

    /**
     * This helper will outlive the lifespan of a single instance of [ExoDownloadService]
     */
    class TerminalStateNotificationHelper(
        private val context: Context,
        private val notificationHelper: DownloadNotificationHelper,
        private var nextNotificationId: Int,
    ) : DownloadManager.Listener {
        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?,
        ) {
            if (download.state == Download.STATE_FAILED) {
                val notification =
                    notificationHelper.buildDownloadFailedNotification(
                        context,
                        R.drawable.error,
                        null,
                        Util.fromUtf8Bytes(download.request.data),
                    )
                NotificationUtil.setNotification(context, nextNotificationId++, notification)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "download"
        const val NOTIFICATION_ID = 1
        private const val NOTIFICATION_INTERVAL_MS = 1000L

        /** Same value as the private constant in [DownloadService]; declared in the manifest. */
        private const val ACTION_RESTART = "androidx.media3.exoplayer.downloadService.action.RESTART"
        const val JOB_ID = 1
        const val REMOVE_ALL_PENDING_DOWNLOADS = "REMOVE_ALL_PENDING_DOWNLOADS"
    }
}
