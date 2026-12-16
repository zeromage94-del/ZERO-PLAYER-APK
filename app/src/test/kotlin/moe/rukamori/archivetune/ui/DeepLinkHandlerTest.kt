package moe.rukamori.archivetune.ui

import androidx.media3.common.MediaItem
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.deeplink.ResolveAlbumBrowseIdUseCase
import moe.rukamori.archivetune.deeplink.ResolveQueueMediaItemUseCase
import moe.rukamori.archivetune.deeplink.ResolveWatchPlaylistEndpointUseCase
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.models.ParsedIntentAction
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.ui.state.PlayerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeepLinkHandlerTest {
    @Test
    fun `YouTubeVideo waits for PlayerConnection on cold start before calling playQueue`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val connectionFlow = MutableStateFlow<PlayerConnection?>(null)
        val connection = mockk<PlayerConnection>(relaxed = true)
        val mediaItem = mockk<MediaItem>(relaxed = true)
        val events = mutableListOf<PlayerEvent>()
        val resolveVideo = mockk<ResolveQueueMediaItemUseCase>()
        coEvery { resolveVideo("dQw4w9WgXcQ", null) } returns Result.success(mediaItem)

        val handler = DeepLinkHandler(
            coroutineScope = this,
            playerConnectionProvider = { connectionFlow.value },
            requestSheetCollapse = {},
            sendEvent = { events += it },
            resolveAlbumBrowseIdUseCase = null,
            resolveQueueMediaItemUseCase = resolveVideo,
            resolveWatchPlaylistEndpointUseCase = null,
            connectionFlow = connectionFlow,
            connectionTimeoutMs = 5_000L,
            mainDispatcher = dispatcher,
        )

        handler.handleDeepLinkAction(ParsedIntentAction.YouTubeVideo("dQw4w9WgXcQ", null))
        launch {
            delay(800L)
            connectionFlow.value = connection
        }

        advanceUntilIdle()

        verify(exactly = 1) { connection.playQueue(any()) }
        assertTrue(events.isEmpty())
    }

    @Test
    fun `YouTubeWatchPlaylist waits for PlayerConnection on cold start and plays queue`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val connectionFlow = MutableStateFlow<PlayerConnection?>(null)
        val connection = mockk<PlayerConnection>(relaxed = true)
        val endpoint = mockk<WatchEndpoint>(relaxed = true)
        val resolveWatch = mockk<ResolveWatchPlaylistEndpointUseCase>()
        coEvery { resolveWatch("PL123", false) } returns Result.success(endpoint)

        val handler = DeepLinkHandler(
            coroutineScope = this,
            playerConnectionProvider = { connectionFlow.value },
            requestSheetCollapse = {},
            sendEvent = {},
            resolveAlbumBrowseIdUseCase = null,
            resolveQueueMediaItemUseCase = null,
            resolveWatchPlaylistEndpointUseCase = resolveWatch,
            connectionFlow = connectionFlow,
            connectionTimeoutMs = 5_000L,
            mainDispatcher = dispatcher,
        )

        handler.handleDeepLinkAction(ParsedIntentAction.YouTubeWatchPlaylist("PL123", shuffle = false))
        launch {
            delay(500L)
            connectionFlow.value = connection
        }

        advanceUntilIdle()

        verify(exactly = 1) { connection.playQueue(any()) }
    }

    @Test
    fun `YouTubeVideo emits error toast when PlayerConnection times out`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val connectionFlow = MutableStateFlow<PlayerConnection?>(null)
        val mediaItem = mockk<MediaItem>(relaxed = true)
        val events = mutableListOf<PlayerEvent>()
        val resolveVideo = mockk<ResolveQueueMediaItemUseCase>()
        coEvery { resolveVideo("vid1", null) } returns Result.success(mediaItem)

        val handler = DeepLinkHandler(
            coroutineScope = this,
            playerConnectionProvider = { null },
            requestSheetCollapse = {},
            sendEvent = { events += it },
            resolveAlbumBrowseIdUseCase = null,
            resolveQueueMediaItemUseCase = resolveVideo,
            resolveWatchPlaylistEndpointUseCase = null,
            connectionFlow = connectionFlow,
            connectionTimeoutMs = 1_000L,
            mainDispatcher = dispatcher,
        )

        handler.handleDeepLinkAction(ParsedIntentAction.YouTubeVideo("vid1", null))
        advanceTimeBy(1_500L)
        advanceUntilIdle()

        assertEquals(listOf(PlayerEvent.ShowToast(R.string.error_unknown)), events)
    }

    @Test
    fun `OLAK5uy_ playlist falls back to online_playlist when browseId is null or fails`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val events = mutableListOf<PlayerEvent>()
        val resolveAlbum = mockk<ResolveAlbumBrowseIdUseCase>()
        coEvery { resolveAlbum("OLAK5uy_nullCase") } returns Result.success(null)
        coEvery { resolveAlbum("OLAK5uy_errCase") } returns Result.failure<String?>(RuntimeException("network down"))

        val handler = DeepLinkHandler(
            coroutineScope = this,
            playerConnectionProvider = { null },
            requestSheetCollapse = {},
            sendEvent = { events += it },
            resolveAlbumBrowseIdUseCase = resolveAlbum,
            resolveQueueMediaItemUseCase = null,
            resolveWatchPlaylistEndpointUseCase = null,
            connectionFlow = null,
            mainDispatcher = dispatcher,
        )

        handler.handleDeepLinkAction(ParsedIntentAction.YouTubePlaylist("OLAK5uy_nullCase"))
        handler.handleDeepLinkAction(ParsedIntentAction.YouTubePlaylist("OLAK5uy_errCase"))
        advanceUntilIdle()

        assertTrue(PlayerEvent.Navigate("online_playlist/OLAK5uy_nullCase") in events)
        assertTrue(PlayerEvent.Navigate("online_playlist/OLAK5uy_errCase") in events)
        assertTrue(PlayerEvent.ShowToast(R.string.page_not_found_on_youtube) in events)
    }

    @Test
    fun `onFailure emits user feedback toast on video and watch playlist errors`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val events = mutableListOf<PlayerEvent>()
        val resolveVideo = mockk<ResolveQueueMediaItemUseCase>()
        coEvery { resolveVideo("badVid", null) } returns Result.failure<MediaItem>(IllegalArgumentException("404"))
        val resolveWatch = mockk<ResolveWatchPlaylistEndpointUseCase>()
        coEvery { resolveWatch("badPl", true) } returns Result.failure<WatchEndpoint?>(IllegalStateException("404"))

        val handler = DeepLinkHandler(
            coroutineScope = this,
            playerConnectionProvider = { null },
            requestSheetCollapse = {},
            sendEvent = { events += it },
            resolveAlbumBrowseIdUseCase = null,
            resolveQueueMediaItemUseCase = resolveVideo,
            resolveWatchPlaylistEndpointUseCase = resolveWatch,
            connectionFlow = null,
            mainDispatcher = dispatcher,
        )

        handler.handleDeepLinkAction(ParsedIntentAction.YouTubeVideo("badVid", null))
        handler.handleDeepLinkAction(ParsedIntentAction.YouTubeWatchPlaylist("badPl", shuffle = true))
        advanceUntilIdle()

        assertEquals(
            listOf(
                PlayerEvent.ShowToast(R.string.page_not_found_on_youtube),
                PlayerEvent.ShowToast(R.string.page_not_found_on_youtube),
            ),
            events,
        )
    }
}
