package moe.rukamori.archivetune.downloads

import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.workDataOf
import moe.rukamori.archivetune.download.FlacDownloader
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
}
