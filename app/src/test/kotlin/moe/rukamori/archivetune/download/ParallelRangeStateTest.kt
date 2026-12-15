package moe.rukamori.archivetune.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class ParallelRangeStateTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `segment bounds cover full non-divisible file without overlap or gap`() {
        val total = 100_000_003L
        val segments = 4
        var cursor = 0L
        var sum = 0L
        for (idx in 0 until segments) {
            val start = ParallelRangeState.segmentStart(idx, total, segments)
            val end = ParallelRangeState.segmentEnd(idx, total, segments)
            val segTotal = ParallelRangeState.segmentTotal(idx, total, segments)
            assertEquals(cursor, start)
            assertEquals(end - start + 1L, segTotal)
            cursor = end + 1L
            sum += segTotal
        }
        assertEquals(total, cursor)
        assertEquals(total, sum)
    }

    @Test
    fun `save and loadValid resume exact segment offsets across retries`() {
        val tmp = File(tempFolder.root, ".job1.part")
        val meta = ParallelRangeState.metaFileFor(tmp)
        val total = 40_000_000L
        val fp = ParallelRangeState.fingerprintFor("song123", "HI_RES", 24, 96000)
        RandomAccessFile(tmp, "rw").use { it.setLength(total) }

        val written = longArrayOf(10_000_000L, 6_500_000L, 4_250_000L, 0L)
        ParallelRangeState(fp, total, 4, written).save(meta)

        val loaded = ParallelRangeState.loadValid(meta, tmp, fp, total, 4)
        assertNotNull(loaded)
        assertEquals(fp, loaded!!.fingerprint)
        assertEquals(total, loaded.totalBytes)
        assertEquals(4, loaded.segmentCount)
        assertArrayEquals(written, loaded.written)
        assertEquals(20_750_000L, loaded.totalWritten())
        assertFalse(loaded.isComplete())
    }

    @Test
    fun `isComplete returns true only when every segment reaches its exact length`() {
        val total = 20_000_001L
        val fp = ParallelRangeState.fingerprintFor("song123", "HI_RES", 24, 96000)
        val fullWritten = LongArray(4) { idx -> ParallelRangeState.segmentTotal(idx, total, 4) }
        assertTrue(ParallelRangeState(fp, total, 4, fullWritten).isComplete())

        val shortOne = fullWritten.copyOf().apply { this[3] = this[3] - 1L }
        assertFalse(ParallelRangeState(fp, total, 4, shortOne).isComplete())
    }

    @Test
    fun `loadValid rejects mismatched fingerprint, size, segment count or corrupt offset`() {
        val tmp = File(tempFolder.root, ".job2.part")
        val meta = ParallelRangeState.metaFileFor(tmp)
        val total = 20_000_000L
        val fp = ParallelRangeState.fingerprintFor("songA", "MAX", 24, 192000)
        RandomAccessFile(tmp, "rw").use { it.setLength(total) }
        ParallelRangeState(fp, total, 4, longArrayOf(1_000L, 2_000L, 3_000L, 4_000L)).save(meta)

        // Fingerprint mismatch
        assertNull(ParallelRangeState.loadValid(meta, tmp, "songB|MAX|24|192000", total, 4))
        // Total size mismatch
        assertNull(ParallelRangeState.loadValid(meta, tmp, fp, total + 1L, 4))
        // Segment count mismatch
        assertNull(ParallelRangeState.loadValid(meta, tmp, fp, total, 2))

        // Out-of-range offset inside meta
        meta.writeText("v=1\nfp=$fp\ntotal=$total\nsegments=4\nwritten=99999999,0,0,0\n")
        assertNull(ParallelRangeState.loadValid(meta, tmp, fp, total, 4))

        // Tmp file deleted
        tmp.delete()
        assertNull(ParallelRangeState.loadValid(meta, tmp, fp, total, 4))
    }

    @Test
    fun `deleteTempAndMeta removes both files cleanly`() {
        val tmp = File(tempFolder.root, ".job3.part").apply { writeText("data") }
        val meta = ParallelRangeState.metaFileFor(tmp).apply { writeText("meta") }
        assertTrue(tmp.exists())
        assertTrue(meta.exists())

        ParallelRangeState.deleteTempAndMeta(tmp)
        assertFalse(tmp.exists())
        assertFalse(meta.exists())
    }
}
