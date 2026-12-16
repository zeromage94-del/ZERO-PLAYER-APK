package moe.rukamori.archivetune.download

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import kotlin.io.path.createTempDirectory

class QobuzDownloadLibraryAndScannerTest {
    private fun fakeSong(id: String): Song =
        Song(
            song = SongEntity(
                id = id,
                title = "Track $id",
                dateDownload = LocalDateTime.of(2026, 12, 1, 10, 0),
            ),
            artists = emptyList(),
            album = null,
        )

    private fun fakeItem(id: String, uri: Uri): QobuzDownloadedItem =
        QobuzDownloadedItem(
            songId = id,
            title = "Track $id",
            artist = "Artist",
            album = "Album",
            thumbnailUrl = null,
            badge = "FLAC 24-bit",
            sizeBytes = 42_000_000L,
            fileUri = uri,
        )

    @Test
    fun `QobuzDownloadLibrary remove keeps dateDownload when Scoped Storage refuses delete and returns pending URIs`() = runTest {
        val context = mockk<Context>(relaxed = true)
        val downloadUtil = mockk<DownloadUtil>(relaxed = true)
        val uriOwned = mockk<Uri>(relaxed = true)
        val uriForeign = mockk<Uri>(relaxed = true)

        val songsInDb = mutableMapOf(
            "owned" to fakeSong("owned"),
            "foreign" to fakeSong("foreign"),
        )
        val updatedEntities = mutableListOf<SongEntity>()

        val database = mockk<MusicDatabase>(relaxed = true)
        coEvery { database.withTransaction<Unit>(any()) } coAnswers {
            val block = firstArg<suspend MusicDatabase.() -> Unit>()
            database.block()
        }
        every { database.getSongByIdBlocking(any()) } answers { songsInDb[firstArg()] }
        every { database.update(any<SongEntity>()) } answers {
            val entity = firstArg<SongEntity>()
            updatedEntities += entity
            songsInDb[entity.id] = songsInDb[entity.id]!!.copy(song = entity)
        }

        val pendingFiles = mutableSetOf("foreign")
        val fakeOps = object : QobuzFileOps {
            override suspend fun deleteTrack(item: QobuzDownloadedItem): FlacDownloader.DeleteFlacOutcome =
                if (item.songId == "owned") {
                    FlacDownloader.DeleteFlacOutcome.Deleted("/Music/ZeroPlayer/owned.flac")
                } else {
                    FlacDownloader.DeleteFlacOutcome.PendingSystemDelete(listOf(uriForeign))
                }

            override suspend fun stillExists(item: QobuzDownloadedItem): Boolean = item.songId in pendingFiles

            override fun createDeleteRequest(uris: List<Uri>): IntentSender? = null
        }

        val library = QobuzDownloadLibrary(context, database, downloadUtil, fakeOps)
        val ownedItem = fakeItem("owned", uriOwned)
        val foreignItem = fakeItem("foreign", uriForeign)

        val result = library.remove(listOf(ownedItem, foreignItem))

        assertEquals(listOf("owned"), result.removedIds)
        assertEquals(listOf(uriForeign), result.pendingDeleteUris)
        assertEquals(listOf(foreignItem), result.pendingItems)
        assertTrue(result.hasPendingSystemDelete)
        assertEquals(null, songsInDb["owned"]!!.song.dateDownload)
        assertTrue("Foreign item must keep dateDownload until system delete confirms", songsInDb["foreign"]!!.song.dateDownload != null)

        // User refuses system dialog -> file still exists -> dateDownload stays intact
        val clearedBeforeConfirm = library.finalizeRemoved(result.pendingItems)
        assertTrue(clearedBeforeConfirm.isEmpty())
        assertTrue(songsInDb["foreign"]!!.song.dateDownload != null)

        // User confirms system dialog -> file is gone -> dateDownload is cleared
        pendingFiles.remove("foreign")
        val clearedAfterConfirm = library.finalizeRemoved(result.pendingItems)
        assertEquals(listOf("foreign"), clearedAfterConfirm)
        assertEquals(null, songsInDb["foreign"]!!.song.dateDownload)
    }

