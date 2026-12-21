package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlacDownloadWorkerThrottleTest {

    @Test
    fun parallelSegmentsScaleWithFileSize() {
        // Anti-bloqueio: no máximo 2 conexões por faixa, e só em arquivos Hi-Res grandes.
        assertEquals(1, FlacDownloadWorker.parallelSegmentsFor(512 * 1024L))
        assertEquals(1, FlacDownloadWorker.parallelSegmentsFor(8L * 1024L * 1024L))
        assertEquals(2, FlacDownloadWorker.parallelSegmentsFor(35L * 1024L * 1024L))
        assertEquals(2, FlacDownloadWorker.parallelSegmentsFor(512L * 1024L * 1024L))
    }

    @Test
    fun parallelChunksAreSmallBlocksNeverFewerThanConnections() {
        val mb = 1024L * 1024L
        // 8 MB: 1 conexão e 1 bloco.
        assertEquals(1, FlacDownloadWorker.parallelChunksFor(8L * mb))
        // 110 MB Hi-Res: blocos de 8 MB -> 14 (o último menor).
        assertEquals(14, FlacDownloadWorker.parallelChunksFor(110L * mb))
        // Exatamente múltiplo de 8 MB não cria bloco vazio.
        assertEquals(16, FlacDownloadWorker.parallelChunksFor(128L * mb))
        // 20 MB: 2 conexões e 3 blocos de 8 MB (o último menor).
        assertEquals(3, FlacDownloadWorker.parallelChunksFor(20L * mb))
    }

    @Test
    fun parallelChunksCoverWholeFileWithoutGapOrOverlap() {
        for (total in listOf(2L * 1024 * 1024 + 7, 37_123_457L, 110L * 1024 * 1024 + 3, 512L * 1024 * 1024)) {
            val chunks = FlacDownloadWorker.parallelChunksFor(total)
            var expectedStart = 0L
            for (idx in 0 until chunks) {
                val segTotal = ParallelRangeState.segmentTotal(idx, total, chunks)
                if (segTotal == 0L) continue
                assertEquals(expectedStart, ParallelRangeState.segmentStart(idx, total, chunks))
                assertTrue(segTotal <= FlacDownloadWorker.PARALLEL_CHUNK_BYTES)
                expectedStart += segTotal
            }
            assertEquals(total, expectedStart)
        }
    }

    @Test
    fun emitsWhenBothWorkerAndGlobalIntervalsElapsed() {
        val t0 = 10_000_000_000L
        assertTrue(
            shouldEmitForegroundUpdate(
                nowNs = t0 + 2_000_000_000L,
                lastWorkerAtNs = t0,
                lastGlobalAtNs = t0 + 800_000_000L,
            ),
        )
    }

    @Test
    fun blocksSameWorkerBeforePerWorkerIntervalEvenWhenGlobalQuiet() {
        val t0 = 10_000_000_000L
        assertFalse(
            shouldEmitForegroundUpdate(
                nowNs = t0 + 1_500_000_000L,
                lastWorkerAtNs = t0,
                lastGlobalAtNs = t0,
            ),
        )
    }

    @Test
    fun startErrorAndSummaryNotificationsShareTheGlobalInterval() = kotlinx.coroutines.runBlocking {
        // Toda notificação passa pelo mesmo intervalo global (1,2 s), também as de início e de erro.
        FlacDownloadWorker.awaitNotificationSlot()
        val start = System.nanoTime()
        FlacDownloadWorker.awaitNotificationSlot()
        val elapsedMs = (System.nanoTime() - start) / 1_000_000L
        assertTrue("waited only $elapsedMs ms", elapsedMs >= 1_100L)
    }

    @Test
    fun blocksBurstAcrossParallelWorkersWithinGlobalWindow() {
        val t0 = 10_000_000_000L
        // Worker itself waited > 2s, but another worker notified 250ms ago (< 1s global window).
        assertFalse(
            shouldEmitForegroundUpdate(
                nowNs = t0 + 2_500_000_000L,
                lastWorkerAtNs = t0,
                lastGlobalAtNs = t0 + 2_250_000_000L,
            ),
        )
    }
}
