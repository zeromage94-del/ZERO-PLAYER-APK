package moe.rukamori.archivetune.ui

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.deeplink.ResolveAlbumBrowseIdUseCase
import moe.rukamori.archivetune.deeplink.ResolveQueueMediaItemUseCase
import moe.rukamori.archivetune.deeplink.ResolveWatchPlaylistEndpointUseCase
import moe.rukamori.archivetune.models.ParsedIntentAction
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.playback.queues.YouTubeQueue
import moe.rukamori.archivetune.ui.screens.login.buildLoginRoute
import moe.rukamori.archivetune.ui.state.PlayerEvent
import timber.log.Timber

class DeepLinkHandler(
    private val coroutineScope: CoroutineScope,
    private val playerConnectionProvider: () -> PlayerConnection?,
    private val requestSheetCollapse: () -> Unit,
    private val sendEvent: suspend (PlayerEvent) -> Unit,
    private val resolveAlbumBrowseIdUseCase: ResolveAlbumBrowseIdUseCase?,
    private val resolveQueueMediaItemUseCase: ResolveQueueMediaItemUseCase?,
    private val resolveWatchPlaylistEndpointUseCase: ResolveWatchPlaylistEndpointUseCase?,
    private val connectionFlow: StateFlow<PlayerConnection?>? = null,
    private val connectionTimeoutMs: Long = DEFAULT_CONNECTION_TIMEOUT_MS,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private suspend fun awaitPlayerConnection(): PlayerConnection? =
        playerConnectionProvider()
            ?: connectionFlow?.let { flow ->
                withTimeoutOrNull(connectionTimeoutMs) {
                    flow.filterNotNull().first()
                }
            }

    fun handleDeepLinkAction(action: ParsedIntentAction) {
        when (action) {
            is ParsedIntentAction.Login -> {
                coroutineScope.launch {
                    requestSheetCollapse()
                    sendEvent(PlayerEvent.Navigate(buildLoginRoute(action.loginUrl)))
                }
            }
            is ParsedIntentAction.YouTubePlaylist -> {
                val playlistId = action.playlistId
                if (playlistId.startsWith("OLAK5uy_")) {
                    coroutineScope.launch {
                        val result = resolveAlbumBrowseIdUseCase?.invoke(playlistId)
                        if (result == null) {
                            requestSheetCollapse()
                            sendEvent(PlayerEvent.Navigate("online_playlist/$playlistId"))
                            return@launch
                        }
                        result
                            .onSuccess { browseId ->
                                requestSheetCollapse()
                                if (!browseId.isNullOrBlank()) {
                                    sendEvent(PlayerEvent.Navigate("album/$browseId"))
                                } else {
                                    sendEvent(PlayerEvent.Navigate("online_playlist/$playlistId"))
                                }
                            }
                            .onFailure { error ->
                                Timber.tag(TAG).w(error, "Failed to resolve OLAK5uy_ album browseId for %s; falling back to online_playlist", playlistId)
                                requestSheetCollapse()
                                sendEvent(PlayerEvent.Navigate("online_playlist/$playlistId"))
                                sendEvent(PlayerEvent.ShowToast(R.string.page_not_found_on_youtube))
                            }
                    }
                } else {
                    coroutineScope.launch {
                        requestSheetCollapse()
                        sendEvent(PlayerEvent.Navigate("online_playlist/$playlistId"))
                    }
                }
            }
            is ParsedIntentAction.YouTubeAlbum -> {
                coroutineScope.launch {
                    requestSheetCollapse()
                    sendEvent(PlayerEvent.Navigate("album/${action.browseId}"))
                }
            }
            is ParsedIntentAction.YouTubeArtist -> {
                coroutineScope.launch {
                    requestSheetCollapse()
                    sendEvent(PlayerEvent.Navigate("artist/${action.artistId}"))
                }
            }
            is ParsedIntentAction.YouTubeVideo -> {
                coroutineScope.launch {
                    val result = resolveQueueMediaItemUseCase?.invoke(action.videoId, action.playlistId)
                    if (result == null) {
                        sendEvent(PlayerEvent.ShowToast(R.string.error_unknown))
                        return@launch
                    }
                    result
                        .onSuccess { mediaItem ->
                            val connection = awaitPlayerConnection()
                            if (connection != null) {
                                withContext(mainDispatcher) {
                                    connection.playQueue(ListQueue(items = listOf(mediaItem)))
                                }
                            } else {
                                Timber.tag(TAG).w("Timed out waiting for PlayerConnection for videoId=%s", action.videoId)
                                sendEvent(PlayerEvent.ShowToast(R.string.error_unknown))
                            }
                        }
                        .onFailure { error ->
                            Timber.tag(TAG).w(error, "Failed to resolve deep link videoId=%s", action.videoId)
                            sendEvent(PlayerEvent.ShowToast(R.string.page_not_found_on_youtube))
                        }
                }
            }
            is ParsedIntentAction.YouTubeWatchPlaylist -> {
                coroutineScope.launch {
                    val result = resolveWatchPlaylistEndpointUseCase?.invoke(action.playlistId, action.shuffle)
                    if (result == null) {
                        sendEvent(PlayerEvent.ShowToast(R.string.error_unknown))
                        return@launch
                    }
                    result
                        .onSuccess { endpoint ->
                            if (endpoint != null) {
                                val connection = awaitPlayerConnection()
                                if (connection != null) {
                                    withContext(mainDispatcher) {
                                        connection.playQueue(YouTubeQueue.playlist(endpoint))
                                    }
                                } else {
                                    Timber.tag(TAG).w("Timed out waiting for PlayerConnection for playlistId=%s", action.playlistId)
                                    sendEvent(PlayerEvent.ShowToast(R.string.error_unknown))
                                }
                            } else {
                                requestSheetCollapse()
                                sendEvent(PlayerEvent.Navigate("online_playlist/${action.playlistId}"))
                            }
                        }
                        .onFailure { error ->
                            Timber.tag(TAG).w(error, "Failed to resolve watch playlistId=%s", action.playlistId)
                            sendEvent(PlayerEvent.ShowToast(R.string.page_not_found_on_youtube))
                        }
                }
            }
            else -> {}
        }
    }

    companion object {
        private const val TAG = "DeepLinkHandler"
        internal const val DEFAULT_CONNECTION_TIMEOUT_MS = 5_000L
    }
}
