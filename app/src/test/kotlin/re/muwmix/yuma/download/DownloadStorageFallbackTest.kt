package re.muwmix.yuma.download

import android.content.ContentResolver
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** A chosen folder that stops accepting files must not fail the download. */
class DownloadStorageFallbackTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val resolver = mockk<ContentResolver>(relaxed = true)
    private val context =
        mockk<Context>(relaxed = true) {
            every { contentResolver } returns resolver
            every { applicationContext } returns this@mockk
        }

    @Before
    fun setUp() {
        mockkStatic(Environment::class, Uri::class, MediaScannerConnection::class)
        every { Environment.getExternalStoragePublicDirectory(any()) } returns temp.root
        every { Uri.fromFile(any()) } returns mockk(relaxed = true)
        every { MediaScannerConnection.scanFile(any(), any(), any(), any()) } just Runs
    }

    @After
    fun tearDown() = unmockkAll()

    private val defaultFile get() = File(temp.root, "ZeroPlayer/Artist/Album/Song.flac")

    private fun write(target: AlbumFolder) =
        DownloadStorage.writeWithFallback(context, target, "Artist", "Album", "Song", "flac", "audio/flac") { it.write(byteArrayOf(1, 2, 3)) }

    @Test
    fun theSameAttemptWritesToTheDefaultFolderWhenTheChosenOneRefuses() {
        val refusals: List<(DocumentFile) -> Unit> =
            listOf(
                { dir -> every { dir.createFile(any(), any()) } returns null },
                { dir -> every { dir.createFile(any(), any()) } throws SecurityException("revoked") },
                { dir ->
                    every { dir.createFile(any(), any()) } returns mockk(relaxed = true) { every { name } returns "Song.flac" }
                    every { resolver.openOutputStream(any()) } throws IOException("no space")
                },
            )
        for (refuse in refusals) {
            val dir = mockk<DocumentFile>(relaxed = true).also(refuse)

            val saved = write(AlbumFolder.Saf(context, dir))

            assertEquals(3L, saved.bytes)
            assertEquals(3L, defaultFile.length())
            defaultFile.delete()
        }
    }

    @Test
    fun aProviderThatCannotRenameStillGetsTheFileInTheChosenFolder() {
        val created = mutableListOf<String>()
        every { resolver.openOutputStream(any()) } answers { java.io.ByteArrayOutputStream() }
        val dir =
            mockk<DocumentFile>(relaxed = true) {
                every { createFile(any(), any()) } answers {
                    created += secondArg<String>()
                    mockk(relaxed = true) {
                        every { name } returns "${created.last()}.flac"
                        every { renameTo(any()) } returns false
                    }
                }
            }

        val saved = write(AlbumFolder.Saf(context, dir))

        assertEquals(listOf("Song.zp-new", "Song"), created)
        assertTrue(saved.displayPath, saved.displayPath.endsWith("Song.flac"))
        assertFalse("the chosen folder is kept", defaultFile.exists())
    }

    @Test
    fun aFailureInTheDefaultFolderIsReported() {
        val missing = AlbumFolder.FileFolder(context, File(temp.root, "missing"), writable = true)

        assertTrue(runCatching { write(missing) }.exceptionOrNull() is IOException)
        assertFalse(defaultFile.exists())
    }

    @Test
    fun theDefaultFolderIsCreatedOnDemand() {
        val target = DownloadStorage.defaultTarget(context, "Artist", "Album")

        assertTrue(target is DownloadStorage.Target.Ready)
        assertTrue(defaultFile.parentFile!!.isDirectory)
    }
}
