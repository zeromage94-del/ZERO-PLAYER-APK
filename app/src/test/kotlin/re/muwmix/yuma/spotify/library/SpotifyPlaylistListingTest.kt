/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.library

import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyPlaylistTracksRef
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** Only a list read up to the total Spotify announced can tell which playlists were removed there. */
class SpotifyPlaylistListingTest {
    private val session = mockk<SpotifySessionRepository>(relaxed = true)
    private val repository = SpotifyPlaylistsRepository(session, mockk(relaxed = true))

    @Before
    fun setUp() {
        coEvery { session.spotifyCallWithTokenRetry<Any>(any()) } coAnswers { firstArg<suspend () -> Any>().invoke() }
        mockkObject(Spotify)
    }

    @After
    fun tearDown() = unmockkAll()

    /** Announces [total] playlists and delivers only the first [served] ones. */
    private fun serveLibrary(
        total: Int,
        served: Int = total,
    ) {
        coEvery { Spotify.myPlaylists(any(), any()) } coAnswers {
            val limit = firstArg<Int>()
            val offset = secondArg<Int>()
            val items =
                (offset until minOf(served, offset + limit)).map { index ->
                    SpotifyPlaylist(id = "p$index", tracks = SpotifyPlaylistTracksRef(total = 1))
                }
            Result.success(SpotifyPaging(items = items, total = total, offset = offset, rawItemCount = items.size))
        }
    }

    @Test
    fun aListReadUpToTheTotalIsComplete() =
        runBlocking {
            serveLibrary(total = 60)

            val listing = repository.refreshPlaylistListing()

            assertEquals(60, listing.playlists.size)
            assertTrue(listing.isComplete)
        }

    @Test
    fun aListThatStopsBeforeTheTotalIsShownButNotComplete() =
        runBlocking {
            serveLibrary(total = 60, served = 50)

            val listing = repository.refreshPlaylistListing()

            assertEquals(50, listing.playlists.size)
            assertEquals(50, repository.playlists.value.size)
            assertFalse(listing.isComplete)
        }

    @Test
    fun anEmptyLibraryIsComplete() =
        runBlocking {
            serveLibrary(total = 0)

            assertTrue(repository.refreshPlaylistListing().isComplete)
        }

    @Test
    fun playlistsWithoutAnAnnouncedTotalAreNotComplete() =
        runBlocking {
            serveLibrary(total = 0, served = 10)

            val listing = repository.refreshPlaylistListing()

            assertEquals(10, listing.playlists.size)
            assertFalse(listing.isComplete)
        }

    @Test
    fun aFailedReadingKeepsTheLastListAndIsNotComplete() =
        runBlocking {
            serveLibrary(total = 3)
            repository.refreshPlaylists()
            coEvery { Spotify.myPlaylists(any(), any()) } returns Result.failure(IOException("offline"))

            val listing = repository.refreshPlaylistListing()

            assertEquals(3, listing.playlists.size)
            assertFalse(listing.isComplete)
        }
}
