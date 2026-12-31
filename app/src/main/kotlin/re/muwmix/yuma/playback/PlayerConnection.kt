/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback

import re.muwmix.yuma.constants.PlaybackSource

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
import androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
import androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.Player.STATE_ENDED
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.common.C
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import re.muwmix.yuma.playback.resolvers.LOCAL_FILE_PLAYBACK_URL
import re.muwmix.yuma.utils.YTPlayerUtils
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.stateIn
import re.muwmix.yuma.constants.MediaSessionConstants
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.codecLabel
import re.muwmix.yuma.db.entities.formattedQuality
import re.muwmix.yuma.extensions.currentMetadata
import re.muwmix.yuma.extensions.getCurrentQueueIndex
import re.muwmix.yuma.extensions.getQueueWindows
import re.muwmix.yuma.playback.MusicService.MusicBinder
import re.muwmix.yuma.playback.resolvers.getFormatForSource
import re.muwmix.yuma.playback.queues.Queue
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.isLocalMediaId
import re.muwmix.yuma.utils.reportException
import java.util.concurrent.ExecutionException
import jakarta.inject.Inject
import kotlin.math.roundToInt


@OptIn(ExperimentalCoroutinesApi::class)
class PlayerConnection(
    context: Context,
    binder: MusicBinder,
    val database: MusicDatabase,
    val scope: CoroutineScope,
) : Player.Listener {
    val service = binder.service
    val player = service.player

    // cada troca de deck (Crossmix/Crossfade) muda o player: guardar a referência apontaria para um já liberado
    val localPlayer: ExoPlayer get() = service.localPlayer

    private val appContext = context.applicationContext
    private val mainExecutor = ContextCompat.getMainExecutor(appContext)
    private val controllerFuture =
        service.serviceSessionHolder.sessionToken?.let { token -> MediaController.Builder(appContext, token).buildAsync() }

    val playbackState = MutableStateFlow(player.playbackState)
    private val playWhenReady = MutableStateFlow(player.playWhenReady)
    val playbackParameters = MutableStateFlow(player.playbackParameters)
    val isPlaying =
        combine(playbackState, playWhenReady) { playbackState, playWhenReady ->
            playWhenReady && playbackState != STATE_ENDED
        }.stateIn(
            scope,
            SharingStarted.Lazily,
            player.playWhenReady && player.playbackState != STATE_ENDED,
        )
    val mediaMetadata = service.currentMediaMetadata
    val dislikedIds: StateFlow<Set<String>> = service.dislikeStore.dislikedIds
    val currentSong =
        mediaMetadata.flatMapLatest { metadata ->
            if (metadata == null) {
                kotlinx.coroutines.flow.flowOf(null)
            } else {
                val cleanSpotifyId = LikeSourceResolver.extractCleanSpotifyId(metadata.spotifyTrackId ?: metadata.id)
                database.songByMetadata(
                    songId = metadata.id,
                    spotifyId = cleanSpotifyId,
                    isrc = metadata.isrc?.takeIf { it.isNotBlank() },
                )
            }
        }
    val currentLyrics =
        mediaMetadata.flatMapLatest { mediaMetadata ->
            database.lyrics(mediaMetadata?.id)
        }
    val currentPlaybackSource = service.currentPlaybackSourceFlow
    val currentFormat = service.currentFormat

    val audioFormat = MutableStateFlow<String?>(null)

    /**
     * De onde a faixa atual está tocando, em texto curto para o selo do player.
     * Se o FLAC foi pedido mas não estava disponível, o app já cai para o YouTube sozinho;
     * aqui isso fica visível ("YouTube · FLAC indisponível") em vez de silencioso.
     */
    val playbackSourceLabel =
        combine(
            mediaMetadata,
            currentSong,
            service.currentPlaybackSourceFlow,
            service.actualPlaybackSources,
            currentFormat,
            audioFormat,
        ) { values ->
            val metadata = values[0] as re.muwmix.yuma.models.MediaMetadata?
            val song = values[1] as re.muwmix.yuma.db.entities.Song?
            val selectedSource = values[2] as PlaybackSource
            @Suppress("UNCHECKED_CAST")
            val actualSources = values[3] as Map<String, PlaybackSource>
            val format = values[4] as re.muwmix.yuma.db.entities.FormatEntity?
            val liveAudioFormat = values[5] as String?
            resolvePlaybackSourceLabel(
                mediaId = metadata?.id,
                isLocalSong = song?.song?.isLocal == true,
                selectedSource = selectedSource,
                actualSource = metadata?.id?.let { id -> actualSources[id] ?: actualSources[SpotifyPlaceholders.streamIdFor(id)] },
                format = format,
                liveAudioFormat = liveAudioFormat,
                audioLabel = service.getString(re.muwmix.yuma.R.string.playback_source_audio_label),
                flacUnavailableLabel = service.getString(re.muwmix.yuma.R.string.playback_source_youtube_flac_unavailable),
            )
        }.distinctUntilChanged()

    val queueTitle = MutableStateFlow<String?>(null)
    val queueOriginRoute = MutableStateFlow<String?>(null)
    val queueWindows = MutableStateFlow<List<Timeline.Window>>(emptyList())
    val currentMediaItemIndex = MutableStateFlow(-1)
    val currentWindowIndex = MutableStateFlow(-1)

    val shuffleModeEnabled = MutableStateFlow(false)
    val repeatMode = MutableStateFlow(REPEAT_MODE_OFF)

    val canSkipPrevious = MutableStateFlow(true)
    val canSkipNext = MutableStateFlow(true)

    /** Changes when the position jumps: another track, or a seek from a headset or the notification. */
    val positionJumps = MutableStateFlow(0)

    val error = MutableStateFlow<PlaybackException?>(null)
    val waitingForNetworkConnection = service.waitingForNetworkConnection
    val queueRestoreCompleted = service.queueRestoreCompleted
    val isMixing = service.isMixing
    val audioSignalPath = service.audioSignalPath

    init {
        player.addListener(this)

        playbackState.value = player.playbackState
        playWhenReady.value = player.playWhenReady
        playbackParameters.value = player.playbackParameters
        queueTitle.value = service.queueTitle
        queueOriginRoute.value = service.queueOriginRoute
        queueWindows.value = player.getQueueWindows()
        currentWindowIndex.value = player.getCurrentQueueIndex()
        currentMediaItemIndex.value = player.currentMediaItemIndex
        shuffleModeEnabled.value = player.shuffleModeEnabled
        repeatMode.value = player.repeatMode
        if (player.mediaItemCount > 0 && service.currentMediaMetadata.value == null) {
            service.currentMediaMetadata.value = player.currentMetadata
        }
    }

    private var playRequestGeneration = 0L

    fun beginPlayQueueRequest(): Long {
        return synchronized(this) {
            ++playRequestGeneration
        }
    }

    fun playQueue(queue: Queue) {
        synchronized(this) {
            playRequestGeneration++
            if (re.muwmix.yuma.BuildConfig.DEBUG) {
                val mediaId = queue.preloadItem?.id
                    ?: (queue as? re.muwmix.yuma.playback.queues.LocalAlbumRadio)?.let { it.albumWithSongs.songs.getOrNull(it.startIndex)?.id }
                    ?: (queue as? re.muwmix.yuma.playback.queues.YouTubeQueue)?.endpoint?.videoId
                    ?: PlaybackTiming.lastClickMediaId
                val id = if (mediaId != null && mediaId == PlaybackTiming.lastClickMediaId && PlaybackTiming.lastClickAttemptId > 0L) {
                    PlaybackTiming.lastClickAttemptId
                } else if (mediaId != null) {
                    PlaybackTiming.getAttemptId(mediaId)
                } else {
                    PlaybackTiming.markClick(null)
                }
                PlaybackTiming.log("COMMAND_DISPATCHED", attemptId = id, mediaId = mediaId, extra = "queue=${queue.javaClass.simpleName}")
            }
            service.playQueue(queue)
        }
    }

    fun playQueueIfCurrent(queue: Queue, generation: Long): Boolean {
        synchronized(this) {
            if (generation != playRequestGeneration) return false
            playRequestGeneration++
            if (re.muwmix.yuma.BuildConfig.DEBUG) {
                val mediaId = queue.preloadItem?.id
                    ?: (queue as? re.muwmix.yuma.playback.queues.LocalAlbumRadio)?.let { it.albumWithSongs.songs.getOrNull(it.startIndex)?.id }
                    ?: (queue as? re.muwmix.yuma.playback.queues.YouTubeQueue)?.endpoint?.videoId
                    ?: PlaybackTiming.lastClickMediaId
                val id = if (mediaId != null && mediaId == PlaybackTiming.lastClickMediaId && PlaybackTiming.lastClickAttemptId > 0L) {
                    PlaybackTiming.lastClickAttemptId
                } else if (mediaId != null) {
                    PlaybackTiming.getAttemptId(mediaId)
                } else {
                    PlaybackTiming.markClick(null)
                }
                PlaybackTiming.log("COMMAND_DISPATCHED", attemptId = id, mediaId = mediaId, extra = "queue=${queue.javaClass.simpleName} gated")
            }
            service.playQueue(queue)
            return true
        }
    }

    fun startRadioSeamlessly() {
        synchronized(this) {
            playRequestGeneration++
            service.startRadioSeamlessly()
        }
    }

    fun playNext(item: MediaItem) = playNext(listOf(item))

    fun playNext(items: List<MediaItem>) {
        service.playNext(items)
    }

    fun addToQueue(item: MediaItem) = addToQueue(listOf(item))

    fun addToQueue(items: List<MediaItem>) {
        service.addToQueue(items)
    }

    fun clearQueue() {
        synchronized(this) {
            playRequestGeneration++
            service.clearQueue()
        }
    }

    val activeCarProfile get() = service.audioLabStore.activeCarProfile
    val connectedCarName get() = service.audioLabStore.connectedCarName

    fun applyManualCarAudioProfile(profile: re.muwmix.yuma.car.CarAudioProfile?) {
        service.audioLabStore.applyCarProfile(profile, service.audioLabStore.connectedCarName.value)
    }

    fun playFromVoiceSearch(
        query: String,
        onFeedback: ((String) -> Unit)? = null,
    ) {
        synchronized(this) {
            playRequestGeneration++
            service.playFromVoiceSearch(query, onFeedback)
        }
    }

    fun downloadCurrentSongInFlac(): String? {
        val meta = mediaMetadata.value ?: player.currentMetadata ?: return null
        val title = meta.title.ifBlank { return null }
        val artist = meta.artists.joinToString(", ") { it.name }
        val album = meta.album?.title.orEmpty()
        val wifiOnly = re.muwmix.yuma.utils.PreferenceStore.get(re.muwmix.yuma.constants.FlacDownloadWifiOnlyKey) ?: false
        val isMetered = service.connectivityManager.isActiveNetworkMetered
        re.muwmix.yuma.download.FlacDownloader.downloadFlac(
            context = appContext,
            songId = meta.id,
            title = title,
            artist = artist,
            album = album,
            isrc = meta.isrc,
        )
        return if (wifiOnly && isMetered) {
            "Na fila Wi-Fi (FLAC): $title"
        } else {
            "Baixando em FLAC: $title"
        }
    }

    fun toggleLike() {
        service.toggleLike()
    }

    fun toggleDislike(songId: String) {
        service.toggleDislike(songId)
    }

    fun setDislike(songId: String, disliked: Boolean) {
        service.setDislike(songId, disliked)
    }

    fun seekToNext() {
        player.seekToNext()
        player.prepare()
        player.playWhenReady = true
    }

    fun forceSkipPrevious() {
        if (player.hasPreviousMediaItem()) {
            player.seekToDefaultPosition(player.previousMediaItemIndex)
        } else {
            player.seekTo(0L)
        }
        player.prepare()
        player.playWhenReady = true
    }
    fun seekToPrevious(forceSkip: Boolean = false) {
        if (forceSkip) {
            if (player.hasPreviousMediaItem()) {
                player.seekToDefaultPosition(player.previousMediaItemIndex)
            } else {
                player.seekTo(0L)
            }
        } else {
            player.seekToPrevious()
        }
        player.prepare()
        player.playWhenReady = true
    }

    override fun onPlaybackStateChanged(state: Int) {
        playbackState.value = state
        error.value = player.playerError
    }

    override fun onPlayWhenReadyChanged(
        newPlayWhenReady: Boolean,
        reason: Int,
    ) {
        playWhenReady.value = newPlayWhenReady
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        this.playbackParameters.value = playbackParameters
    }

    override fun onMediaItemTransition(
        mediaItem: MediaItem?,
        reason: Int,
    ) {
        audioFormat.value = null
        currentMediaItemIndex.value = player.currentMediaItemIndex
        currentWindowIndex.value = player.getCurrentQueueIndex()
        updateCanSkipPreviousAndNext()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        positionJumps.value++
    }

    override fun onTimelineChanged(
        timeline: Timeline,
        reason: Int,
    ) {
        queueWindows.value = player.getQueueWindows()
        queueTitle.value = service.queueTitle
        queueOriginRoute.value = service.queueOriginRoute
        currentMediaItemIndex.value = player.currentMediaItemIndex
        currentWindowIndex.value = player.getCurrentQueueIndex()
        updateCanSkipPreviousAndNext()
    }

    override fun onShuffleModeEnabledChanged(enabled: Boolean) {
        shuffleModeEnabled.value = enabled
        queueWindows.value = player.getQueueWindows()
        currentWindowIndex.value = player.getCurrentQueueIndex()
        updateCanSkipPreviousAndNext()
    }

    override fun onRepeatModeChanged(mode: Int) {
        repeatMode.value = mode
        updateCanSkipPreviousAndNext()
    }

    override fun onPlayerErrorChanged(playbackError: PlaybackException?) {
        if (playbackError != null) {
            reportException(playbackError)
            if (re.muwmix.yuma.BuildConfig.DEBUG) {
                var isLogin = false
                var t: Throwable? = playbackError
                while (t != null) {
                    if (t is YTPlayerUtils.LoginRequiredForPlaybackException) {
                        isLogin = true
                        break
                    }
                    t = t.cause
                }
                if (isLogin) {
                    PlaybackTiming.log(
                        "LOGIN_REQUIRED_MEDIA3_HANDLER",
                        mediaId = player.currentMediaItem?.mediaId,
                        extra = "code=${playbackError.errorCode}",
                    )
                }
            }
        }
        error.value = playbackError
    }

    fun dismissPlaybackError() {
        error.value = null
    }

    override fun onTracksChanged(tracks: Tracks) {
        var foundBitrate = -1
        var foundSampleRate = -1
        var foundBitsPerSample = 0
        var foundMimeType = "UNKNOWN"

        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
                val format = group.getTrackFormat(0)
                foundMimeType = format.sampleMimeType?.substringAfter("audio/")?.uppercase() ?: "UNKNOWN"

                var bitrate = format.bitrate
                if (bitrate <= 0) bitrate = format.peakBitrate
                if (bitrate <= 0) bitrate = format.averageBitrate

                foundBitrate = bitrate
                foundSampleRate = format.sampleRate
                foundBitsPerSample = pcmEncodingToBits(format.pcmEncoding)
                break
            }
        }

        if (foundMimeType != "UNKNOWN") {
            val isLossless = foundMimeType.contains("FLAC", true) || foundMimeType.contains("ALAC", true)

            if (!isLossless && foundBitrate > 0) {
                audioFormat.value =
                    formatAudioQualityBadge(
                        codecLabel = foundMimeType,
                        bitsPerSample = 0,
                        sampleRateHz = foundSampleRate,
                        bitrateBps = foundBitrate,
                        isLossless = false,
                    )
            } else {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val mediaId = mediaMetadata.value?.id ?: return@launch
                    val resolvedId =
                        if (SpotifyPlaceholders.isPlaceholder(mediaId)) {
                            // Só o par já encontrado: procurar no YouTube para montar um selo gastaria rede à toa.
                            val ytId = SpotifyPlaceholders.streamIdFor(mediaId)
                            if (ytId != mediaId) {
                                ytId
                            } else {
                                val cleanSpotifyId = LikeSourceResolver.extractCleanSpotifyId(mediaId) ?: mediaId
                                database.getSpotifyMatch(cleanSpotifyId)?.youtubeId
                                    ?: database.getSpotifyMatch(mediaId)?.youtubeId
                                    ?: mediaId
                            }
                        } else {
                            mediaId
                        }
                    val source =
                        service.actualPlaybackSources.value[mediaId]
                            ?: service.actualPlaybackSources.value[resolvedId]
                            ?: service.currentPlaybackSource
                    val formatEntity =
                        if (mediaId != resolvedId && source == PlaybackSource.FLAC) {
                            database.getFormatForSource(mediaId, source)
                                ?: database.getFormatForSource(resolvedId, source)
                        } else {
                            database.getFormatForSource(resolvedId, source)
                        }

                    if (mediaMetadata.value?.id != mediaId) return@launch

                    if (isLossless && formatEntity != null) {
                        val quality = formatEntity.formattedQuality()
                        audioFormat.value = when {
                            quality != "Unknown" -> "${formatEntity.codecLabel()} · $quality"
                            else -> formatAudioQualityBadge(
                                codecLabel = formatEntity.codecLabel(),
                                bitsPerSample = foundBitsPerSample,
                                sampleRateHz = foundSampleRate,
                                bitrateBps = foundBitrate,
                                isLossless = true,
                            )
                        }
                    } else if (isLossless && formatEntity == null) {
                        audioFormat.value =
                            formatAudioQualityBadge(
                                codecLabel = foundMimeType,
                                bitsPerSample = foundBitsPerSample,
                                sampleRateHz = foundSampleRate,
                                bitrateBps = foundBitrate,
                                isLossless = true,
                            )
                    } else {
                        val finalBitrate = when {
                            foundBitrate > 0 -> foundBitrate
                            formatEntity != null && formatEntity.bitrate > 0 -> formatEntity.bitrate
                            else -> -1
                        }

                        audioFormat.value =
                            formatAudioQualityBadge(
                                codecLabel = foundMimeType,
                                bitsPerSample = 0,
                                sampleRateHz = foundSampleRate,
                                bitrateBps = finalBitrate,
                                isLossless = false,
                            )
                    }
                }
            }
        }
    }

    private fun updateCanSkipPreviousAndNext() {
        if (!player.currentTimeline.isEmpty) {
            val window =
                player.currentTimeline.getWindow(player.currentMediaItemIndex, Timeline.Window())
            canSkipPrevious.value = player.isCommandAvailable(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) ||
                !window.isLive ||
                player.isCommandAvailable(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            canSkipNext.value = window.isLive &&
                window.isDynamic ||
                player.isCommandAvailable(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        } else {
            canSkipPrevious.value = false
            canSkipNext.value = false
        }
    }

    fun moveInShuffleOrder(
        fromIndex: Int,
        toIndex: Int,
    ) {
        val future = controllerFuture ?: return
        future.addListener(
            {
                val controller =
                    try {
                        future.get()
                    } catch (e: ExecutionException) {
                        reportException(e)
                        return@addListener
                    }
                controller.sendCustomCommand(
                    MediaSessionConstants.CommandMoveInShuffleOrder,
                    bundleOf(
                        MediaSessionConstants.EXTRA_FROM_INDEX to fromIndex,
                        MediaSessionConstants.EXTRA_TO_INDEX to toIndex,
                    ),
                )
            },
            mainExecutor,
        )
    }

    fun dispose() {
        player.removeListener(this)
        controllerFuture?.let(MediaController::releaseFuture)
    }
}

internal fun pcmEncodingToBits(pcmEncoding: Int): Int =
    when (pcmEncoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
        else -> 0
    }

internal fun formatAudioQualityBadge(
    codecLabel: String,
    bitsPerSample: Int,
    sampleRateHz: Int,
    bitrateBps: Int,
    isLossless: Boolean,
): String {
    val label = codecLabel.trim()
    if (label.isEmpty()) return ""
    if (isLossless) {
        val rateText =
            if (sampleRateHz > 0) {
                if (sampleRateHz % 1000 == 0) {
                    "${sampleRateHz / 1000} kHz"
                } else {
                    val khz = (sampleRateHz / 100.0).roundToInt() / 10.0
                    "$khz kHz"
                }
            } else {
                null
            }
        return when {
            bitsPerSample > 0 && rateText != null -> "$label · $bitsPerSample-bit / $rateText"
            rateText != null -> "$label · $rateText"
            bitrateBps > 0 -> {
                val kbps = if (bitrateBps > 2000) bitrateBps / 1000 else bitrateBps
                "$label · $kbps kbps"
            }
            else -> label
        }
    }
    return if (bitrateBps > 0) {
        val kbps = if (bitrateBps > 2000) bitrateBps / 1000 else bitrateBps
        "$label · $kbps kbps"
    } else {
        label
    }
}

private val LiveKbps = Regex("""(\d+) kbps""")

/**
 * "MP3 320", "MP3 192" ou só "MP3" enquanto o player não mediu a taxa. A taxa guardada no banco não serve: ela é
 * estimada pelo tamanho do arquivo, que inclui a capa.
 */
private fun localMp3Label(liveAudioFormat: String): String {
    val kbps = LiveKbps.find(liveAudioFormat)?.groupValues?.get(1)?.toIntOrNull() ?: return "MP3"
    return if (kbps in 310..330) "MP3 320" else "MP3 $kbps"
}

/**
 * Rótulo de origem exibido no Tocando Agora e no Modo Carro ("FLAC Offline", "MP3 320 Offline",
 * "FLAC", "YouTube · FLAC indisponível", "YouTube"). Reconhece faixas locais/offline mesmo quando
 * o streaming está em YouTube Music ou quando o arquivo toca direto via URI `content://`.
 */
internal fun resolvePlaybackSourceLabel(
    mediaId: String?,
    isLocalSong: Boolean,
    selectedSource: PlaybackSource,
    actualSource: PlaybackSource?,
    format: re.muwmix.yuma.db.entities.FormatEntity?,
    liveAudioFormat: String?,
    audioLabel: String = "Áudio",
    flacUnavailableLabel: String = "YouTube · FLAC indisponível",
): String {
    val id = mediaId ?: return ""
    val isOfflineLocal =
        format?.playbackUrl == LOCAL_FILE_PLAYBACK_URL ||
            isLocalSong ||
            id.isLocalMediaId()
    if (isOfflineLocal) {
        val mime = format?.mimeType.orEmpty()
        val codec = format?.codecs.orEmpty()
        val live = liveAudioFormat.orEmpty()
        return when {
            mime.contains("flac", ignoreCase = true) ||
                codec.contains("flac", ignoreCase = true) ||
                live.contains("FLAC", ignoreCase = true) -> "FLAC Offline"
            codec.contains("alac", ignoreCase = true) ||
                live.contains("ALAC", ignoreCase = true) -> "ALAC Offline"
            mime.contains("mpeg", ignoreCase = true) ||
                codec.equals("mp3", ignoreCase = true) ||
                live.contains("MP3", ignoreCase = true) ->
                "${localMp3Label(live)} Offline"
            mime.startsWith("audio/", ignoreCase = true) -> "${format?.codecs?.ifBlank { null }?.uppercase() ?: audioLabel} Offline"
            format?.playbackUrl == LOCAL_FILE_PLAYBACK_URL -> "FLAC Offline"
            else -> "$audioLabel Offline"
        }
    }
    val actual = actualSource ?: return ""
    return when {
        actual == PlaybackSource.FLAC -> {
            val mime = format?.mimeType.orEmpty()
            val codec = format?.codecs.orEmpty()
            val live = liveAudioFormat.orEmpty()
            when {
                mime.contains("mpeg", ignoreCase = true) ||
                    codec.equals("mp3", ignoreCase = true) ||
                    live.contains("MP3", ignoreCase = true) -> "MP3 320"
                mime.contains("mp4", ignoreCase = true) ||
                    mime.contains("aac", ignoreCase = true) ||
                    codec.equals("m4a", ignoreCase = true) ||
                    codec.equals("aac", ignoreCase = true) ||
                    live.contains("AAC", ignoreCase = true) -> "AAC 320"
                mime.contains("ogg", ignoreCase = true) ||
                    codec.equals("ogg", ignoreCase = true) ||
                    codec.equals("opus", ignoreCase = true) ||
                    live.contains("OGG", ignoreCase = true) -> "OGG 320"
                else -> "FLAC"
            }
        }
        selectedSource == PlaybackSource.FLAC -> flacUnavailableLabel
        else -> "YouTube"
    }
}
