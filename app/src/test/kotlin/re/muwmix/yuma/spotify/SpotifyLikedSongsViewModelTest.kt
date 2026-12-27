/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import androidx.lifecycle.ViewModelStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifyTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyLikedSongsViewModelTest {
    private val repository = mockk<SpotifyLibraryRepository>(relaxed = true)
    private val likedSongs = MutableStateFlow<List<SpotifyTrack>>(emptyList())
    private val likedSongsTotal = MutableStateFlow(0)
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { repository.likedSongs } returns likedSongs
        every { repository.likedSongsTotal } returns likedSongsTotal
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel() =
        SpotifyLikedSongsViewModel(mockk(relaxed = true), repository).also { viewModelStore.put("spotify-liked", it) }

    private fun tracks(indices: Iterable<Int>) = indices.map { SpotifyTrack(id = "t$it") }

    private fun serveLikes(
        total: Int,
        unreadable: Set<Int>,
    ) {
        coEvery { repository.likedSongsPage(any(), any()) } coAnswers {
            val limit = firstArg<Int>()
            val offset = secondArg<Int>()
            val page = (offset until minOf(total, offset + limit)).toList()
            SpotifyPaging(
                items = tracks(page.filterNot { it in unreadable }),
                total = total,
                offset = offset,
                rawItemCount = page.size,
            )
        }
    }

    @Test
    fun loadingEverythingPassesAnUnreadableTrackWithoutRepeatingOthers() =
        runBlocking {
            serveLikes(total = 60, unreadable = setOf(5))

            assertEquals(tracks((0 until 60).filterNot { it == 5 }), createViewModel().loadAllTracks())
        }

    @Test
    fun loadingEverythingPassesAPageOfUnreadableTracks() =
        runBlocking {
            serveLikes(total = 120, unreadable = (50 until 100).toSet())

            assertEquals(tracks((0 until 50) + (100 until 120)), createViewModel().loadAllTracks())
        }

    /** The list the repository read is one short of the total because of the unreadable track. */
    @Test
    fun aListAlreadyReadIsNotRepeated() =
        runBlocking {
            val readable = tracks((0 until 60).filterNot { it == 5 })
            likedSongs.value = readable
            likedSongsTotal.value = 60
            serveLikes(total = 60, unreadable = setOf(5))

            assertEquals(readable, createViewModel().loadAllTracks())
        }

    /** The screen asks for more only when the list changes, so one request must reach the next readable track. */
    @Test
    fun scrollingPassesAPageOfUnreadableTracks() =
        runBlocking {
            likedSongs.value = tracks(0 until 50)
            likedSongsTotal.value = 120
            serveLikes(total = 120, unreadable = (50 until 100).toSet())
            val viewModel = createViewModel()

            viewModel.loadMoreSongs()

            val shown = withTimeout(5_000) { viewModel.tracks.first { it.size > 50 } }
            assertEquals(tracks((0 until 50) + (100 until 120)), shown)
        }
}
