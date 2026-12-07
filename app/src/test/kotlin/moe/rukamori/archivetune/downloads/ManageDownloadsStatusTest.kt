package moe.rukamori.archivetune.downloads

import androidx.media3.exoplayer.offline.Download
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManageDownloadsStatusTest {

    @Test
    fun collectionWithActiveDownloads_neverShowsFailedStateWhileProgressing() {
        val status = computeAggregateDownloadStatus(
            listOf(
                Download.STATE_COMPLETED,
                Download.STATE_COMPLETED,
                Download.STATE_DOWNLOADING,
                Download.STATE_QUEUED,
                Download.STATE_FAILED,
            ),
        )

        assertTrue(status.isCollection)
        assertEquals(2, status.completedCount)
        assertEquals(1, status.failedCount)
        assertTrue(status.hasActiveWork)
        assertFalse(status.failed)
        assertFalse(status.paused)
    }

    @Test
    fun collectionWithOnlyCompletedAndFailedTracks_reportsAggregateFailure() {
        val status = computeAggregateDownloadStatus(
            listOf(
                Download.STATE_COMPLETED,
                Download.STATE_FAILED,
                Download.STATE_FAILED,
            ),
        )

        assertTrue(status.isCollection)
        assertEquals(1, status.completedCount)
        assertEquals(2, status.failedCount)
        assertFalse(status.hasActiveWork)
        assertTrue(status.failed)
        assertTrue(status.paused)
    }

    @Test
    fun singleFailedTrack_reportsFailed() {
        val status = computeAggregateDownloadStatus(listOf(Download.STATE_FAILED))

        assertFalse(status.isCollection)
        assertEquals(0, status.completedCount)
        assertEquals(1, status.failedCount)
        assertFalse(status.hasActiveWork)
        assertTrue(status.failed)
        assertTrue(status.paused)
    }
}
