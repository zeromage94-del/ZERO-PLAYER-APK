/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback

import re.muwmix.yuma.download.DownloadCanceller
import re.muwmix.yuma.download.DownloadNotificationController
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.cancelDownloadRestart
import re.muwmix.yuma.download.createDownloadsPendingIntent
import re.muwmix.yuma.download.unfinishedDownloadIds
import re.muwmix.yuma.viewmodels.DownloadLibraryTab

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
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
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import dagger.hilt.android.AndroidEntryPoint
import re.muwmix.yuma.R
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

    @Inject
    lateinit var downloadCanceller: DownloadCanceller

    private val handler = Handler(Looper.getMainLooper())
    private val notificationRunnable: Runnable = Runnable { onScheduledUpdate() }
    private val notifications: DownloadNotificationController =
        DownloadNotificationController(
            view =
                object : DownloadNotificationController.View {
                    override fun show(
                        downloads: List<Download>,
                        alreadyShown: Boolean,
                    ) = postNotification(downloads, alreadyShown)

                    override fun remove() {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        getSystemService<NotificationManager>()?.cancel(NOTIFICATION_ID)
                    }

                    override fun scheduleUpdate(delayMs: Long) {
                        handler.postDelayed(notificationRunnable, delayMs)
                    }

                    override fun cancelScheduledUpdate() = handler.removeCallbacks(notificationRunnable)
                },
            intervalMs = NOTIFICATION_INTERVAL_MS,
        )

    private val downloadListener =
        object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) = updateNotification()

            override fun onDownloadChanged(
                downloadManager: DownloadManager,
                download: Download,
                finalException: Exception?,
            ) = updateNotification()

            override fun onDownloadRemoved(
                downloadManager: DownloadManager,
                download: Download,
            ) = updateNotification()

            override fun onIdle(downloadManager: DownloadManager) = notifications.clear()

            override fun onWaitingForRequirementsChanged(
                downloadManager: DownloadManager,
                waitingForRequirements: Boolean,
            ) {
                updateRestartSchedule()
                updateNotification()
            }

            override fun onRequirementsStateChanged(
                downloadManager: DownloadManager,
                requirements: Requirements,
                notMetRequirements: Int,
            ) = updateNotification()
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
        if (downloadManager.isInitialized) updateNotification()
        if (downloadManager.isWaitingForRequirements) updateRestartSchedule()
    }

    override fun onDestroy() {
        downloadManager.removeListener(downloadListener)
        notifications.clear()
        super.onDestroy()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == REMOVE_ALL_PENDING_DOWNLOADS) {
            unfinishedDownloadIds(downloadManager.currentDownloads, emptyList(), keepPaused = false)
                .forEach(downloadManager::removeDownload)
            notifications.clear()
            downloadCanceller.onYouTubeCancelled()
        }
        // Started with startForegroundService(): Android requires startForeground() in a few seconds.
        val startedInForeground =
            intent?.action == ACTION_RESTART || intent?.getBooleanExtra(KEY_FOREGROUND, false) == true
        if (startedInForeground) {
            notifications.onStartedInForeground(downloadManager.currentDownloads, SystemClock.elapsedRealtime())
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /**
     * Android 15+ gives a `dataSync` service 6 hours a day, then calls this and crashes the app if the service is
     * still in the foreground a few seconds later. Unfinished downloads stay in the index and resume on the next start.
     */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        notifications.clear() // leaves the foreground
        // a newer start command would keep the service alive, and with it the crash
        if (!stopSelfResult(startId)) stopSelf()
    }

    /** The app was closed from the recent apps. */
    override fun onTaskRemoved(rootIntent: Intent) {
        super.onTaskRemoved(rootIntent)
        downloadCanceller.onTaskRemoved()
    }

    private fun updateNotification(): Unit =
        notifications.onDownloadsChanged(
            downloadManager.currentDownloads,
            downloadManager.isIdle,
            SystemClock.elapsedRealtime(),
        )

    private fun onScheduledUpdate(): Unit =
        notifications.onScheduledUpdate(
            downloadManager.currentDownloads,
            downloadManager.isIdle,
            SystemClock.elapsedRealtime(),
        )

    private fun postNotification(
        downloads: List<Download>,
        alreadyShown: Boolean,
    ) {
        val notification = getForegroundNotification(downloads.toMutableList(), downloadManager.notMetRequirements)
        if (alreadyShown) {
            getSystemService<NotificationManager>()?.notify(NOTIFICATION_ID, notification)
        } else {
            Util.setForegroundServiceNotification(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
                "dataSync",
            )
        }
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
            cancelDownloadRestart(this)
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
        val waitingWifi = (notMetRequirements and Requirements.NETWORK_UNMETERED) != 0
        val waitingCharging = (notMetRequirements and Requirements.DEVICE_CHARGING) != 0
        val contentTitle =
            when {
                waitingWifi && waitingCharging -> getString(R.string.download_waiting_wifi_and_charging)
                waitingWifi -> getString(R.string.download_waiting_wifi)
                waitingCharging -> getString(R.string.download_waiting_charging)
                else -> getString(R.string.downloading)
            }
        val contentText =
            if (downloads.size == 1) {
                Util.fromUtf8Bytes(downloads[0].request.data)
            } else {
                resources.getQuantityString(R.plurals.n_song, downloads.size, downloads.size)
            }
        return Notification
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.download)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setContentIntent(createDownloadsPendingIntent(this, DownloadLibraryTab.PROGRESS))
            .setProgress(
                100 * activeDownloads.size,
                totalPercentage,
                !hasKnownProgress && activeDownloads.isNotEmpty() && !waitingWifi && !waitingCharging,
            ).setOngoing(activeDownloads.isNotEmpty())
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
