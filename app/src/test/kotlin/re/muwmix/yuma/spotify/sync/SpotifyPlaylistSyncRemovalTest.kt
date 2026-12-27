/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.constants.SpotifyAccessTokenExpiresAtKey
import re.muwmix.yuma.constants.SpotifyAccessTokenKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyLibraryRepository
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyPlaylistTracksRef
import re.muwmix.yuma.utils.SyncState
import re.muwmix.yuma.utils.dataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/** Runs the sync with the real Spotify repository, from the pages Spotify sends to what leaves the database. */
class SpotifyPlaylistSyncRemovalTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = mockk<Context>(relaxed = true)
    private val store = InMemoryPreferences()
    private val database = mockk<MusicDatabase>(relaxed = true)
    private val state = mockk<SyncState>(relaxed = true)
    private val deleted = mutableListOf<String?>()

    @Before
    fun setUp() {
        mockkStatic("re.muwmix.yuma.utils.DataStoreKt")
        mockkObject(Spotify)
        every { context.dataStore } returns store
        every { context.cacheDir } returns folder.root
        runBlocking {
            store.edit {
                it[SpotifyAccessTokenKey] = "test"
                it[SpotifyAccessTokenExpiresAtKey] = Long.MAX_VALUE
            }
        }
        coEvery { Spotify.me() } returns Result.failure(IOException("not needed"))
        coEvery { Spotify.playlistTracks(any(), any(), any()) } returns Result.success(SpotifyPaging(items = emptyList(), total = 0))
        every { state.database } returns database
        every { state.spotifyRepository } returns SpotifyLibraryRepository(context, mockk(relaxed = true))
        every { state.spotifyPlaylistSyncMutex } returns Mutex()
        every { state.syncGeneration } returns AtomicLong(0L)
        every { state.isSyncStillEnabled(any()) } returns true
        coEvery { database.withTransaction<Unit>(any()) } coAnswers {
            firstArg<suspend MusicDatabase.() -> Unit>().invoke(database)
        }
        every { database.playlistBySpotifyId(any()) } returns flowOf(null)
        every { database.delete(any<PlaylistEntity>()) } answers { deleted += firstArg<PlaylistEntity>().spotifyId }
    }

    @After
    fun tearDown() {
        Spotify.accessToken = null
        unmockkAll()
    }

    /** Announces [total] playlists and delivers the first [served]; the [unreadable] ones bring no playlist. */
    private fun serveLibrary(
        total: Int,
        served: Int = total,
        unreadable: Set<Int> = emptySet(),
    ) {
        coEvery { Spotify.myPlaylists(any(), any()) } coAnswers {
            val limit = firstArg<Int>()
            val offset = secondArg<Int>()
            val page = (offset until minOf(served, offset + limit)).toList()
            val items =
                page.filterNot { it in unreadable }.map { index ->
                    SpotifyPlaylist(id = "p$index", name = "p$index", tracks = SpotifyPlaylistTracksRef(total = 0))
                }
            Result.success(SpotifyPaging(items = items, total = total, offset = offset, rawItemCount = page.size))
        }
    }

    /** The playlists in the app: one made here, which is not from Spotify, and the ones in [spotifyIds]. */
    private fun savedLocally(spotifyIds: List<String>) {
        every { database.playlistsByNameAsc() } returns
            flowOf(
                (listOf<String?>(null) + spotifyIds).map { id ->
                    Playlist(
                        playlist = PlaylistEntity(id = "local-$id", name = "$id", spotifyId = id),
                        songCount = 0,
                        songThumbnails = emptyList(),
                    )
                },
            )
    }

    private suspend fun sync() = SpotifyPlaylistSync(state).syncSpotifyPlaylists(authoritative = true)

    @Test
    fun onlyThePlaylistRemovedOnSpotifyLeavesTheAppWhenOneIsUnreadable() =
        runBlocking {
            serveLibrary(total = 60, unreadable = setOf(5))
            savedLocally((0 until 60).filterNot { it == 5 }.map { "p$it" } + "gone")

            sync()

            assertEquals(listOf("gone"), deleted)
        }

    @Test
    fun aPageOfUnreadablePlaylistsRemovesNothing() =
        runBlocking {
            serveLibrary(total = 120, unreadable = (50 until 100).toSet())
            savedLocally(((0 until 50) + (100 until 120)).map { "p$it" })

            sync()

            assertEquals(emptyList<String?>(), deleted)
        }

    @Test
    fun aListThatStopsBeforeTheTotalRemovesNothing() =
        runBlocking {
            serveLibrary(total = 60, served = 30)
            savedLocally((0 until 60).map { "p$it" })

            sync()

            assertEquals(emptyList<String?>(), deleted)
        }

    /** What already worked and has to keep working. */
    @Test
    fun aPlaylistRemovedOnSpotifyLeavesTheApp() =
        runBlocking {
            serveLibrary(total = 2)
            savedLocally(listOf("p0", "p1", "gone"))

            sync()

            assertEquals(listOf("gone"), deleted)
        }

    private class InMemoryPreferences : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