    @Test
    fun `LibraryScanner quarantine uses safe copy fallback and returns pending URI when renameTo fails`() = runTest {
        val tempRoot = createTempDirectory("quarantine_test").toFile()
        try {
            val sourceFile = File(tempRoot, "duplicate.flac").apply { writeBytes(ByteArray(128) { 7 }) }
            val reviewDir = File(tempRoot, "ZeroPlayer")
            val pendingUri = mockk<Uri>(relaxed = true)
            var copyCalled = false
            var rollbackCalled = false

            val ops = object : LocalQuarantineOps {
                override fun rename(source: File, dest: File): Boolean = false
                override fun copyToReview(
                    source: File,
                    reviewDir: File,
                    targetFileName: String,
                    expectedSize: Long,
                ): CopiedReviewFile {
                    copyCalled = true
                    assertEquals(128L, expectedSize)
                    return CopiedReviewFile(rollback = { rollbackCalled = true })
                }

                override fun deleteOriginal(source: File): OriginalDeleteResult =
                    OriginalDeleteResult.PendingSystemDelete(pendingUri)

                override fun createDeleteRequest(uris: List<Uri>): IntentSender? = null
            }

            val scanner = LibraryScanner(
                context = mockk(relaxed = true),
                treeUriProvider = { "" },
                reviewRootDirProvider = { reviewDir },
                localOps = ops,
            )
            val track = ScannedTrack(
                path = "Artist/Album/duplicate.flac",
                size = 128L,
                problem = LibraryCheck.Problem.OK,
                info = null,
                file = sourceFile,
            )

            val result = scanner.quarantine(listOf(track))

            assertTrue(copyCalled)
            assertFalse(rollbackCalled)
            assertEquals(0, result.moved)
            assertEquals(1, result.copiedPendingDelete)
            assertEquals(0, result.failed)
            assertEquals(listOf(pendingUri), result.pendingDeleteUris)
            assertTrue(result.hasPendingSystemDelete)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `LibraryScanner quarantine rolls back copy and reports failure when original cannot be deleted or requested`() = runTest {
        val tempRoot = createTempDirectory("quarantine_rollback").toFile()
        try {
            val sourceFile = File(tempRoot, "broken.flac").apply { writeBytes(ByteArray(64) { 1 }) }
            var rollbackCalled = false

            val ops = object : LocalQuarantineOps {
                override fun rename(source: File, dest: File): Boolean = false
                override fun copyToReview(
                    source: File,
                    reviewDir: File,
                    targetFileName: String,
                    expectedSize: Long,
                ): CopiedReviewFile = CopiedReviewFile(rollback = { rollbackCalled = true })

                override fun deleteOriginal(source: File): OriginalDeleteResult = OriginalDeleteResult.Failed
                override fun createDeleteRequest(uris: List<Uri>): IntentSender? = null
            }

            val scanner = LibraryScanner(
                context = mockk(relaxed = true),
                treeUriProvider = { "" },
                reviewRootDirProvider = { File(tempRoot, "ZeroPlayer") },
                localOps = ops,
            )
            val track = ScannedTrack("broken.flac", 64L, LibraryCheck.Problem.NOT_FLAC, null, file = sourceFile)

            val result = scanner.quarantine(listOf(track))

            assertTrue(rollbackCalled)
            assertEquals(0, result.moved)
            assertEquals(0, result.copiedPendingDelete)
            assertEquals(1, result.failed)
            assertTrue(result.pendingDeleteUris.isEmpty())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `LibraryScanner quarantine succeeds via direct rename when ownership permits`() = runTest {
        val tempRoot = createTempDirectory("quarantine_rename").toFile()
        try {
            val sourceFile = File(tempRoot, "extra.flac").apply { writeBytes(ByteArray(32) { 3 }) }
            val ops = mockk<LocalQuarantineOps>(relaxed = true)
            every { ops.rename(any(), any()) } returns true

            val scanner = LibraryScanner(
                context = mockk(relaxed = true),
                treeUriProvider = { "" },
                reviewRootDirProvider = { File(tempRoot, "ZeroPlayer") },
                localOps = ops,
            )
            val track = ScannedTrack("extra.flac", 32L, LibraryCheck.Problem.OK, null, file = sourceFile)

            val result = scanner.quarantine(listOf(track))

            assertEquals(1, result.moved)
            assertEquals(0, result.copiedPendingDelete)
            assertEquals(0, result.failed)
            verify(exactly = 0) { ops.copyToReview(any(), any(), any(), any()) }
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
