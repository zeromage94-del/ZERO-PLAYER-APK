/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.spotify.sync

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.spotify.Spotify
import moe.rukamori.archivetune.spotify.SpotifyAccountSession
import moe.rukamori.archivetune.spotify.SpotifyLibraryRepository
import moe.rukamori.archivetune.spotify.models.SpotifyPaging
import moe.rukamori.archivetune.utils.SyncState
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/** A manual sync removes what is gone from Spotify, but not when Spotify did not answer. */
class SpotifySyncFailureTest {
    private val database = mockk<MusicDatabase>(relaxed = true)
    private val repository = mockk<SpotifyLibraryRepository>(relaxed = true)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val state = mockk<SyncState>(relaxed = true)

    @Before
    fun setUp() {
        mockkObject(Spotify)
        every { state.database } returns database
        every { state.spotifyRepository } returns repository
        every { state.spotifyPlaylistSyncMutex } returns Mutex()
        every { state.syncGeneration } returns AtomicLong(0L)
        every { state.isSyncStillEnabled(any()) } returns true
        every { repository.errorMessage } returns errorMessage
        coEvery { repository.restoreSession() } returns SpotifyAccountSession(isAuthenticated = true)
        coEvery { repository.refreshPlaylists() } returns emptyList()
        every { database.playlistsByNameAsc() } returns flowOf(emptyList())
        every { database.likedSongsByNameAsc(any()) } returns flowOf(emptyList())
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun failedPlaylistListRemovesNothing() =
        runBlocking {
            errorMessage.value = "Rate limited"

            SpotifyPlaylistSync(state).syncSpotifyPlaylists(authoritative = true)

            verify(exactly = 0) { database.playlistsByNameAsc() }
        }

    @Test
    fun loadedPlaylistListIsComparedWithTheLocalOnes() =
        runBlocking {
            SpotifyPlaylistSync(state).syncSpotifyPlaylists(authoritative = true)

            verify(exactly = 1) { database.playlistsByNameAsc() }
        }

    @Test
    fun failedLikedListRemovesNothing() =
        runBlocking {
            coEvery { Spotify.likedSongs(any(), any()) } returns Result.failure(Spotify.SpotifyException(429, "Rate limited"))

            SpotifyLikedSync(state).syncSpotifyLikedSongs(authoritative = true)

            coVerifyMatches(0)
        }

    @Test
    fun completeLikedListIsComparedWithTheLocalOnes() =
        runBlocking {
            coEvery { Spotify.likedSongs(any(), any()) } returns Result.success(SpotifyPaging(items = emptyList(), total = 0))

            SpotifyLikedSync(state).syncSpotifyLikedSongs(authoritative = true)

            coVerifyMatches(1)
        }

    private fun coVerifyMatches(times: Int) = io.mockk.coVerify(exactly = times) { database.getSpotifyMatchesByYouTubeIds(any()) }
}
