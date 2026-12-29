package re.muwmix.yuma.downloads

import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.workDataOf
import re.muwmix.yuma.download.FlacDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class DownloadBatchProgressTest {
    private fun done(queued: Long, finished: Long) = DownloadBatchItem(queued, finished)

    private fun failed(queued: Long, finished: Long) = DownloadBatchItem(queued, finished, failed = true)

    private fun waiting(queued: Long, progress: Float = 0f) = DownloadBatchItem(queued, null, progress = progress)

    @Test
    fun countsTheWholeBatchAndLeavesEarlierOnesOut() {
        val batch =
            currentDownloadBatch(
                listOf(
                    // Yesterday.
                    done(10, 20),
                    failed(11, 21),
                    // This batch: the first songs finished before the last ones were queued.
                    done(1_000, 1_500),
                    done(1_400, 1_900),
                    failed(1_450, 1_800),
                    waiting(1_850, progress = 0.5f),
                    waiting(1_860),
                ),
            )

        assertEquals(DownloadBatchProgress(completed = 2, total = 5, failed = 1, fraction = 0.5f), batch)
    }

    @Test
    fun withNothingWaitingItIsTheBatchOfTheLastFailure() {
        val batch = currentDownloadBatch(listOf(done(10, 20), done(100, 300), failed(200, 250)))

        assertEquals(2, batch!!.total)
        assertEquals(1, batch.completed)
        assertEquals(1, batch.failed)
    }

    @Test
    fun thereIsNoBatchWhenEverythingFinished() {
        assertNull(currentDownloadBatch(emptyList()))
        assertNull(currentDownloadBatch(listOf(done(10, 20))))
    }

    @Test
    fun qobuzQueueCountsRetryingWaitingAndFallbackItems() {
        val waitingWork =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.ENQUEUED,
                tags = setOf(FlacDownloader.TAG),
                outputData = Data.EMPTY,
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )
        val retryingWork =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.ENQUEUED,
                tags = setOf(FlacDownloader.TAG),
                outputData = Data.EMPTY,
                progress = Data.EMPTY,
                runAttemptCount = 2,
                generation = 0,
            )
        val fallbackWork =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.SUCCEEDED,
                tags = setOf(FlacDownloader.TAG),
                outputData = workDataOf(
                    FlacDownloader.OUT_FALLBACK_SOURCE to FlacDownloader.FALLBACK_SOURCE_YOUTUBE,
                    FlacDownloader.OUT_FALLBACK_ID to "abc123",
                ),
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )
        val queue = qobuzQueueOf(listOf(waitingWork, retryingWork, fallbackWork))
        assertEquals(2, queue.count)
        assertEquals(1, queue.waitingCount)
        assertEquals(1, queue.retryingCount)
        assertEquals(1, queue.fallbackCount)
        assertEquals(2, queue.batchItems.size)
    }

    @Test
    fun qobuzQueueIgnoresHistoricalFallbacksAndUpgradingTracks() {
        val oldFallback1 =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.SUCCEEDED,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}song1", "${FlacDownloader.QUEUED_TAG_PREFIX}100"),
                outputData = workDataOf(
                    FlacDownloader.OUT_FALLBACK_SOURCE to FlacDownloader.FALLBACK_SOURCE_YOUTUBE,
                    FlacDownloader.OUT_FALLBACK_ID to "song1",
                    FlacDownloader.OUT_FINISHED_AT to 200L,
                ),
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )
        val oldFallback2 =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.SUCCEEDED,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}song2", "${FlacDownloader.QUEUED_TAG_PREFIX}110"),
                outputData = workDataOf(
                    FlacDownloader.OUT_FALLBACK_SOURCE to FlacDownloader.FALLBACK_SOURCE_YOUTUBE,
                    FlacDownloader.OUT_FALLBACK_ID to "song2",
                    FlacDownloader.OUT_FINISHED_AT to 210L,
                ),
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )
        val currentUpgrade =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.RUNNING,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}song1", "${FlacDownloader.QUEUED_TAG_PREFIX}1000"),
                outputData = Data.EMPTY,
                progress = workDataOf("done" to 50L, "total" to 100L),
                runAttemptCount = 0,
                generation = 0,
            )
        val currentBatchFallback =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.SUCCEEDED,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}song3", "${FlacDownloader.QUEUED_TAG_PREFIX}1010"),
                outputData = workDataOf(
                    FlacDownloader.OUT_FALLBACK_SOURCE to FlacDownloader.FALLBACK_SOURCE_YOUTUBE,
                    FlacDownloader.OUT_FALLBACK_ID to "song3",
                    FlacDownloader.OUT_FINISHED_AT to 1050L,
                ),
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )

        // Upgrading song1 after earlier batch fallbacks: only song3 from the current batch counts.
        val activeQueue = qobuzQueueOf(listOf(oldFallback1, oldFallback2, currentUpgrade, currentBatchFallback))
        assertEquals(1, activeQueue.count)
        assertEquals(1, activeQueue.fallbackCount)

        // When no current-batch fallbacks exist, historical fallbacks must report 0.
        val cleanUpgradeQueue = qobuzQueueOf(listOf(oldFallback1, oldFallback2, currentUpgrade))
        assertEquals(0, cleanUpgradeQueue.fallbackCount)

        // Once the batch finishes with no failures, fallbackCount is 0.
        val doneUpgrade =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.SUCCEEDED,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}song1", "${FlacDownloader.QUEUED_TAG_PREFIX}1000"),
                outputData = workDataOf(FlacDownloader.OUT_FINISHED_AT to 1100L),
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )
        assertEquals(0, qobuzQueueOf(listOf(oldFallback1, oldFallback2, doneUpgrade)).fallbackCount)
    }

    @Test
    fun qobuzQueueDropsFailedWorkOnceSupersededByRetryOrSuccess() {
        val oldFailure =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.FAILED,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}songX", "${FlacDownloader.QUEUED_TAG_PREFIX}100"),
                outputData = workDataOf(
                    "songId" to "songX",
                    "title" to "Song X",
                    "artist" to "Artist",
                    FlacDownloader.OUT_FINISHED_AT to 200L,
                    FlacDownloader.OUT_FAILURE_REASON to FlacDownloader.FlacFailureReason.NETWORK_ERROR.name,
                ),
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )
        val runningRetry =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.RUNNING,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}songX", "${FlacDownloader.QUEUED_TAG_PREFIX}500"),
                outputData = Data.EMPTY,
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )
        val succeededLater =
            WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.SUCCEEDED,
                tags = setOf(FlacDownloader.TAG, "${FlacDownloader.SONG_TAG_PREFIX}songX", "${FlacDownloader.QUEUED_TAG_PREFIX}500"),
                outputData = workDataOf(FlacDownloader.OUT_FINISHED_AT to 600L),
                progress = Data.EMPTY,
                runAttemptCount = 0,
                generation = 0,
            )

        assertEquals(0, qobuzQueueOf(listOf(oldFailure, runningRetry)).failedCount)
        assertEquals(0, qobuzQueueOf(listOf(oldFailure, runningRetry)).failedItems.size)
        assertEquals(0, qobuzQueueOf(listOf(oldFailure, succeededLater)).failedCount)
        assertEquals(0, qobuzQueueOf(listOf(oldFailure, succeededLater)).failedItems.size)
    }
}
