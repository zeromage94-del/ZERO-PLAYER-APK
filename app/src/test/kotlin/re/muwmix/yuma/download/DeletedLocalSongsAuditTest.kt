package re.muwmix.yuma.download

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.localmedia.FileState
import re.muwmix.yuma.localmedia.LocalFileEvidence

/** With proof that the file was deleted, the audit still removes its song and its index entry. */
class DeletedLocalSongsAuditTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val present = "content://media/external/audio/media/1"
    private val gone = "content://media/external/audio/media/2"
    private val onMissingCard = "content://media/external/audio/media/3"

    private val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    private val index =
        mockk<SharedPreferences>(relaxed = true) {
            every { all } returns
                mapOf("present" to "mp3|||9000000|$present", "gone" to "mp3|||9000000|$gone", "card" to "mp3|||9000000|$onMissingCard")
            every { edit() } returns editor
        }
    private val context =
        mockk<Context>(relaxed = true) {
            every { applicationContext } returns this@mockk
            every { cacheDir } answers { temp.root }
            every { externalCacheDir } returns null
            every { getSharedPreferences(any(), any()) } returns index
        }
    private val database = mockk<MusicDatabase>(relaxed = true)
    private val evidence =
        mockk<LocalFileEvidence> {
            every { reading } returns null
            every { rememberVolumes(any()) } just Runs
            every { stateOf(any()) } answers {
                when (firstArg<String>()) {
                    present -> FileState.PRESENT
                    gone -> FileState.GONE
                    else -> FileState.UNKNOWN
                }
            }
        }

    @Before
    fun setUp() {
        mockkStatic(Environment::class, Uri::class)
        mockkObject(LocalFileEvidence.Companion)
        every { Environment.getExternalStoragePublicDirectory(any()) } answers { temp.root }
        every { Uri.parse(any()) } answers {
            val value = firstArg<String>()
            mockk(relaxed = true) { every { this@mockk.toString() } returns value }
        }
        every { LocalFileEvidence.collect(any(), any()) } returns evidence
        every { database.allSongs() } returns
            flowOf(
                listOf(present, gone, onMissingCard).map { id ->
                    Song(song = SongEntity(id = id, title = id, isLocal = true), artists = emptyList())
                },
            )
        coEvery { database.withTransaction<Unit>(any()) } coAnswers {
            val block = firstArg<suspend MusicDatabase.() -> Unit>()
            database.block()
        }
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun `only the song whose file was deleted leaves the library and the index`() {
        val report = runBlocking { OfflineConsistencyAuditor.auditAndRepair(context, database, emptySet()) }

        assertEquals(1, report.repaired)
        verify(exactly = 1) { database.deleteSongsByIds(any()) }
        verify(exactly = 1) { editor.remove(any()) }
        verify { editor.remove("gone") }
        // O volume do arquivo só pode ser esquecido depois que a linha saiu do banco.
        verifyOrder {
            database.deleteSongsByIds(listOf(gone))
            evidence.rememberVolumes(dropMissing = true)
        }
    }
}
