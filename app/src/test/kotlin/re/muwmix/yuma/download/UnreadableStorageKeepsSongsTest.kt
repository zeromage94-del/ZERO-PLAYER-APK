package re.muwmix.yuma.download

import android.content.ContentResolver
import android.content.ContentUris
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
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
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
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.localmedia.LocalSongScanSummary
import re.muwmix.yuma.localmedia.LocalSongScanner
import java.io.FileNotFoundException

/** Files the app cannot see are not files that were deleted: their songs stay in the library and in the playlists. */
class UnreadableStorageKeepsSongsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val songId = "content://media/external/audio/media/7"
    private val resolver = mockk<ContentResolver>(relaxed = true)
    private val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    private val index =
        mockk<SharedPreferences>(relaxed = true) {
            every { all } returns mapOf("track" to "flac|24|96000|50000000|$songId")
            every { edit() } returns editor
        }
    private val context =
        mockk<Context>(relaxed = true) {
            every { applicationContext } returns this@mockk
            every { contentResolver } returns resolver
            every { cacheDir } answers { temp.root }
            every { filesDir } answers { temp.root }
            every { externalCacheDir } returns null
            every { getSharedPreferences(any(), any()) } returns index
        }
    private val database = mockk<MusicDatabase>(relaxed = true)

    @Before
    fun setUp() {
        mockkStatic(Environment::class, Uri::class, ContentUris::class, ContextCompat::class, DocumentsContract::class)
        // O índice é um só para todos os testes: outro teste pode ter deixado nele um arquivo que não é do MediaStore.
        every { DocumentsContract.isTreeUri(any()) } returns false
        every { Environment.getExternalStorageState(any()) } returns Environment.MEDIA_UNMOUNTED
        every { Environment.getExternalStoragePublicDirectory(any()) } answers { temp.root }
        every { Environment.getExternalStorageDirectory() } answers { temp.root }
        every { Uri.parse(any()) } answers { uri(firstArg()) }
        every { ContentUris.parseId(any()) } answers { firstArg<Uri>().toString().substringAfterLast('/').toLong() }
        every { resolver.openFileDescriptor(any(), any()) } throws FileNotFoundException("no such file")
        val phone =
            mockk<StorageVolume> {
                every { isPrimary } returns true
                every { state } returns Environment.MEDIA_MOUNTED
            }
        val storage = mockk<StorageManager> { every { storageVolumes } returns listOf(phone) }
        every { context.getSystemService(StorageManager::class.java) } returns storage

        every { database.allSongs() } returns
            flowOf(listOf(Song(song = SongEntity(id = songId, title = "Song", isLocal = true), artists = emptyList())))
        coEvery { database.localSongIds() } returns listOf(songId)
        coEvery { database.getSongsByIds(any()) } returns emptyList()
        every { database.transaction(any()) } answers { firstArg<MusicDatabase.() -> Unit>().invoke(database) }
        coEvery { database.withTransaction<LocalSongScanSummary>(any()) } coAnswers {
            val block = firstArg<suspend MusicDatabase.() -> LocalSongScanSummary>()
            database.block()
        }
    }

    @After
    fun tearDown() = unmockkAll()

    private fun uri(value: String): Uri =
        mockk(relaxed = true) {
            every { this@mockk.toString() } returns value
            every { scheme } returns value.substringBefore("://")
            every { authority } returns value.substringAfter("://").substringBefore('/')
        }

    private fun audioPermission(granted: Boolean) {
        every { ContextCompat.checkSelfPermission(any(), any()) } returns
            if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
    }

    private fun assertNothingWasRemoved() {
        verify(exactly = 0) { database.deleteSongsByIds(any()) }
        verify(exactly = 0) { database.clearLocalSongs() }
        verify(exactly = 0) { editor.remove(any()) }
    }

    /** Without the permission the MediaStore answers normally, with only the files the app itself created. */
    @Test
    fun `the audit keeps songs when the audio permission was revoked`() {
        audioPermission(granted = false)
        every { resolver.query(any(), any(), any(), any(), any()) } answers {
            mockk<Cursor>(relaxed = true) {
                every { moveToNext() } returnsMany listOf(true, false)
                every { getLong(0) } returns 99L
            }
        }

        runBlocking { OfflineConsistencyAuditor.auditAndRepair(context, database, emptySet()) }

        assertNothingWasRemoved()
    }

    @Test
    fun `the audit keeps songs when the MediaStore does not answer`() {
        audioPermission(granted = true)
        every { resolver.query(any(), any(), any(), any(), any()) } returns null

        runBlocking { OfflineConsistencyAuditor.auditAndRepair(context, database, emptySet()) }

        assertNothingWasRemoved()
    }

    @Test
    fun `the audit keeps songs when the MediaStore query fails`() {
        audioPermission(granted = true)
        every { resolver.query(any(), any(), any(), any(), any()) } throws SecurityException("no access")

        runBlocking { OfflineConsistencyAuditor.auditAndRepair(context, database, emptySet()) }

        assertNothingWasRemoved()
    }

    @Test
    fun `the scan keeps songs when the MediaStore does not answer`() {
        audioPermission(granted = true)
        every { resolver.query(any(), any(), any(), any(), any()) } returns null

        runBlocking { LocalSongScanner(context, database).scanDevice() }

        assertNothingWasRemoved()
    }
}
