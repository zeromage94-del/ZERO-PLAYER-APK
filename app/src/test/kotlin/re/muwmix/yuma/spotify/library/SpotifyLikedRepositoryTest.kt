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
import re.muwmix.yuma.spotify.models.SpotifySavedTrack
import re.muwmix.yuma.spotify.models.SpotifyTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SpotifyLikedRepositoryTest {
    private val session = mockk<SpotifySessionRepository>(relaxed = true)
    private val repository = SpotifyLikedRepository(session, mockk(relaxed = true))

    @Before
    fun setUp() {
        coEvery { session.spotifyCallWithTokenRetry<Any>(any()) } coAnswers { firstArg<suspend () -> Any>().invoke() }
        mockkObject(Spotify)
    }

    @After
    fun tearDown() = unmockkAll()

    /** Serves [total] liked tracks; the [unreadable] ones count in their page but bring no track. */
    private fun serveLikes(
        total: Int,
        unreadable: Set<Int> = emptySet(),
        local: Set<Int> = emptySet(),
    ) {
        coEvery { Spotify.likedSongs(any(), any()) } coAnswers {
            val limit = firstArg<Int>()
            val offset = secondArg<Int>()
            val page = (offset until minOf(total, offset + limit)).toList()
            val items =
                page.filterNot { it in unreadable }.map { index ->
                    SpotifySavedTrack(track = SpotifyTrack(id = "t$index", isLocal = index in local))
                }
            Result.success(SpotifyPaging(items = items, total = total, offset = offset, rawItemCount = page.size))
        }
    }

    @Test
    fun anUnreadableTrackDoesNotEndTheListEarly() =
        runBlocking {
            serveLikes(total = 60, unreadable = setOf(5))

            repository.refreshLikedSongs()

            assertEquals((0 until 60).filterNot { it == 5 }.map { "t$it" }, repository.likedSongs.value.map { it.id })
        }

    @Test
    fun aPageOfUnreadableTracksIsNotTheEndOfTheList() =
        runBlocking {
            serveLikes(total = 120, unreadable = (50 until 100).toSet())

            repository.refreshLikedSongs()

            assertEquals(((0 until 50) + (100 until 120)).map { "t$it" }, repository.likedSongs.value.map { it.id })
        }

    @Test
    fun aPageCountsTheTracksItLeavesOut() =
        runBlocking {
            serveLikes(total = 10, unreadable = setOf(1), local = setOf(2, 3))

            val page = repository.likedSongsPage(limit = 50, offset = 0)

            assertEquals(7, page.items.size)
            assertEquals(10, page.rawItemCount)
        }
}
