package re.muwmix.yuma.playback.queue

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.constants.PreferSongOverVideoKey
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.crossfade.isTrackFullyCached
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.get
import re.muwmix.yuma.utils.isLocalMediaId
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

/**
 * Troca, nas próximas faixas da fila, um videoclipe pela gravação de estúdio da mesma música.
 * A faixa que já está tocando nunca muda: quem toca num clipe ouve o clipe.
 */
@OptIn(UnstableApi::class)
internal class MusicVideoSongSwapper(
    private val service: MusicService,
) {
    private val searched = ConcurrentHashMap.newKeySet<String>()

    fun onQueuePosition(currentIndex: Int) {
        if (!service.dataStore.get(PreferSongOverVideoKey, true)) return
        val player = service.player
        val timeline = player.currentTimeline
        if (timeline.isEmpty || currentIndex !in 0 until timeline.windowCount) return
        var index = currentIndex
        repeat(AHEAD) {
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (index == C.INDEX_UNSET || index >= player.mediaItemCount) return
            player.getMediaItemAt(index).metadata?.let(::swapIfVideo)
        }
    }

    private fun swapIfVideo(video: MediaMetadata) {
        if (!SongCounterpartMatcher.isMusicVideo(video)) return
        if (video.id.isLocalMediaId() || SpotifyPlaceholders.isPlaceholder(video.id)) return
        if (!searched.add(video.id)) return
        service.ioScope.launch {
            try {
                if (isOnDevice(video.id)) return@launch
                val results =
                    withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                        YouTube.search(SongCounterpartMatcher.searchQuery(video), YouTube.SearchFilter.FILTER_SONG).getOrNull()
                    }
                if (results == null) {
                    // Sem resposta não é "não existe": tenta de novo quando a fila andar.
                    searched.remove(video.id)
                    return@launch
                }
                val song = SongCounterpartMatcher.pick(video, results.items.filterIsInstance<SongItem>()) ?: return@launch
                withContext(Dispatchers.Main) { replace(video.id, song) }
                // A mesma faixa pode voltar em outra fila.
                searched.remove(video.id)
            } catch (e: CancellationException) {
                searched.remove(video.id)
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Could not look for the song of %s", video.id)
            }
        }
    }

    /** O que já foi baixado toca do aparelho: trocar gastaria dados à toa. */
    private fun isOnDevice(videoId: String): Boolean =
        LocalAudioIndex.known(service, videoId) != null ||
            service.database.getSongByIdBlocking(videoId)?.song?.dateDownload != null ||
            service.isTrackFullyCached(videoId)

    private fun replace(
        videoId: String,
        song: SongItem,
    ) {
        val player = service.player
        if (service.secondaryCrossfadeTarget?.mediaId == videoId) return
        val index =
            (0 until player.mediaItemCount).firstOrNull {
                it != player.currentMediaItemIndex && player.getMediaItemAt(it).mediaId == videoId
            } ?: return
        // O ExoPlayer troca inserindo e removendo, o que sortearia a faixa para outro lugar no aleatório.
        val playOrder = if (player.shuffleModeEnabled) shuffledPlayOrder(player.currentTimeline) else null
        player.replaceMediaItem(index, song.toMediaItem())
        playOrder?.let { service.localPlayer.shuffleOrder = DefaultShuffleOrder(it, System.currentTimeMillis()) }
        if (service.autoAddedMediaIds.remove(videoId)) service.autoAddedMediaIds.add(song.id)
        Timber.tag(TAG).i("Video %s becomes song %s", videoId, song.id)
    }

    private companion object {
        const val TAG = "MusicVideoSongSwapper"
        const val AHEAD = 3
        const val SEARCH_TIMEOUT_MS = 8_000L
    }
}

internal fun shuffledPlayOrder(timeline: Timeline): IntArray {
    val order = ArrayList<Int>(timeline.windowCount)
    var index = timeline.getFirstWindowIndex(true)
    while (index != C.INDEX_UNSET) {
        order += index
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
    }
    return order.toIntArray()
}
