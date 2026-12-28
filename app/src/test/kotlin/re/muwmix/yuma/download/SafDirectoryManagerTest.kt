package re.muwmix.yuma.download

import android.content.ContentResolver
import android.content.Context
import android.content.UriPermission
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SafDirectoryManagerTest {
    private val resolver = mockk<ContentResolver>(relaxed = true)
    private val context = mockk<Context>(relaxed = true) { every { contentResolver } returns resolver }
    private val treeUri = mockk<Uri>(relaxed = true)
    private val stored = mutableListOf<String?>()

    private fun manager(root: () -> DocumentFile?, resolverCalls: AtomicInteger = AtomicInteger()) =
        SafDirectoryManager(
            context = context,
            rootResolver = { resolverCalls.incrementAndGet(); root() },
            storeTreeUri = { stored += it },
        )

    private fun dir(name: String, writable: Boolean = true): DocumentFile =
        mockk(relaxed = true) {
            every { this@mockk.name } returns name
            every { isDirectory } returns true
            every { exists() } returns true
            every { canWrite() } returns writable
        }

    private fun permissionIsSaved() {
        val permission = mockk<UriPermission> { every { uri } returns treeUri }
        every { resolver.persistedUriPermissions } returns listOf(permission)
    }

    @Test
    fun `revoked permission clears the saved folder`() = runBlocking {
        val saf = manager(root = { throw SecurityException("revogada") })
        assertNull(saf.getOrCreateAlbumDirectory(treeUri, "Artista", "Album"))
        assertEquals(listOf<String?>(null), stored)
    }

    @Test
    fun `a folder that is out for now keeps the user choice`() = runBlocking {
        permissionIsSaved()
        val roots = listOf<() -> DocumentFile?>({ dir("root", writable = false) }, { null }, { throw SecurityException("cartão fora") })
        for (root in roots) {
            assertNull(manager(root = root).getOrCreateAlbumDirectory(treeUri, "Artista", "Album"))
        }
        assertEquals(emptyList<String?>(), stored)
    }

    @Test
    fun `the chosen folder is used again when it comes back`() = runBlocking {
        permissionIsSaved()
        val album = dir("Album")
        val artist = dir("Artista").also { every { it.findFile("Album") } returns album }
        val root = dir("root").also { every { it.findFile("Artista") } returns artist }
        var cardIsIn = false
        val saf = manager(root = { root.takeIf { cardIsIn } })

        assertNull(saf.getOrCreateAlbumDirectory(treeUri, "Artista", "Album"))
        cardIsIn = true
        assertSame(album, saf.getOrCreateAlbumDirectory(treeUri, "Artista", "Album"))
        assertEquals(emptyList<String?>(), stored)
    }

    @Test
    fun `a folder without write access and without the permission is cleared`() = runBlocking {
        val saf = manager(root = { dir("root", writable = false) })
        assertNull(saf.getOrCreateAlbumDirectory(treeUri, "Artista", "Album"))
        assertEquals(listOf<String?>(null), stored)
    }

    @Test
    fun `folder without write access is never persisted`() = runBlocking {
        val saf = manager(root = { dir("root", writable = false) })
        assertFalse(saf.persistTreeUri(treeUri))
        assertTrue(stored.isEmpty())
        verify { resolver.releasePersistableUriPermission(treeUri, any()) }
    }

    @Test
    fun `writable folder is persisted after the permission is taken`() = runBlocking {
        val saf = manager(root = { dir("root") })
        assertTrue(saf.persistTreeUri(treeUri))
        verify { resolver.takePersistableUriPermission(treeUri, any()) }
        assertEquals(1, stored.size)
    }

    @Test
    fun `concurrent downloads create the artist and album folders only once`() = runBlocking {
        val album = dir("Album")
        val artist = dir("Artista").also {
            every { it.findFile("Album") } returns null
            every { it.createDirectory("Album") } returns album
        }
        val root = dir("root").also {
            every { it.findFile("Artista") } returns null
            every { it.createDirectory("Artista") } returns artist
        }
        val saf = manager(root = { root })
        val results = (1..24).map {
            async(Dispatchers.Default) { saf.getOrCreateAlbumDirectory(treeUri, "Artista", "Album") }
        }.awaitAll()
        results.forEach { assertSame(album, it) }
        verify(exactly = 1) { root.createDirectory("Artista") }
        verify(exactly = 1) { artist.createDirectory("Album") }
    }

    @Test
    fun `cached album folder is reused without resolving the tree again`() = runBlocking {
        val album = dir("Album")
        val artist = dir("Artista").also { every { it.findFile("Album") } returns album }
        val root = dir("root").also { every { it.findFile("Artista") } returns artist }
        val calls = AtomicInteger()
        val saf = manager(root = { root }, resolverCalls = calls)
        assertSame(album, saf.getOrCreateAlbumDirectory(treeUri, "Artista", "Album"))
        assertSame(album, saf.getOrCreateAlbumDirectory(treeUri, "Artista", "Album"))
        assertSame(album, saf.findAlbumDirectory(treeUri, "Artista", "Album"))
        // Só a raiz passa por fromTreeUri; subpastas vêm do cache (nunca fromTreeUri numa subpasta).
        assertEquals(1, calls.get())
    }

    @Test
    fun `findAlbumDirectory skips DocumentFile lookup when permission is not persisted`() = runBlocking {
        val calls = AtomicInteger()
        val saf = manager(root = { dir("root") }, resolverCalls = calls)
        assertNull(saf.findAlbumDirectory(treeUri, "Artista", "Album"))
        assertEquals(0, calls.get())
    }

    @Test
    fun `fixSafDisplayName repairs doubled or missing extensions`() {
        assertEquals("Faixa.flac", fixSafDisplayName("Faixa.flac.flac", "Faixa", "flac"))
        assertEquals("Faixa.flac", fixSafDisplayName("Faixa", "Faixa", "flac"))
        assertEquals("Faixa.flac", fixSafDisplayName(null, "Faixa", "flac"))
        assertNull(fixSafDisplayName("Faixa.flac", "Faixa", "flac"))
        assertNull(fixSafDisplayName("Faixa (1).flac", "Faixa", "flac"))
    }
}
