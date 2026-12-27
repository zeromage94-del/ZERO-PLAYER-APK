/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.transfer

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import re.muwmix.yuma.spotify.SpotifyLibraryRepository
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyTrack
import org.junit.Assert.assertEquals
import org.junit.Test

/** A copy of the liked songs must bring all of them, even past tracks Spotify can no longer show. */
class SpotifyTransferEngineLikedSongsTest {
    private val repository = mockk<SpotifyLibraryRepository>()
    private val engine = SpotifyTransferEngine(repository, mockk())

    private fun serveLikes(
        total: Int,
        unreadable: Set<Int>,
    ) {
        coEvery { repository.likedSongsPage(any(), any()) } coAnswers {
            val limit = firstArg<Int>()
            val offset = secondArg<Int>()
            val page = (offset until minOf(total, offset + limit)).toList()
            SpotifyPaging(
                items = page.filterNot { it in unreadable }.map { SpotifyTrack(id = "t$it") },
                total = total,
                offset = offset,
                rawItemCount = page.size,
            )
        }
    }

    @Test
    fun anUnreadableTrackDoesNotCutTheCopyShort() =
        runBlocking {
            serveLikes(total = 60, unreadable = setOf(5))

            val source = engine.loadSourceFromLikedSongs("Liked")

            assertEquals((0 until 60).filterNot { it == 5 }.map { "t$it" }, source.tracks.map { it.id })
        }

    @Test
    fun aPageOfUnreadableTracksDoesNotCutTheCopyShort() =
        runBlocking {
            serveLikes(total = 120, unreadable = (50 until 100).toSet())

            val source = engine.loadSourceFromLikedSongs("Liked")

            assertEquals(((0 until 50) + (100 until 120)).map { "t$it" }, source.tracks.map { it.id })
        }
}
