package re.muwmix.yuma.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Continuar um parcial com bytes de outro arquivo gera um FLAC estragado que passa na conferência. */
class LinearResumeTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val part get() = File(temp.root, ".work.part")
    private val hiRes = ParallelRangeState.fingerprintFor("song", "HI_RES", 24, 96_000, "qbdlx")

    private fun partial(bytes: Int) = part.writeBytes(ByteArray(bytes))

    @Test
    fun theSameSourceContinuesFromWhereItStopped() {
        LinearResume.save(part, hiRes, 1_000L)
        partial(400)

        assertEquals(1_000L, LinearResume.resumableTotal(part, hiRes))
    }

    @Test
    fun anotherQualityOrAnotherSourceStartsOver() {
        LinearResume.save(part, hiRes, 1_000L)
        partial(400)

        assertNull(LinearResume.resumableTotal(part, ParallelRangeState.fingerprintFor("song", "HI_RES", 16, 44_100, "qbdlx")))
        assertNull(LinearResume.resumableTotal(part, ParallelRangeState.fingerprintFor("song", "HI_RES", 24, 96_000, "community:custom")))
    }

    @Test
    fun aPartialOfUnknownOriginStartsOver() {
        partial(400)
        assertNull(LinearResume.resumableTotal(part, hiRes))

        LinearResume.save(part, hiRes, -1L)
        assertNull("a file of unknown size is not resumable later", LinearResume.resumableTotal(part, hiRes))
    }

    @Test
    fun aPartialLargerThanTheFileStartsOver() {
        LinearResume.save(part, hiRes, 300L)
        partial(400)

        assertNull(LinearResume.resumableTotal(part, hiRes))
    }

    @Test
    fun deletingThePartialForgetsItsOrigin() {
        LinearResume.save(part, hiRes, 1_000L)
        partial(400)

        ParallelRangeState.deleteTempAndMeta(part)

        assertFalse(part.exists())
        assertFalse(LinearResume.sourceFileFor(part).exists())
    }

    @Test
    fun theServerMustContinueTheSameFileAtTheNextByte() {
        assertTrue(RangeSegmentValidator.continuesPartial("bytes 400-999/1000", 400L, 1_000L))
        assertTrue(RangeSegmentValidator.continuesPartial("bytes 400-999/*", 400L, 1_000L))
        assertFalse("other start", RangeSegmentValidator.continuesPartial("bytes 0-999/1000", 400L, 1_000L))
        assertFalse("other file", RangeSegmentValidator.continuesPartial("bytes 400-1999/2000", 400L, 1_000L))
        assertFalse(RangeSegmentValidator.continuesPartial(null, 400L, 1_000L))
    }

    @Test
    fun recognizesAFullDisk() {
        assertTrue(IOException("write failed: ENOSPC (No space left on device)").isStorageFull())
        assertTrue(IOException("outer", IOException("No space left on device")).isStorageFull())
        assertFalse(IOException("Connection reset").isStorageFull())
    }
}
