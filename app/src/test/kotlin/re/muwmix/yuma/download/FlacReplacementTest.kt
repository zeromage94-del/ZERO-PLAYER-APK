package re.muwmix.yuma.download

import android.content.Context
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The old FLAC stays on disk, under another name, until the new one is written. */
class FlacReplacementTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context = mockk<Context>(relaxed = true)

    @Before
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.fromFile(any()) } returns mockk(relaxed = true)
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun setAsideNameKeepsTheExtension() {
        assertEquals("Song.zp-old.flac", FlacReplacement.setAsideName("Song.flac"))
        assertEquals("A.B.zp-old.flac", FlacReplacement.setAsideName("A.B.flac"))
    }

    @Test
    fun theSetAsideFileIsNotTakenForTheTrack() {
        val names = listOf(FlacReplacement.setAsideName("Tempo Perdido.flac"))

        assertNull(LibraryCheck.findExisting("Tempo Perdido", names))
    }

    @Test
    fun fileFolderRenamesAndRestores() {
        val folder = AlbumFolder.FileFolder(context, temp.root, writable = true)
        File(temp.root, "Song.flac").writeBytes(byteArrayOf(1, 2, 3))
        val original = folder.entries().single()

        val aside = folder.rename(original, FlacReplacement.setAsideName(original.name))

        assertNotNull(aside)
        assertFalse(File(temp.root, "Song.flac").exists())
        assertEquals(3L, File(temp.root, "Song.zp-old.flac").length())

        assertNotNull(folder.rename(aside!!, "Song.flac"))
        assertTrue(File(temp.root, "Song.flac").exists())
    }

    /** 60 s de FLAC 16/44.1 com tamanho plausível: passa na conferência de integridade. */
    private fun healthyFlac(name: String): File {
        val header =
            byteArrayOf(0x66, 0x4C, 0x61, 0x43, 0x00, 0x00, 0x00, 0x22) + ByteArray(34).also { info ->
                val samples = 44_100L * 60L
                info[10] = (44_100 shr 12).toByte()
                info[11] = (44_100 shr 4).toByte()
                info[12] = (((44_100 and 0xF) shl 4) or (1 shl 1) or (15 shr 4)).toByte()
                info[13] = (((15 and 0xF) shl 4) or ((samples shr 32) and 0xF).toInt()).toByte()
                for (i in 0 until 4) info[14 + i] = (samples shr (24 - 8 * i)).toByte()
            }
        return File(temp.root, name).apply { writeBytes(header.copyOf(5_000_000)) }
    }

    private fun recover(title: String = "Song"): Set<String> {
        val folder = AlbumFolder.FileFolder(context, temp.root, writable = true)
        val listed = DownloadStorage.recoverInterrupted(folder, folder.entries(), title).map { it.name }.toSet()
        assertEquals("the returned list matches the disk", temp.root.list()!!.toSet(), listed)
        return listed
    }

    @Test
    fun aReplacementInterruptedByProcessDeathGivesTheOldFileBack() {
        healthyFlac("Song.zp-old.flac")
        File(temp.root, "Song.zp-new.flac").writeBytes(byteArrayOf(1))

        assertEquals(setOf("Song.flac"), recover())
    }

    @Test
    fun leftoversGoAwayWhenTheNewFileIsComplete() {
        healthyFlac("Song.zp-old.flac")
        healthyFlac("Song.flac")

        assertEquals(setOf("Song.flac"), recover())
    }

    @Test
    fun aTruncatedNewFileLosesToTheOldOne() {
        val old = healthyFlac("Song.zp-old.flac").length()
        File(temp.root, "Song.flac").writeBytes(byteArrayOf(1, 2, 3))

        assertEquals(setOf("Song.flac"), recover())
        assertEquals(old, File(temp.root, "Song.flac").length())
    }

    @Test
    fun leftoversOfOtherTracksAreNotTouched() {
        healthyFlac("Other.zp-old.flac")
        File(temp.root, "Song (Live).zp-new.flac").writeBytes(byteArrayOf(1))

        assertEquals(setOf("Other.zp-old.flac", "Song (Live).zp-new.flac"), recover())
    }

    @Test
    fun aDownloadOnlyGetsTheTrackNameWhenComplete() {
        val folder = AlbumFolder.FileFolder(context, temp.root, writable = true)

        folder.write("Song", "flac", "audio/flac") { out ->
            out.write(1)
            assertFalse("still being written", File(temp.root, "Song.flac").exists())
        }
        assertEquals(listOf("Song.flac"), temp.root.list()!!.toList())

        runCatching { folder.write("Broken", "flac", "audio/flac") { throw java.io.IOException("disk") } }
        assertEquals(listOf("Song.flac"), temp.root.list()!!.toList())
    }

    @Test
    fun fileFolderRefusesToOverwrite() {
        val folder = AlbumFolder.FileFolder(context, temp.root, writable = true)
        File(temp.root, "Song.flac").writeBytes(byteArrayOf(1))
        File(temp.root, "Song.zp-old.flac").writeBytes(byteArrayOf(2))
        val original = folder.entries().first { it.name == "Song.flac" }

        assertNull(folder.rename(original, "Song.zp-old.flac"))
        assertEquals(1L, File(temp.root, "Song.flac").length())
    }
}
