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

    private fun local(
        folder: String,
        name: String,
        title: String?,
        artist: String?,
        seconds: Double? = 210.0,
        size: Long = 8_000_000L,
        bits: Int? = null,
        healthy: Boolean = true,
    ) = CleanupFile(
        folder, name, size, mockk(), seconds,
        bits?.let { LibraryCheck.FlacInfo(44_100, it, 2, 44_100L * (seconds ?: 0.0).toLong()) },
        healthy, title, artist,
    )

    private fun cross(vararg files: CleanupFile) = DownloadCleanupPlanner.crossFolderCopies(files.toList())

    @Test
    fun `copies in different folders collapse to the best one`() {
        val hiRes = local("Music/ZeroPlayer/Wiz Khalifa/Album/", "Young, Wild & Free.flac", "Young, Wild & Free", "Wiz Khalifa", bits = 24)
        val exported = local("Download/Zeroplayer/", "Young, Wild & Free.flac", "Young, Wild & Free (part. Bruno Mars)", "Wiz Khalifa, Snoop Dogg", bits = 16)
        val mp3 = local("Download/MUSGA/", "wiz - young wild free.mp3", "Young, Wild & Free", "Wiz Khalifa feat. Snoop Dogg")

        val groups = cross(mp3, exported, hiRes)

        assertEquals(1, groups.size)
        assertTrue(groups[0].keep === hiRes)
        assertEquals(setOf(exported, mp3), groups[0].extras.toSet())
    }

    @Test
    fun `different versions, lengths, artists or missing tags are never touched`() {
        val studio = local("Music/A/", "Song.flac", "Song", "Band", bits = 16)
        val live = local("Download/B/", "Song live.flac", "Song (Ao Vivo)", "Band", bits = 24)
        val otherLength = local("Download/C/", "Song.mp3", "Song", "Band", seconds = 260.0)
        val otherArtist = local("Download/D/", "Song.mp3", "Song", "Someone Else")
        val noArtist = local("Download/E/", "Song.mp3", "Song", null)
        val unknownLength = local("Download/F/", "Song.mp3", "Song", "Band", seconds = null)
        val broken = local("Download/G/", "Song.mp3", "Song", "Band", healthy = false)

        assertTrue(cross(studio, live, otherLength, otherArtist, noArtist, unknownLength, broken).isEmpty())
    }

    @Test
    fun `between equal lossy copies the bigger file stays`() {
        val small = local("Download/A/", "Track.mp3", "Track", "Artist", size = 3_000_000L)
        val big = local("Download/B/", "Track.mp3", "Track", "Artist", size = 9_000_000L)

        val groups = cross(small, big)

        assertTrue(groups.single().keep === big)
        assertEquals(listOf(small), groups.single().extras)
    }
}
