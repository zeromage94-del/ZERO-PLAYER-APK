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
