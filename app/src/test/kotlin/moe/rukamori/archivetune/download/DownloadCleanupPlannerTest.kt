/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** These files are deleted for good: what stays and what is never touched matters most. */
class DownloadCleanupPlannerTest {
    private fun flac(
        name: String,
        bits: Int = 16,
        rate: Int = 44_100,
        seconds: Int = 163,
        folder: String = "Music/ZeroPlayer/The Smiths/The Smiths/",
        healthy: Boolean = true,
    ) = CleanupFile(
        folder, "$name.flac", 20_000_000L, mockk(), null,
        LibraryCheck.FlacInfo(rate, bits, 2, rate.toLong() * seconds), healthy,
    )

    private fun mp3(
        name: String,
        seconds: Double?,
    ) = CleanupFile("Music/ZeroPlayer/The Smiths/The Smiths/", "$name.mp3", 6_000_000L, mockk(), seconds, healthy = true)

    private fun plan(vararg files: CleanupFile) = DownloadCleanupPlanner.inferiorCopies(files.toList())

    @Test
    fun `the highest quality stays and every other copy goes`() {
        val cd = flac("This Charming Man - 2011 Remaster")
        val hiRes = flac("This Charming Man - 2011 Remaster (1)", bits = 24, rate = 96_000)
        val hiResAgain = flac("This Charming Man - 2011 Remaster (2)", bits = 24, rate = 96_000)
        val mp3 = mp3("This Charming Man - 2011 Remaster", 163.4)

        val group = plan(cd, mp3, hiResAgain, hiRes).single()

        assertEquals(24, group.keep.info?.bitsPerSample)
        assertEquals(setOf(cd, hiRes, hiResAgain, mp3) - group.keep, group.extras.toSet())
    }

    @Test
    fun `between equal copies the name without a number stays`() {
        val first = flac("Reunion")
        val again = flac("Reunion (1)")

        val group = plan(again, first).single()

        assertEquals(first, group.keep)
        assertEquals(listOf(again), group.extras)
    }

    @Test
    fun `other versions and parts of a song are not copies`() {
        val files =
            arrayOf(
                flac("Song"),
                flac("Song (Live)"),
                flac("Song - 2011 Remaster"),
                flac("Song (Acoustic)"),
                flac("Shine On (Pts. I-V)"),
                flac("Shine On (Pts. VI-IX)"),
            )
        assertTrue(plan(*files).isEmpty())
    }

    @Test
    fun `the same title in another album is not a copy`() {
        assertTrue(plan(flac("Song"), flac("Song", folder = "Music/ZeroPlayer/The Smiths/Best Of/")).isEmpty())
    }

    @Test
    fun `a file with another or unknown length is kept`() {
        assertTrue(plan(flac("Intro", seconds = 60), flac("Intro (2)", seconds = 95)).isEmpty())
        assertTrue(plan(flac("Song"), mp3("Song", null)).isEmpty())
    }

    @Test
    fun `an unreadable file is neither kept nor deleted`() {
        assertTrue(plan(flac("Song", bits = 24, healthy = false), flac("Song (1)")).isEmpty())
    }

    @Test
    fun `titles made only of symbols are not mixed up`() {
        assertTrue(plan(flac("!!!"), flac("+++")).isEmpty())
    }
}
