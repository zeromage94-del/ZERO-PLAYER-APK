package moe.rukamori.archivetune.spotify

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SpotifyMatchEntity
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.Artist
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.pages.SearchResult
import moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

class SpotifyPlaybackResolverTest {
    @Before
    fun setUp() {
        mockkObject(YouTube)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun spotifyTrack(id: String) =
        SpotifyTrack(
            id = id,
            name = "Song $id",
            artists = listOf(SpotifySimpleArtist(name = "Artist")),
            durationMs = 200_000,
        )

    private fun song(
        id: String,
        title: String,
        artist: String,
        durationSec: Int,
    ) = SongItem(
        id = id,
        title = title,
        artists = listOf(Artist(name = artist, id = null)),
        duration = durationSec,
        thumbnail = "",
    )

    private fun failureOfSummary() = Result.failure<moe.rukamori.archivetune.innertube.pages.SearchSummaryPage>(IOException("not used"))

    private fun failSearches() {
        coEvery { YouTube.search(any(), any()) } returns Result.failure(IOException("rate limited"))
        coEvery { YouTube.search(any(), any(), any()) } returns Result.failure(IOException("rate limited"))
        coEvery { YouTube.searchSummary(any()) } returns Result.failure(IOException("rate limited"))
        coEvery { YouTube.searchSummary(any(), any()) } returns Result.failure(IOException("rate limited"))
    }

    @Test
    fun failedSearchesThrowWhenTheCallerWantsToTellThemFromNoMatch() =
        runBlocking {
            failSearches()

            try {
                SpotifyPlaybackResolver.resolveToMetadata(spotifyTrack("failing"), throwOnSearchFailure = true)
                fail("expected an IOException")
            } catch (expected: IOException) {
                // A failed search must not be mistaken for a song that is not on YouTube.
            }
        }

    @Test
    fun failedSearchesAreNoMatchByDefault() =
        runBlocking {
            failSearches()

            assertNull(SpotifyPlaybackResolver.resolveToMetadata(spotifyTrack("failing-default")))
        }

    @Test
    fun emptySearchResultsAreNoMatchEvenWhenTheCallerThrowsOnFailure() =
        runBlocking {
            coEvery { YouTube.search(any(), any()) } returns Result.success(SearchResult(items = emptyList(), continuation = null))
            coEvery { YouTube.search(any(), any(), any()) } returns Result.success(SearchResult(items = emptyList(), continuation = null))
            coEvery { YouTube.searchSummary(any()) } returns
                Result.success(moe.rukamori.archivetune.innertube.pages.SearchSummaryPage(summaries = emptyList()))
            coEvery { YouTube.searchSummary(any(), any()) } returns
                Result.success(moe.rukamori.archivetune.innertube.pages.SearchSummaryPage(summaries = emptyList()))

            assertNull(
                SpotifyPlaybackResolver.resolveToMetadata(spotifyTrack("empty"), throwOnSearchFailure = true),
            )
        }

    @Test
    fun acceptsTheSongThatMatchesArtistTitleAndDuration() =
        runBlocking {
            val match = song("yt1", "Song matching", "Artist", 200)
            coEvery { YouTube.search(any(), any()) } returns Result.success(SearchResult(items = listOf(match), continuation = null))
            coEvery { YouTube.search(any(), any(), any()) } returns Result.success(SearchResult(items = listOf(match), continuation = null))
            coEvery { YouTube.searchSummary(any()) } returns failureOfSummary()
            coEvery { YouTube.searchSummary(any(), any()) } returns failureOfSummary()

            val resolved = SpotifyPlaybackResolver.resolveToMetadata(spotifyTrack("matching"))

            assertEquals("yt1", resolved?.id)
        }

    private fun answer(vararg songs: SongItem) = Result.success(SearchResult(items = songs.toList(), continuation = null))

    @Test
    fun findsTheOriginalThatTheSignedInSearchLeavesOut() =
        runBlocking {
            val cover = song("cover", "Song signedin (Artist)", "Someone Else", 200)
            coEvery { YouTube.search(any(), any(), true) } returns answer(cover)
            coEvery { YouTube.search(any(), any(), false) } returns answer(song("original", "Song signedin", "Artist", 200), cover)
            coEvery { YouTube.searchSummary(any(), any()) } returns failureOfSummary()

            assertEquals("original", SpotifyPlaybackResolver.resolveToMetadata(spotifyTrack("signedin"))?.id)
        }

    @Test
    fun asksTheAccountWhenThePlainSearchFails() =
        runBlocking {
            coEvery { YouTube.search(any(), any(), true) } returns answer(song("account", "Song onlyaccount", "Artist", 200))
            coEvery { YouTube.search(any(), any(), false) } returns Result.failure(IOException("rate limited"))
            coEvery { YouTube.searchSummary(any(), any()) } returns failureOfSummary()

            assertEquals("account", SpotifyPlaybackResolver.resolveToMetadata(spotifyTrack("onlyaccount"))?.id)
        }

    private fun storedSong(artist: String) =
        mockk<Song>(relaxed = true) {
            every { song.title } returns "Song stored (Artist)"
            every { song.duration } returns 200
            every { song.explicit } returns false
            every { artists } returns listOf(mockk(relaxed = true) { every { name } returns artist })
        }

    private fun resolveStored(
        id: String,
        manual: Boolean,
    ) = runBlocking {
        val database = mockk<MusicDatabase>(relaxed = true)
        // The resolver keeps the first database it gets, so other tests must find nothing in it.
        every { database.getSpotifyMatch(any()) } returns null
        every { database.getSpotifyMatch(id) } returns
            SpotifyMatchEntity(id, "cover", "Song stored", "Artist", 1.0, cachedAt = 0, isManualOverride = manual)
        val stored = storedSong("Someone Else")
        every { database.getSongByIdBlocking("cover") } returns stored
        coEvery { YouTube.search(any(), any(), any()) } returns answer(song("original", "Song $id", "Artist", 200))
        coEvery { YouTube.searchSummary(any(), any()) } returns failureOfSummary()
        SpotifyPlaybackResolver.resolveToMetadata(spotifyTrack(id), database)?.id
    }

    @Test
    fun replacesAStoredCoverButNotTheUsersOwnChoice() {
        assertEquals("original", resolveStored("storedcover", manual = false))
        assertNotEquals("original", resolveStored("storedmanual", manual = true))
    }
}
