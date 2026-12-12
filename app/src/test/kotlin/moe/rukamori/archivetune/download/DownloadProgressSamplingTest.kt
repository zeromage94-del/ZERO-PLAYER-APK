package moe.rukamori.archivetune.download

import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import moe.rukamori.archivetune.ui.utils.HeaderDownloadState
import moe.rukamori.archivetune.ui.utils.headerDownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DownloadProgressSamplingTest {
    private fun download(
        percent: Float,
        bytes: Long = 0L,
        state: Int = Download.STATE_DOWNLOADING,
    ): Download {
        val progress =
            DownloadProgress().apply {
                percentDownloaded = percent
                bytesDownloaded = bytes
            }
        return Download(testDownload("any", state).request, state, 0L, 1L, 1L, 0, Download.FAILURE_REASON_NONE, progress)
    }

    @Test
    fun `only steps of one percent reach the screens`() {
        val before = mapOf("a" to download(10f), "b" to download(50f))
        assertFalse(isVisibleProgress(before, mapOf("a" to download(10.6f), "b" to download(50.9f))))
        assertTrue(isVisibleProgress(before, mapOf("a" to download(10.6f), "b" to download(51f))))
        assertTrue(isVisibleProgress(before, mapOf("a" to download(10f))))
        assertFalse(isVisibleProgress(emptyMap(), emptyMap()))
    }

    @Test
    fun `bytes count when the total size is unknown`() {
        val before = mapOf("a" to download(-1f, bytes = 0L))
        assertFalse(isVisibleProgress(before, mapOf("a" to download(-1f, bytes = 1_000L))))
        assertTrue(isVisibleProgress(before, mapOf("a" to download(-1f, bytes = 300_000L))))
        assertTrue(isVisibleProgress(before, mapOf("a" to download(0f, bytes = 1_000L))))
    }

    @Test
    fun `live progress never brings back a finished download`() {
        val states = mapOf("a" to download(0f), "b" to download(100f, state = Download.STATE_COMPLETED))
        assertSame(states, withLiveProgress(states, mapOf("b" to download(99f), "gone" to download(5f))))
        val merged = withLiveProgress(states, mapOf("a" to download(40f), "gone" to download(5f)))
        assertEquals(setOf("a", "b"), merged.keys)
        assertEquals(40f, merged.getValue("a").percentDownloaded)
    }

    @Test
    fun `header progress uses the live percentage`() {
        val states = mapOf("a" to download(0f), "b" to download(100f, state = Download.STATE_COMPLETED))
        assertEquals(HeaderDownloadState.Partial(0.75f), headerDownloadState(listOf("a", "b"), states, mapOf("a" to 50f)))
        assertEquals(HeaderDownloadState.Partial(0.5f), headerDownloadState(listOf("a", "b"), states))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a burst of requests is saved once and the last one is never lost`() =
        runTest {
            val saved = mutableListOf<Int>()
            val saver = CoalescedSaver<Int>(backgroundScope, intervalMs = 1_000L) { saved += it }
            runCurrent()
            (1..50).forEach { saver.request(it) }
            advanceTimeBy(999)
            assertEquals(emptyList<Int>(), saved)
            saver.request(51)
            advanceTimeBy(2)
            assertEquals(listOf(51), saved)
            saver.request(52)
            advanceTimeBy(1_001)
            assertEquals(listOf(51, 52), saved)
        }

    @Test
    fun `every download thread lowers its priority before it works`() {
        val order = java.util.Collections.synchronizedList(mutableListOf<String>())
        val done = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(1, backgroundThreadFactory("test-download") { order += "priority" })
        pool.execute {
            order += Thread.currentThread().name
            done.countDown()
        }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        pool.shutdown()
        assertEquals(listOf("priority", "test-download-1"), order)
    }
}
