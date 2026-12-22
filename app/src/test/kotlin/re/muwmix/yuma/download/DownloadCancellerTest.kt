/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import androidx.media3.exoplayer.offline.DownloadService
import io.mockk.Runs
import io.mockk.just
import re.muwmix.yuma.downloads.currentDownloadBatch
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.work.Data
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.common.util.concurrent.Futures
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.downloads.qobuzQueueOf
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.ui.screens.playlist.spotify.PlaylistTrackEvent
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

internal fun testDownload(
    id: String,
    state: Int,
): Download {
    val request = DownloadRequest.Builder(id, mockk<Uri>(relaxed = true)).build()
    val failure = if (state == Download.STATE_FAILED) Download.FAILURE_REASON_UNKNOWN else Download.FAILURE_REASON_NONE
    return Download(request, state, 0L, 1L, 1L, if (state == Download.STATE_STOPPED) 1 else 0, failure)
}

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadCancellerTest {
    @get:Rule
    val files = TemporaryFolder()

    private val context = mockk<Context>(relaxed = true)
    private val notifications = mockk<NotificationManagerCompat>(relaxed = true)
    private val workManager = mockk<WorkManager>()
    private val downloadManager = mockk<DownloadManager>(relaxed = true)
    private val downloadUtil = mockk<DownloadUtil>(relaxed = true)
    private val canceller = DownloadCanceller(context, downloadUtil)

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkStatic(SystemClock::class, NotificationManagerCompat::class)
        mockkObject(WorkManager.Companion, SpotifyPlaylistDownload)
        every { SystemClock.elapsedRealtime() } returns 1_000L
        every { NotificationManagerCompat.from(any()) } returns notifications
        every { WorkManager.getInstance(any()) } returns workManager
        every { context.applicationContext } returns context
        every { context.filesDir } returns files.root
        every { context.getSystemService(JobScheduler::class.java) } returns null
        val done = mockk<Operation> { every { result } returns Futures.immediateFuture(Operation.SUCCESS) }
        every { workManager.cancelAllWorkByTag(any()) } returns done
        every { workManager.pruneWork() } returns done
        qobuz()
        youtube()
    }

    @After
    fun tearDown() {
        PlaylistDownloadCoordinator.jobs.value.keys.forEach { PlaylistDownloadCoordinator.dismiss(it) }
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun work(
        id: String,
        workState: WorkInfo.State,
        workProgress: Data = Data.EMPTY,
        output: Data = Data.EMPTY,
        queuedAt: Long = 100L,
    ) = mockk<WorkInfo> {
        every { tags } returns
            setOf(FlacDownloader.TAG, FlacDownloader.SONG_TAG_PREFIX + id, FlacDownloader.QUEUED_TAG_PREFIX + queuedAt)
        every { outputData } returns output
        every { state } returns workState
        every { progress } returns workProgress
        every { runAttemptCount } returns 0
    }

    private fun qobuz(vararg infos: WorkInfo) {
        every { workManager.getWorkInfosByTagFlow(FlacDownloader.TAG) } returns flowOf(infos.toList())
    }

    private fun youtube(vararg downloads: Download) {
        every { downloadUtil.downloadManager } returns downloadManager
        every { downloadManager.currentDownloads } returns
            downloads.filter { it.state != Download.STATE_COMPLETED && it.state != Download.STATE_FAILED }
        every { downloadUtil.downloads } returns MutableStateFlow(downloads.associateBy { it.request.id })
    }

    /** A "download playlist" request that has queued [queuedIds] and is still looking for the other tracks. */
    private suspend fun identifyingPlaylist(
        playlistId: String,
        format: PlaylistDownloadFormat,
        vararg queuedIds: String,
    ) {
        coEvery { SpotifyPlaylistDownload.startSeeds(any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            val onEvent = arg<(PlaylistTrackEvent) -> Unit>(8)
            queuedIds.forEach { onEvent(PlaylistTrackEvent.Queued(it)) }
            awaitCancellation()
        }
        PlaylistDownloadCoordinator.startSeeds(context, mockk(), playlistId, emptyList(), emptySet(), format)
        withTimeout(5_000) {
            PlaylistDownloadCoordinator.jobs.first { it[playlistId]?.trackedIds?.size == queuedIds.size }
        }
    }

    private suspend fun awaitPhase(
        playlistId: String,
        phase: PlaylistDownloadPhase,
    ) = withTimeout(5_000) {
        PlaylistDownloadCoordinator.jobs.first { it[playlistId]?.phase == phase }.getValue(playlistId)
    }

    @Test
    fun cancelAllStopsYouTubeQobuzAndPlaylistRequests() = runBlocking {
        youtube(
            testDownload("active", Download.STATE_DOWNLOADING),
            testDownload("queued", Download.STATE_QUEUED),
            testDownload("paused", Download.STATE_STOPPED),
            testDownload("failed", Download.STATE_FAILED),
            testDownload("done", Download.STATE_COMPLETED),
        )
        identifyingPlaylist("playlist", PlaylistDownloadFormat.FLAC, "spotify:1")

        canceller.cancelAll()

        // The one being transferred goes last, so that removing it does not start the next one.
        verifyOrder {
            downloadManager.removeDownload("queued")
            downloadManager.removeDownload("active")
        }
        verify { downloadManager.removeDownload("paused") }
        verify { downloadManager.removeDownload("failed") }
        verify(exactly = 0) { downloadManager.removeDownload("done") }
        verifyOrder {
            workManager.cancelAllWorkByTag(FlacDownloader.TAG)
            workManager.pruneWork()
        }
        awaitPhase("playlist", PlaylistDownloadPhase.CANCELLED)
        verify { notifications.cancel(ExoDownloadService.NOTIFICATION_ID) }
        verify { downloadUtil.discardBatchSummary() }
        verify { notifications.cancel(FlacDownloadWorker.FLAC_DOWNLOAD_NOTIFICATION_ID) }
        verify { notifications.cancel(FlacDownloadWorker.FAILED_SUMMARY_ID) }
    }

    /** "Cancel" on the Qobuz notification: the whole queue, and no YouTube Music download. */
    @Test
    fun qobuzCancelEndsTheWholeQueueAndKeepsWhatWasDownloaded() = runBlocking {
        youtube(testDownload("active", Download.STATE_DOWNLOADING))
        identifyingPlaylist("playlist", PlaylistDownloadFormat.FLAC, "finished", "waiting")
        qobuz(work("finished", WorkInfo.State.SUCCEEDED), work("waiting", WorkInfo.State.CANCELLED))

        cancelQobuzDownloads(context)

        verify { workManager.cancelAllWorkByTag(FlacDownloader.TAG) }
        verify { workManager.pruneWork() }
        verify { notifications.cancel(FlacDownloadWorker.FLAC_DOWNLOAD_NOTIFICATION_ID) }
        verify { notifications.cancel(FlacDownloadWorker.FAILED_SUMMARY_ID) }
        verify(exactly = 0) { downloadManager.removeDownload(any()) }
        val job = awaitPhase("playlist", PlaylistDownloadPhase.CANCELLED)
        assertEquals(1, job.alreadyDownloaded)
        assertEquals(listOf("waiting"), job.trackedIds)
    }

    @Test
    fun closingTheAppStopsRunningDownloadsAndKeepsPausedAndFailedOnes() = runBlocking {
        youtube(
            testDownload("active", Download.STATE_DOWNLOADING),
            testDownload("queued", Download.STATE_QUEUED),
            testDownload("paused", Download.STATE_STOPPED),
            testDownload("failed", Download.STATE_FAILED),
        )
        qobuz(work("a", WorkInfo.State.RUNNING), work("b", WorkInfo.State.ENQUEUED))

        canceller.onTaskRemoved().join()

        verify { downloadManager.removeDownload("active") }
        verify { downloadManager.removeDownload("queued") }
        verify(exactly = 0) { downloadManager.removeDownload("paused") }
        verify(exactly = 0) { downloadManager.removeDownload("failed") }
        verify { workManager.cancelAllWorkByTag(FlacDownloader.TAG) }
        verify { notifications.cancel(ExoDownloadService.NOTIFICATION_ID) }
    }

    /** Without anything running, closing the app must not erase the failures waiting for "try again". */
    @Test
    fun closingTheAppWithNothingRunningKeepsTheQobuzHistory() = runBlocking {
        qobuz(work("a", WorkInfo.State.FAILED), work("b", WorkInfo.State.SUCCEEDED))

        canceller.onTaskRemoved().join()

        verify(exactly = 0) { workManager.cancelAllWorkByTag(any()) }
        verify(exactly = 0) { workManager.pruneWork() }
        verify(exactly = 0) { notifications.cancel(FlacDownloadWorker.FAILED_SUMMARY_ID) }
    }

    @Test
    fun restartJobIsCancelledOnlyWhenItIsNotAWorkManagerJob() {
        val jobScheduler = mockk<JobScheduler>(relaxed = true)
        every { context.getSystemService(JobScheduler::class.java) } returns jobScheduler

        fun pendingJobOf(service: String) {
            val component = mockk<ComponentName> { every { className } returns service }
            val job = mockk<JobInfo>()
            every { job.service } returns component
            every { jobScheduler.getPendingJob(ExoDownloadService.JOB_ID) } returns job
        }

        pendingJobOf("androidx.work.impl.background.systemjob.SystemJobService")
        cancelDownloadRestart(context)
        verify(exactly = 0) { jobScheduler.cancel(any()) }

        pendingJobOf("androidx.media3.exoplayer.scheduler.PlatformScheduler\$PlatformSchedulerService")
        cancelDownloadRestart(context)
        verify(exactly = 1) { jobScheduler.cancel(ExoDownloadService.JOB_ID) }
    }

    @Test
    fun qobuzQueueCountsUnfinishedTracksAndSumsTheirProgress() {
        val queue =
            qobuzQueueOf(
                listOf(
                    work("a", WorkInfo.State.RUNNING, workDataOf("done" to 30L, "total" to 100L, "speed" to 5L)),
                    work("b", WorkInfo.State.RUNNING, workDataOf("done" to 50L, "total" to 100L, "speed" to 7L)),
                    work("c", WorkInfo.State.ENQUEUED),
                    work("d", WorkInfo.State.SUCCEEDED, output = workDataOf(FlacDownloader.OUT_FINISHED_AT to 150L)),
                    work("e", WorkInfo.State.FAILED, output = workDataOf(FlacDownloader.OUT_FINISHED_AT to 160L)),
                    work("f", WorkInfo.State.CANCELLED),
                    // Finished by a version that did not write down the time.
                    work("g", WorkInfo.State.SUCCEEDED),
                ),
            )

        assertEquals(3, queue.count)
        assertEquals(0.4f, queue.progress!!, 0.001f)
        assertEquals(12L, queue.speedBytesPerSecond)
        assertEquals(1, queue.failedCount)
        val batch = currentDownloadBatch(queue.batchItems)!!
        assertEquals(listOf(1, 5, 1), listOf(batch.completed, batch.total, batch.failed))
        assertNull(qobuzQueueOf(listOf(work("c", WorkInfo.State.ENQUEUED))).progress)
    }

    @Test
    fun failedQobuzTracksKeepTheirReason() {
        fun failure(id: String, finishedAt: Long, reason: String, httpCode: Int) =
            work(
                id,
                WorkInfo.State.FAILED,
                output =
                    workDataOf(
                        "songId" to id,
                        "title" to "Title $id",
                        "artist" to "Artist",
                        FlacDownloader.OUT_FINISHED_AT to finishedAt,
                        FlacDownloader.OUT_FAILURE_REASON to reason,
                        FlacDownloader.OUT_HTTP_CODE to httpCode,
                    ),
            )
        val failed =
            qobuzQueueOf(
                listOf(
                    failure("a", 100L, "STORAGE_UNAVAILABLE", 0),
                    failure("b", 200L, "NETWORK_ERROR", 403),
                    failure("c", 50L, "FROM_ANOTHER_VERSION", 0),
                    work("d", WorkInfo.State.RUNNING),
                ),
            ).failedItems

        assertEquals(listOf("b", "a", "c"), failed.map { it.songId })
        assertEquals(FlacDownloader.FlacFailureReason.NETWORK_ERROR, failed[0].reason)
        assertEquals(403, failed[0].httpCode)
        assertEquals(FlacDownloader.FlacFailureReason.STORAGE_UNAVAILABLE, failed[1].reason)
        assertNull(failed[1].httpCode)
        assertNull(failed[2].reason)
    }

    /** "Cancel" on the notice at the top of the app: the playlist must not stay "in the queue". */
    @Test
    fun cancellingTheActiveDownloadsCancelsTheirPlaylistRequest() = runBlocking {
        mockkStatic(DownloadService::class)
        every { DownloadService.sendRemoveDownload(any(), any(), any(), any()) } just Runs
        identifyingPlaylist("mine", PlaylistDownloadFormat.YOUTUBE, "a", "b")
        identifyingPlaylist("other", PlaylistDownloadFormat.YOUTUBE, "c")

        PlaylistDownloadCoordinator.cancelYouTubeRequests(context, setOf("b"), completedYoutubeIds = setOf("a"))

        awaitPhase("mine", PlaylistDownloadPhase.CANCELLED)
        verify(timeout = 5_000) { DownloadService.sendRemoveDownload(any(), any(), "b", false) }
        verify(exactly = 0) { DownloadService.sendRemoveDownload(any(), any(), "a", any()) }
        assertEquals(PlaylistDownloadPhase.IDENTIFYING, PlaylistDownloadCoordinator.jobs.value.getValue("other").phase)
    }

    /** "Clear all downloads": the panel must not stay "in the queue" for songs that no longer exist. */
    @Test
    fun clearingTheDownloadsForgetsTheirPlaylistRequests() = runBlocking {
        qobuz(
            work("fromQobuz", WorkInfo.State.SUCCEEDED),
            work(
                "fromYouTube",
                WorkInfo.State.SUCCEEDED,
                output = workDataOf(FlacDownloader.OUT_FALLBACK_SOURCE to FlacDownloader.FALLBACK_SOURCE_YOUTUBE),
            ),
            work("waiting", WorkInfo.State.ENQUEUED),
        )
        identifyingPlaylist("youtube", PlaylistDownloadFormat.YOUTUBE, "a", "b")
        identifyingPlaylist("flac", PlaylistDownloadFormat.FLAC, "fromQobuz", "fromYouTube", "waiting")

        forgetYouTubeDownloads(context)

        val jobs = PlaylistDownloadCoordinator.jobs.value
        assertEquals(setOf("flac"), jobs.keys)
        assertEquals(listOf("fromQobuz", "waiting"), jobs.getValue("flac").trackedIds)
        assertEquals(PlaylistDownloadPhase.IDENTIFYING, jobs.getValue("flac").phase)
    }

    @Test
    fun aTrackCancelledAloneLeavesItsPlaylistRequest() = runBlocking {
        identifyingPlaylist("playlist", PlaylistDownloadFormat.YOUTUBE, "a", "b")

        PlaylistDownloadCoordinator.onYouTubeTracksCancelled(context, setOf("b"))

        val job = PlaylistDownloadCoordinator.jobs.value.getValue("playlist")
        assertEquals(listOf("a"), job.trackedIds)
        assertEquals(PlaylistDownloadPhase.IDENTIFYING, job.phase)
    }
}
