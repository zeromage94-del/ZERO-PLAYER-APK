package moe.rukamori.archivetune.ui.screens.search

import com.google.common.collect.ImmutableList
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import moe.rukamori.archivetune.innertube.models.BrowseEndpoint
import moe.rukamori.archivetune.innertube.pages.MoodAndGenres
import moe.rukamori.archivetune.network.NetworkMonitor
import moe.rukamori.archivetune.search.LoadSearchDiscoveryUseCase
import moe.rukamori.archivetune.search.SearchDiscoveryUiModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SearchDiscoveryViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var loadUseCase: LoadSearchDiscoveryUseCase
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var onlineFlow: MutableStateFlow<Boolean>

    private val cachedModel = SearchDiscoveryUiModel(
        moodAndGenres = ImmutableList.of(
            MoodAndGenres.Item("Chill", 0xFF123456, BrowseEndpoint("FEmusic_moods_and_genres_category")),
        ),
        suggestedSongs = ImmutableList.of(),
        trendingAlbums = ImmutableList.of(),
        suggestedArtists = ImmutableList.of(),
    )

    private val freshModel = SearchDiscoveryUiModel(
        moodAndGenres = ImmutableList.of(
            MoodAndGenres.Item("Workout", 0xFF654321, BrowseEndpoint("FEmusic_moods_and_genres_category")),
        ),
        suggestedSongs = ImmutableList.of(),
        trendingAlbums = ImmutableList.of(),
        suggestedArtists = ImmutableList.of(),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        loadUseCase = mockk()
        onlineFlow = MutableStateFlow(false)
        networkMonitor = mockk {
            every { isOnline } returns onlineFlow
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `offline with cache keeps cached discovery visible and reloads automatically on reconnect`() = runTest(testDispatcher) {
        coEvery { loadUseCase.loadCached() } returns cachedModel
        coEvery { loadUseCase.invoke() } returnsMany listOf(
            Result.failure(IOException("offline")),
            Result.success(freshModel),
        )

        val viewModel = SearchDiscoveryViewModel(loadUseCase, networkMonitor)
        advanceUntilIdle()

        val offlineState = viewModel.state.value
        assertTrue("Expected cached Success state when offline, got $offlineState", offlineState is SearchDiscoveryScreenState.Success)
        offlineState as SearchDiscoveryScreenState.Success
        assertTrue(offlineState.isCached)
        assertEquals("Chill", offlineState.data.moodAndGenres.first().title)

        // Connectivity returns: false -> true must trigger automatic reload without manual retry.
        onlineFlow.value = true
        advanceUntilIdle()

        val reconnectedState = viewModel.state.value
        assertTrue(reconnectedState is SearchDiscoveryScreenState.Success)
        reconnectedState as SearchDiscoveryScreenState.Success
        assertFalse(reconnectedState.isCached)
        assertEquals("Workout", reconnectedState.data.moodAndGenres.first().title)
        coVerify(exactly = 2) { loadUseCase.invoke() }
    }

    @Test
    fun `offline without cache shows Error and auto-reloads when connectivity returns`() = runTest(testDispatcher) {
        coEvery { loadUseCase.loadCached() } returns null
        coEvery { loadUseCase.invoke() } returnsMany listOf(
            Result.failure(IOException("offline")),
            Result.success(freshModel),
        )

        val viewModel = SearchDiscoveryViewModel(loadUseCase, networkMonitor)
        advanceUntilIdle()

        assertTrue(viewModel.state.value is SearchDiscoveryScreenState.Error)

        onlineFlow.value = true
        advanceUntilIdle()

        val recoveredState = viewModel.state.value
        assertTrue(recoveredState is SearchDiscoveryScreenState.Success)
        recoveredState as SearchDiscoveryScreenState.Success
        assertEquals("Workout", recoveredState.data.moodAndGenres.first().title)
    }
}
