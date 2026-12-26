package re.muwmix.yuma.ui.navigation

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
import androidx.navigation.NavHostController
import kotlinx.coroutines.Dispatchers
import re.muwmix.yuma.localmedia.ExternalAudioTags
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.MainActivity
import re.muwmix.yuma.models.ParsedIntentAction
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.playback.queues.Queue
import re.muwmix.yuma.playback.service.MusicServiceBinding
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.spotify.SpotifyTracksQueue
import re.muwmix.yuma.utils.AppSecurityPolicies
import re.muwmix.yuma.utils.IntentParser
import re.muwmix.yuma.utils.SpotifyLinks
import timber.log.Timber
import re.muwmix.yuma.utils.reportException

class MainIntentRouter(
    private val activity: MainActivity,
    private val serviceBinding: MusicServiceBinding,
) {
    /** Intent recebido e ainda não tratado; é estado para a tela reagir a cada novo onNewIntent. */
    var pendingIntent by mutableStateOf<Intent?>(null)
    var pendingDeepLinkQueue: Queue? = null
        private set
    var pendingVoiceSearchQuery: String? = null
        private set
    var pendingBackupRestoreUri by mutableStateOf<Uri?>(null)

    private val playerConnection: PlayerConnection?
        get() = serviceBinding.playerConnection

    /** Lê as tags do arquivo (thread de IO); sem tags, o título é o nome do arquivo, como antes. */
    fun toExternalAudioMediaItem(uri: Uri): MediaItem {
        val mediaId = uri.toString()
        val tags = ExternalAudioTags.read(activity, uri)
        val title = tags.title ?: IntentParser.resolveExternalAudioTitle(activity, uri)
        val artists = ExternalAudioTags.splitArtists(tags.artist)
        val metadata = re.muwmix.yuma.models.MediaMetadata(
            id = mediaId,
            title = title,
            artists = artists.map { re.muwmix.yuma.models.MediaMetadata.Artist(id = null, name = it) },
            duration = tags.durationSec,
            thumbnailUrl = tags.artworkUri,
            // álbum sem ID no catálogo: vai só para o media3 (notificação), não para o banco
        )
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(uri)
            .setTag(metadata)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artists.joinToString(", ").ifEmpty { null })
                    .setAlbumTitle(tags.album)
                    .setArtworkUri(tags.artworkUri?.let(Uri::parse))
                    .setIsPlayable(true)
                    .setMediaType(MEDIA_TYPE_MUSIC)
                    .build()
            ).build()
    }

    fun playPendingDeepLinkQueueIfReady() {
        val pending = pendingDeepLinkQueue ?: return
        val connection = playerConnection ?: return
        pendingDeepLinkQueue = null
        connection.playQueue(pending)
    }

    fun playPendingVoiceSearchIfReady() {
        val query = pendingVoiceSearchQuery ?: return
        val connection = playerConnection ?: return
        pendingVoiceSearchQuery = null
        connection.playFromVoiceSearch(query)
    }

    fun onServiceConnected(connection: PlayerConnection) {
        playPendingDeepLinkQueueIfReady()
        playPendingVoiceSearchIfReady()
    }

    fun onServiceDisconnected() = Unit

    fun onStart() {
        playPendingDeepLinkQueueIfReady()
    }

    fun startMusicServiceSafely() {
        runCatching { activity.startService(Intent(activity, MusicService::class.java)) }
            .onFailure { reportException(it) }
    }

    /**
     * Com o app fechado, o link chega antes de o NavHost montar o grafo e navigate() lança
     * IllegalArgumentException ("Navigation graph has not been set"). Espera o grafo (até 10 s).
     */
    private fun navigateWhenReady(navController: NavHostController, route: String) {
        activity.lifecycleScope.launch {
            repeat(200) {
                if (runCatching { navController.graph }.isSuccess) {
                    val entry = navController.currentBackStackEntry
                    val currentConcrete =
                        re.muwmix.yuma.download.resolveConcreteNavRoute(entry?.destination?.route) { key ->
                            entry?.arguments?.getString(key)
                        }
                    if (route.startsWith("auto_playlist/downloaded") &&
                        re.muwmix.yuma.download.isSameDownloadDestinationRoute(currentConcrete, route)
                    ) {
                        val requestedTab =
                            if (route.contains("tab=progress")) {
                                re.muwmix.yuma.viewmodels.DownloadLibraryTab.PROGRESS
                            } else {
                                re.muwmix.yuma.viewmodels.DownloadLibraryTab.DOWNLOADED
                            }
                        re.muwmix.yuma.download.DownloadLibraryTabBus.requestTab(requestedTab)
                    } else {
                        navController.openRoute(route)
                    }
                    return@launch
                }
                delay(50)
            }
        }
    }

    private fun playSpotifyTrack(trackId: String) {
        startMusicServiceSafely()
        activity.lifecycleScope.launch {
            val track = withContext(Dispatchers.IO) {
                Spotify.track(trackId).getOrNull()
            }
            if (track == null) {
                Timber.w("Spotify track link: track %s not found", trackId)
                return@launch
            }
            val meta = withContext(Dispatchers.IO) {
                SpotifyPlaybackResolver.resolveToMetadata(track, activity.database)
            } ?: return@launch
            pendingDeepLinkQueue = SpotifyTracksQueue(
                title = track.name,
                allTracks = listOf(track),
                startIndex = 0,
                preloadItem = meta,
                totalCount = 1,
                hasCustomOrder = true,
            )
            playPendingDeepLinkQueueIfReady()
        }
    }

    fun handleIntent(
        intent: Intent?,
        navController: NavHostController,
    ) {
        if (intent == null) return

        if (intent.getBooleanExtra(re.muwmix.yuma.car.CarConnectionNotification.EXTRA_CAR_PLAY_NOW, false)) {
            intent.removeExtra(re.muwmix.yuma.car.CarConnectionNotification.EXTRA_CAR_PLAY_NOW)
            re.muwmix.yuma.car.CarConnectionNotification.dismiss(activity)
            re.muwmix.yuma.car.CarMode.onCarConnected()
            startMusicServiceSafely()
            activity.lifecycleScope.launch {
                val connection = serviceBinding.playerConnection ?: run {
                    repeat(20) {
                        delay(100)
                        serviceBinding.playerConnection?.let { return@run it }
                    }
                    null
                } ?: return@launch
                if (awaitRestorablePlayback(connection)) {
                    val p = connection.player
                    if (p.playbackState == androidx.media3.common.Player.STATE_ENDED) p.seekToDefaultPosition()
                    if (p.playbackState == androidx.media3.common.Player.STATE_IDLE) p.prepare()
                    if (!p.playWhenReady) p.play()
                }
            }
            return
        }

        intent.getStringExtra("navigate_to")?.takeIf { it.isNotBlank() }?.let { route ->
            intent.removeExtra("navigate_to")
            if (AppSecurityPolicies.isAllowedExternalNavigateToRoute(route)) {
                navigateWhenReady(navController, route)
            } else {
                Timber.w("Blocked untrusted navigate_to intent route")
            }
            return
        }

        // Link de playlist/álbum do Spotify (aberto, compartilhado, colado ou copiado): abre a tela
        // da playlist, onde dá para ver as faixas e baixar.
        val spotifyLink = SpotifyLinks.find(intent.dataString)
            ?: SpotifyLinks.find(intent.getStringExtra(Intent.EXTRA_TEXT))
        if (spotifyLink != null) {
            navigateWhenReady(navController, spotifyLink.route)
            return
        }

        // Link de faixa do Spotify: toca a faixa (mesmo caminho do "Tocar" do menu da faixa).
        val spotifyTrackId = SpotifyLinks.findTrackId(intent.dataString)
            ?: SpotifyLinks.findTrackId(intent.getStringExtra(Intent.EXTRA_TEXT))
        if (spotifyTrackId != null) {
            playSpotifyTrack(spotifyTrackId)
            return
        }

        val action = IntentParser.parse(intent, activity) ?: return

        when (action) {
            is ParsedIntentAction.BackupRestore -> {
                pendingBackupRestoreUri = action.uri
            }
            is ParsedIntentAction.VoiceSearch -> {
                pendingVoiceSearchQuery = action.query
                startMusicServiceSafely()
                playPendingVoiceSearchIfReady()
            }
            is ParsedIntentAction.ExternalAudio -> {
                startMusicServiceSafely()
                activity.lifecycleScope.launch {
                    val mediaItems = withContext(Dispatchers.IO) {
                        action.uris.map { uri -> toExternalAudioMediaItem(uri) }
                    }
                    pendingDeepLinkQueue = ListQueue(items = mediaItems)
                    playPendingDeepLinkQueueIfReady()
                }
            }
            is ParsedIntentAction.Login,
            is ParsedIntentAction.YouTubePlaylist,
            is ParsedIntentAction.YouTubeAlbum,
            is ParsedIntentAction.YouTubeArtist,
            is ParsedIntentAction.YouTubeVideo,
            is ParsedIntentAction.YouTubeWatchPlaylist -> {
                startMusicServiceSafely()
                activity.playerViewModel.handleDeepLinkAction(action)
            }
        }
    }
}

internal suspend fun awaitRestorablePlayback(connection: PlayerConnection): Boolean {
    repeat(15) {
        if (
            connection.player.currentMediaItem != null ||
            connection.player.mediaItemCount > 0 ||
            connection.mediaMetadata.value != null
        ) {
            return true
        }
        delay(100)
    }

    return (
        connection.player.currentMediaItem != null ||
            connection.player.mediaItemCount > 0 ||
            connection.mediaMetadata.value != null
    )
}
