package re.muwmix.yuma.playback.service

import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import kotlinx.coroutines.launch
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.queue.shuffledPlayOrder
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.LikeSourceResolver

/**
 * A versão do YouTube da faixa [spotifyId] mudou: troca a faixa onde ela já está na fila. A que toca agora recomeça
 * na versão nova. Com [song] null (voltou para o automático) a fila fica como está; a busca vale na próxima vez.
 */
internal fun MusicService.replaceSpotifyVersion(
    spotifyId: String,
    previousId: String?,
    song: SongItem?,
) {
    if (song == null) return
    scope.launch {
        val chosen = song.toMediaMetadata()
        val indices =
            (0 until player.mediaItemCount).filter { index ->
                val media = player.getMediaItemAt(index).metadata ?: return@filter false
                media.id != song.id && (media.spotifyId() == spotifyId || media.id == previousId)
            }
        for (index in indices) {
            // A próxima faixa já está preparada para o crossfade: trocar agora cortaria a passagem.
            if (secondaryCrossfadeTarget?.mediaId == player.getMediaItemAt(index).mediaId) continue
            val old = player.getMediaItemAt(index).metadata ?: continue
            val item =
                chosen
                    .copy(thumbnailUrl = old.thumbnailUrl ?: chosen.thumbnailUrl, spotifyTrackId = spotifyId)
                    .toMediaItem()
            val isCurrent = index == player.currentMediaItemIndex
            val playOrder = if (player.shuffleModeEnabled) shuffledPlayOrder(player.currentTimeline) else null
            player.replaceMediaItem(index, item)
            playOrder?.let { localPlayer.shuffleOrder = DefaultShuffleOrder(it, System.currentTimeMillis()) }
            if (isCurrent) player.seekTo(index, 0L)
        }
    }
}

private fun MediaMetadata.spotifyId(): String? =
    LikeSourceResolver.extractCleanSpotifyId(spotifyTrackId ?: id.takeIf(SpotifyPlaceholders::isPlaceholder))
