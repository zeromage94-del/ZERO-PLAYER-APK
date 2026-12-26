/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.app.job.JobScheduler
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cancels the downloads of every source: YouTube Music (Media3), Qobuz (WorkManager) and the
 * "download playlist" requests still looking for their tracks. Finished downloads are always kept.
 */
@Singleton
class DownloadCanceller
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val downloadUtil: DownloadUtil,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private var taskRemovedJob: Job? = null

        suspend fun cancelAll() {
            cancelYouTube(keepPaused = false)
            cancelQobuzDownloads(context)
        }

        /** "Cancel" on the notification of the YouTube Music downloads. */
        fun onYouTubeCancelled() {
            launchLogged { cancelYouTube(keepPaused = false) }
        }

        /**
         * The app was closed from the recent apps: nothing keeps downloading behind it. Downloads the
         * user paused and failures waiting for "try again" do not run by themselves, so they stay.
         */
        @Synchronized
        fun onTaskRemoved(): Job =
            taskRemovedJob?.takeIf(Job::isActive) ?: launchLogged {
                cancelYouTube(keepPaused = true)
                val qobuz = WorkManager.getInstance(context).getWorkInfosByTagFlow(FlacDownloader.TAG).first()
                if (qobuz.any { !it.state.isFinished }) cancelQobuzDownloads(context)
            }.also { taskRemovedJob = it }

        private suspend fun cancelYouTube(keepPaused: Boolean) {
            PlaylistDownloadCoordinator.stopIdentifying(context)
            val cancelled = withContext(Dispatchers.Main.immediate) { removeUnfinished(keepPaused) }
            PlaylistDownloadCoordinator.onYouTubeQueueCancelled(context, cancelled.toSet())
            cancelDownloadRestart(context)
            if (!keepPaused || cancelled.isNotEmpty()) downloadUtil.discardBatchSummary()
            NotificationManagerCompat.from(context).cancel(ExoDownloadService.NOTIFICATION_ID)
        }

        private fun removeUnfinished(keepPaused: Boolean): List<String> {
            val manager = downloadUtil.downloadManager
            return unfinishedDownloadIds(manager.currentDownloads, downloadUtil.downloads.value.values, keepPaused)
                .onEach(manager::removeDownload)
        }

        private fun launchLogged(block: suspend () -> Unit): Job =
            scope.launch {
                try {
                    block()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Timber.e(error, "Could not cancel the downloads")
                }
            }
    }

/**
 * Ids to remove when cancelling. The ones being transferred come last, so that removing one does not
 * start the next of the queue. [current] is the list of the download manager, which has no failures;
 * [known] completes it.
 */
internal fun unfinishedDownloadIds(
    current: Collection<Download>,
    known: Collection<Download>,
    keepPaused: Boolean,
): List<String> =
    (current + known)
        .distinctBy { it.request.id }
        .filter {
            when (it.state) {
                Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING -> true
                Download.STATE_STOPPED, Download.STATE_FAILED -> !keepPaused
                else -> false
            }
        }.sortedBy { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_RESTARTING }
        .map { it.request.id }

/** Cancels the whole Qobuz queue, including playlists that are still adding tracks to it. */
internal suspend fun cancelQobuzDownloads(context: Context) {
    FlacQueueState.clearPaused(context)
    val workManager = WorkManager.getInstance(context)
    val notifications = NotificationManagerCompat.from(context)
    notifications.cancelQobuz()
    PlaylistDownloadCoordinator.stopIdentifying(context)
    workManager.cancelAllWorkByTag(FlacDownloader.TAG).await()
    val finished =
        SpotifyPlaylistDownload
            .qobuzStates(workManager.getWorkInfosByTagFlow(FlacDownloader.TAG).first())
            .filterValues { it.state == WorkInfo.State.SUCCEEDED }
            .keys
    PlaylistDownloadCoordinator.onQobuzQueueCancelled(context, finished)
    workManager.pruneWork().await()
    // A track that was starting may have posted again before it stopped.
    notifications.cancelQobuz()
}

/** Before every YouTube Music download is deleted: no playlist request may keep waiting for them. */
internal suspend fun forgetYouTubeDownloads(context: Context) {
    val fallbacks =
        SpotifyPlaylistDownload
            .qobuzStates(WorkManager.getInstance(context).getWorkInfosByTagFlow(FlacDownloader.TAG).first())
            .filterValues {
                it.state == WorkInfo.State.SUCCEEDED &&
                    it.outputData.getString(FlacDownloader.OUT_FALLBACK_SOURCE) == FlacDownloader.FALLBACK_SOURCE_YOUTUBE
            }.keys
    PlaylistDownloadCoordinator.forgetYouTubeDownloads(context, fallbacks)
}

private fun NotificationManagerCompat.cancelQobuz() {
    cancel(FlacDownloadWorker.FLAC_DOWNLOAD_NOTIFICATION_ID)
    cancel(FlacDownloadWorker.FAILED_SUMMARY_ID)
}

/**
 * Cancels the job that restarts the YouTube Music downloads when the network is back. WorkManager
 * numbers its jobs from the same range, so the job is only cancelled when it is really ours.
 */
internal fun cancelDownloadRestart(context: Context) {
    val jobScheduler = context.getSystemService(JobScheduler::class.java) ?: return
    val job = jobScheduler.getPendingJob(ExoDownloadService.JOB_ID) ?: return
    if (job.service.className == PlatformScheduler.PlatformSchedulerService::class.java.name) {
        jobScheduler.cancel(ExoDownloadService.JOB_ID)
    }
}
