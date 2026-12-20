/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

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
    fun `the same track in the old Download folder is a copy and the current folder keeps it`() {
        val current = flac("A Horse with No Name", bits = 24, rate = 192_000, folder = "Music/ZeroPlayer/America, George Martin/America/")
        val legacy = flac("A Horse with No Name", bits = 24, rate = 192_000, folder = "Download/Zeroplayer/America, George Martin/America/")

        val group = plan(legacy, current).single()

        assertEquals(current, group.keep)
        assertEquals(listOf(legacy), group.extras)
    }

    @Test
    fun `a better copy in the old folder wins over a worse one in the current folder`() {
        val current = flac("Ventura Highway", folder = "Music/ZeroPlayer/America/Homecoming/")
        val legacy = flac("Ventura Highway", bits = 24, rate = 96_000, folder = "Download/Zeroplayer/America/Homecoming/")

        val group = plan(current, legacy).single()

        assertEquals(legacy, group.keep)
        assertEquals(listOf(current), group.extras)
    }

    @Test
    fun `the same name in different albums is not a copy`() {
        val one = flac("Intro", folder = "Music/ZeroPlayer/A/One/")
        val other = flac("Intro", folder = "Download/Zeroplayer/A/Two/")

        assertTrue(plan(one, other).isEmpty())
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
    fun `with different lengths only the longest copy stays`() {
        val cut = flac("Intro", bits = 24, rate = 96_000, seconds = 60)
        val full = flac("Intro (2)", seconds = 95)

        val group = plan(cut, full).single()

        assertEquals(full, group.keep)
        assertEquals(listOf(cut), group.extras)
    }

    @Test
    fun `a copy of unknown length loses to one with a known length`() {
        val known = flac("Song")
        val unknown = mp3("Song", null)

        val group = plan(unknown, known).single()

        assertEquals(known, group.keep)
        assertEquals(listOf(unknown), group.extras)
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
    fun `different versions, artists or missing tags are never copies`() {
        val studio = local("Music/A/", "Song.flac", "Song", "Band", bits = 16)
        val live = local("Download/B/", "Song live.flac", "Song (Ao Vivo)", "Band", bits = 24)
        val otherArtist = local("Download/D/", "Song.mp3", "Song", "Someone Else")
        val noArtist = local("Download/E/", "Song.mp3", "Song", null)
        val broken = local("Download/G/", "Song.mp3", "Song", "Band", healthy = false)

        assertTrue(cross(studio, live, otherArtist, noArtist, broken).isEmpty())
    }

    @Test
    fun `across folders only the longest copy stays`() {
        val cut = local("Music/A/", "Song.flac", "Song", "Band", bits = 24, seconds = 120.0)
        val full = local("Download/C/", "Song.mp3", "Song", "Band", seconds = 260.0)
        val unknown = local("Download/F/", "Song.mp3", "Song", "Band", seconds = null)

        val group = cross(cut, full, unknown).single()

        assertTrue(group.keep === full)
        assertEquals(setOf(cut, unknown), group.extras.toSet())
    }

    @Test
    fun `live and acoustic recordings in the app folders are listed, studio songs are not`() {
        val liveTitle = flac("Hotel California (Live)", folder = "Music/ZeroPlayer/Eagles/Hell Freezes Over/")
        val aoVivo = flac("Tempo Perdido - Ao Vivo", folder = "Music/ZeroPlayer/Legião Urbana/Como É Que Se Diz Eu Te Amo/")
        val liveAlbum = flac("Echoes", folder = "Download/Zeroplayer/Pink Floyd/Live at Pompeii/")
        val unplugged = flac("About A Girl", folder = "Music/ZeroPlayer/Nirvana/MTV Unplugged In New York/")
        val acustico = flac("Pais e Filhos", folder = "Music/ZeroPlayer/Legião Urbana/Acústico MTV/")
        val studioLive = flac("Live Forever", folder = "Music/ZeroPlayer/Oasis/Definitely Maybe/")
        val studioAlbum = flac("Violet", folder = "Music/ZeroPlayer/Hole/Live Through This/")
        val alive = flac("Alive", folder = "Music/ZeroPlayer/Pearl Jam/Ten/")

        val found =
            DownloadCleanupPlanner.liveOrAcousticVersions(
                listOf(liveTitle, aoVivo, liveAlbum, unplugged, acustico, studioLive, studioAlbum, alive),
            )

        assertEquals(setOf(liveTitle, aoVivo, liveAlbum, unplugged, acustico), found.toSet())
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
