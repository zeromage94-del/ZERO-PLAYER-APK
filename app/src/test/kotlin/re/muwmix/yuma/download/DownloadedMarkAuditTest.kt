package re.muwmix.yuma.download

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.constants.DownloadLocationUriKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.OfflineSongProjection
import re.muwmix.yuma.utils.dataStore
import java.time.LocalDateTime

/** The audit that runs on each return to the app, with a downloads folder chosen by the user. */
class DownloadedMarkAuditTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val songId = "downloaded_mark_audit"
    private val chosenFolder = mockk<Uri>()
    private val resolver = mockk<ContentResolver>(relaxed = true)
    private val index = mockk<SharedPreferences>(relaxed = true)
    private val volumes = mockk<SharedPreferences>(relaxed = true)
    private val store = mockk<DataStore<Preferences>>()
    private val context =
        mockk<Context>(relaxed = true) {
            every { applicationContext } returns this@mockk
            every { contentResolver } returns resolver
            every { cacheDir } answers { temp.root }
            every { externalCacheDir } returns null
            every { getSharedPreferences("local_audio_index", any()) } returns index
            every { getSharedPreferences("local_media_volumes", any()) } returns volumes
        }
    private val database = mockk<MusicDatabase>(relaxed = true)

    @Before
    fun setUp() {
        mockkStatic(Environment::class, Uri::class, ContextCompat::class, DocumentsContract::class)
        mockkStatic("re.muwmix.yuma.utils.DataStoreKt")
        mockkObject(DownloadStorage)
        every { context.dataStore } returns store
        every { store.data } returns flowOf(preferencesOf(DownloadLocationUriKey to "content://chosen/tree/folder"))
        every { ContextCompat.checkSelfPermission(any(), any()) } returns PackageManager.PERMISSION_GRANTED
        every { Environment.getExternalStoragePublicDirectory(any()) } answers { temp.root }
        every { Environment.getExternalStorageDirectory() } answers { temp.root }
        every { Uri.parse(any()) } answers {
            val value = firstArg<String>()
            mockk(relaxed = true) { every { this@mockk.toString() } returns value }
        }
        // O índice é um só para todos os testes: outro teste pode ter deixado nele um arquivo que não é do MediaStore.
        every { DocumentsContract.isTreeUri(any()) } returns false
        every { Environment.getExternalStorageState(any()) } returns Environment.MEDIA_UNMOUNTED
        every { DocumentsContract.getTreeDocumentId(any()) } returns "folder"
        every { DocumentsContract.buildChildDocumentsUriUsingTree(any(), any()) } returns chosenFolder
        every { DownloadStorage.allDownloadRootEntries(any(), any()) } returns emptyList()
        val phone =
            mockk<StorageVolume> {
                every { isPrimary } returns true
                every { state } returns Environment.MEDIA_MOUNTED
            }
        val storage = mockk<StorageManager> { every { storageVolumes } returns listOf(phone) }
        every { context.getSystemService(StorageManager::class.java) } returns storage
        every { index.getString(any(), any()) } returns null
        mediaStoreHas()
        chosenFolderHas()

        coEvery { database.allSongsOfflineProjection() } returns
            listOf(OfflineSongProjection(id = songId, title = "Song", isLocal = false, dateDownload = LocalDateTime.now()))
        coEvery { database.withTransaction<Unit>(any()) } coAnswers {
            val block = firstArg<suspend MusicDatabase.() -> Unit>()
            database.block()
        }
    }

    @After
    fun tearDown() = unmockkAll()

    private fun mediaStoreHas(vararg ids: Long) {
        every { resolver.query(any(), any(), any(), any(), any()) } answers {
            var row = -1
            mockk<Cursor>(relaxed = true) {
                every { moveToNext() } answers { ++row < ids.size }
                every { getLong(0) } answers { ids[row] }
                every { getString(1) } returns "${temp.root.path}/Music/song.flac"
            }
        }
    }

    private fun chosenFolderHas(vararg names: String) {
        every { resolver.query(chosenFolder, any(), any(), any(), any()) } answers {
            var row = -1
            mockk<Cursor>(relaxed = true) {
                every { getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID) } returns 0
                every { getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME) } returns 1
                every { getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE) } returns 2
                every { getColumnIndex(DocumentsContract.Document.COLUMN_SIZE) } returns 3
                every { moveToNext() } answers { ++row < names.size }
                every { getString(0) } answers { "folder/${names[row]}" }
                every { getString(1) } answers { names[row] }
                every { getString(2) } returns "audio/mp4"
                every { isNull(3) } returns false
                every { getLong(3) } returns 5_000_000L
            }
        }
    }

    private fun registeredFile(uri: String) {
        every { index.getString(songId, any()) } returns "flac|24|96000|50000000|$uri"
    }

    private fun audit() {
        runBlocking { OfflineConsistencyAuditor.auditAndRepair(context, database, emptySet()) }
    }

    private fun assertMarkRemoved(removed: Boolean) =
        verify(exactly = if (removed) 1 else 0) { database.clearDateDownloadByIds(listOf(songId)) }

    @Test
    fun `the mark leaves when every folder was read and the file is not there`() {
        chosenFolderHas("Another Song.m4a")

        audit()

        assertMarkRemoved(true)
    }

    @Test
    fun `the mark stays when the chosen folder does not answer`() {
        every { resolver.query(chosenFolder, any(), any(), any(), any()) } returns null

        audit()

        assertMarkRemoved(false)
    }

    @Test
    fun `the mark stays when reading the chosen folder fails`() {
        every { resolver.query(chosenFolder, any(), any(), any(), any()) } throws SecurityException("Permission Denial")

        audit()

        assertMarkRemoved(false)
    }

    @Test
    fun `an M4A in the chosen folder keeps the mark`() {
        chosenFolderHas("Song.m4a")

        audit()

        assertMarkRemoved(false)
    }

    @Test
    fun `the file registered by the download keeps the mark under another title`() {
        registeredFile("content://media/external/audio/media/7")
        mediaStoreHas(7L)

        audit()

        assertMarkRemoved(false)
    }

    @Test
    fun `a registered file that was deleted does not keep the mark`() {
        registeredFile("content://media/external/audio/media/7")
        every { volumes.all } returns mapOf("external_primary" to "7")

        audit()

        assertMarkRemoved(true)
    }
}
