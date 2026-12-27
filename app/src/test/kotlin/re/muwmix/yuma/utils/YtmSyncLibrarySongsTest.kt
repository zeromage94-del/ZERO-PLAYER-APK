/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.LibraryPage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicLong

/** Syncing the YouTube Music library adds songs to the app library and never takes one out of it. */
class YtmSyncLibrarySongsTest {
    private val database = mockk<MusicDatabase>(relaxed = true)
    private val state = mockk<SyncState>(relaxed = true)
    private val updated = mutableListOf<SongEntity>()
    private val savedAt = LocalDateTime.of(2026, 1, 1, 12, 0)

    @Before
    fun setUp() {
        mockkObject(YouTube)
        every { state.database } returns database
        every { state.dbWriteSemaphore } returns Semaphore(2)
        every { state.syncGeneration } returns AtomicLong(0L)
        every { state.isSyncStillEnabled(any()) } returns true
        coEvery { state.isLoggedIn() } returns true
        coEvery { state.isYtmSyncEnabled() } returns true
        coEvery { database.withTransaction<Unit>(any()) } coAnswers {
            firstArg<suspend MusicDatabase.() -> Unit>().invoke(database)
        }
        every { database.update(any<SongEntity>()) } answers { updated += firstArg<SongEntity>() }
    }

    @After
    fun tearDown() = unmockkAll()

    private fun remoteLibrary(vararg ids: String) {
        coEvery { YouTube.library(any(), any()) } returns
            Result.success(
                LibraryPage(
                    items = ids.map { SongItem(id = it, title = it, artists = emptyList(), thumbnail = "") },
                    continuation = null,
                ),
            )
    }

    private fun localSongs(vararg songs: SongEntity) {
        val stored = songs.map { Song(it, artists = emptyList()) }
        every { database.songsByNameAsc() } returns flowOf(stored.filter { it.song.inLibrary != null })
        coEvery { database.getSongsByIds(any()) } answers {
            val ids = firstArg<List<String>>()
            stored.filter { it.id in ids }
        }
    }

    private fun inLibrary(id: String) = SongEntity(id = id, title = id, inLibrary = savedAt)

    @Test
    fun songsAddedInTheAppStayInTheLibrary() =
        runBlocking {
            remoteLibrary("A")
            localSongs(inLibrary("A"), inLibrary("B"), inLibrary("spotify:X"))

            YtmSync(state).syncLibrarySongs()

            assertEquals(emptyList<SongEntity>(), updated)
        }

    @Test
    fun anAuthoritativeSyncKeepsThemToo() =
        runBlocking {
            remoteLibrary("A")
            localSongs(inLibrary("A"), inLibrary("B"), inLibrary("spotify:X"))

            YtmSync(state).syncLibrarySongs(authoritative = true)

            assertEquals(emptyList<SongEntity>(), updated)
        }

    /** What already worked and has to keep working. */
    @Test
    fun aSongSavedOnYoutubeMusicEntersTheLibrary() =
        runBlocking {
            remoteLibrary("A", "C")
            localSongs(inLibrary("A"), SongEntity(id = "C", title = "C"))

            YtmSync(state).syncLibrarySongs()

            assertEquals(listOf("C"), updated.map { it.id })
            assertNotNull(updated.single().inLibrary)
        }
}
