package re.muwmix.yuma.ui

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.smart.TrackAnalyzer
import re.muwmix.yuma.ui.player.findCause
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.signalSummaryOf
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.YTPlayerUtils

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackStateHolder(
    private val coroutineScope: CoroutineScope,
    private val connectionFlow: StateFlow<PlayerConnection?>,
    private val playerConnectionProvider: () -> PlayerConnection?,
    private val audioPlayerProvider: () -> Player?,
    private val uiStateProvider: () -> PlayerUiState,
    private val updateUiState: ((PlayerUiState) -> PlayerUiState) -> Unit,
    private val onResetLyrics: () -> Unit,
    private val onManageTicker: (Boolean) -> Unit,
    private val onPositionJump: () -> Unit,
) {
    private val sleepTimer get() = playerConnectionProvider()?.service?.sleepTimer

    init {
        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { it.error }
                .collect { error ->
                    if (re.muwmix.yuma.BuildConfig.DEBUG && error != null) {
                        val hasLogin = error.findCause<YTPlayerUtils.LoginRequiredForPlaybackException>() != null ||
                            error.findCause<YTPlayerUtils.InvalidPlaybackLoginContextException>() != null
                        if (hasLogin) {
                            re.muwmix.yuma.playback.PlaybackTiming.log(
                                "LOGIN_REQUIRED_UI_DELIVERED",
                                mediaId = uiStateProvider().trackUrl,
                                extra = "code=${error.errorCode}",
                            )
                        }
                    }
                    updateUiState { it.copy(playbackError = error) }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { it.service.sleepTimer.remainingSeconds }
                .collect { seconds ->
                    updateUiState {
                        it.copy(sleepTimerRemainingSeconds = if (seconds > 0L) seconds.toInt() else null)
                    }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { it.service.transitionMarker }
                .collect { marker ->
                    updateUiState { it.copy(transitionMarker = marker) }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { it.isMixing }
                .collect { mixing ->
                    updateUiState { it.copy(isMixing = mixing) }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { connection -> connection.mediaMetadata }
                .collect { metadata ->
                    if (metadata == null) {
                        val oldId = uiStateProvider().trackUrl
                        if (oldId.isNotEmpty()) {
                            onResetLyrics()
                        }
                        updateUiState {
                            it.copy(
                                trackUrl = "",
                                title = "",
                                artist = "",
                                album = null,
                                coverUrl = "",
                                isPlaying = false,
                                trackAnalysis = null,
                            )
                        }
                        return@collect
                    }
                    val title = metadata.title
                    val artist = metadata.artists.joinToString { it.name }
                    val album = metadata.album?.title

                    val resolvedDuration = if (metadata.duration > 0) {
                        metadata.duration * 1000L
                    } else {
                        audioPlayerProvider()?.duration?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                    }

                    val incomingCoverUrl = metadata.thumbnailUrl?.trim()?.takeIf(String::isNotBlank)

                    val oldId = uiStateProvider().trackUrl
                    val newId = metadata.id
                    if (oldId != newId) {
                        onResetLyrics()
                    }

                    updateUiState { currentUi ->
                        val resolvedCoverUrl = incomingCoverUrl
                            ?: currentUi.coverUrl.takeIf { oldId == newId && it.isNotBlank() }
                            ?: ""
                        currentUi.copy(
                            title = title,
                            artist = artist,
                            album = album,
                            trackUrl = metadata.id,
                            durationMs = resolvedDuration,
                            coverUrl = resolvedCoverUrl,
                            trackAnalysis = TrackAnalyzer.getCached(metadata.id),
                        )
                    }
                }
        }

        coroutineScope.launch {
            TrackAnalyzer.analysisEvents.collect { (mediaId, analysis) ->
                updateUiState { current ->
                    if (current.trackUrl == mediaId) {
                        current.copy(trackAnalysis = analysis)
                    } else {
                        current
                    }
                }
            }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { connection -> combine(connection.playbackState, connection.isPlaying, ::Pair) }
                .collect { (playbackState, isPlaying) ->
                    val realDuration = audioPlayerProvider()?.duration?.takeIf { it > 0L && it != C.TIME_UNSET }
                    updateUiState { current ->
                        current.copy(
                            // Pausada, a música não está carregando: o botão tem de aceitar o toque.
                            isLoading = isPlaying && playbackState == Player.STATE_BUFFERING,
                            isReady = playbackState == Player.STATE_READY,
                            durationMs = if (realDuration != null && current.durationMs <= 0L) realDuration else current.durationMs,
                        )
                    }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { connection ->
                    combine(connection.mediaMetadata, connection.currentSong) { metadata, song ->
                        if (metadata == null) return@combine false
                        if (song != null) return@combine song.song.liked
                        val cleanSpotifyId = LikeSourceResolver.extractCleanSpotifyId(metadata.spotifyTrackId ?: metadata.id)
                        connection.service.database.getSongByMetadata(
                            songId = metadata.id,
                            spotifyId = cleanSpotifyId,
                            isrc = metadata.isrc?.takeIf { it.isNotBlank() },
                        )?.song?.liked == true
                    }
                }
                .collect { isLiked ->
                    updateUiState { currentUi ->
                        currentUi.copy(isLiked = isLiked)
                    }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { connection -> connection.isPlaying }
                .collect { playing ->
                    updateUiState { it.copy(isPlaying = playing) }
                    onManageTicker(playing)
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { it.positionJumps }
                .collect { onPositionJump() }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { connection ->
                    combine(connection.audioSignalPath, connection.playbackSourceLabel, ::signalSummaryOf)
                }
                .distinctUntilChanged()
                .collect { signal ->
                    updateUiState { it.copy(signal = signal) }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { it.shuffleModeEnabled }
                .collect { enabled ->
                    updateUiState { it.copy(shuffleState = if (enabled) "on" else "off") }
                }
        }

        coroutineScope.launch {
            connectionFlow
                .filterNotNull()
                .flatMapLatest { it.repeatMode }
                .collect { mode ->
                    val state = when (mode) {
                        Player.REPEAT_MODE_OFF -> "off"
                        Player.REPEAT_MODE_ONE -> "one"
                        Player.REPEAT_MODE_ALL -> "all"
                        else -> "off"
                    }
                    updateUiState { it.copy(repeatState = state) }
                }
        }
    }

    fun togglePlayPause() {
        val player = audioPlayerProvider() ?: return
        val connection = playerConnectionProvider()
        if (connection?.error?.value != null) {
            connection.dismissPlaybackError()
            player.prepare()
            player.play()
            return
        }
        if (player.playbackState == Player.STATE_BUFFERING) {
            if (player.playWhenReady) {
                player.pause()
            } else {
                connection?.service?.forceRevivePlayback()
            }
            return
        }
        player.togglePlayPause()
    }

    fun playNext() {
        playerConnectionProvider()?.seekToNext()
    }

    fun playPrevious() {
        playerConnectionProvider()?.seekToPrevious()
    }

    fun forceSkipPrevious() {
        playerConnectionProvider()?.forceSkipPrevious()
    }

    fun toggleShuffle() {
        val player = audioPlayerProvider() ?: return
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    fun toggleRepeat() {
        val player = audioPlayerProvider() ?: return
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleLike() {
        playerConnectionProvider()?.toggleLike()
    }

    fun adjustSleepTimer(minutes: Int) {
        val timer = sleepTimer ?: return
        val currentSeconds = timer.remainingSeconds.value
        val newMinutes = (currentSeconds / 60) + minutes
        if (newMinutes > 0) {
            timer.start(newMinutes.toInt())
        } else {
            timer.stop()
        }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimer?.start(minutes)
    }

    fun stopSleepTimer() {
        sleepTimer?.stop()
    }
}
