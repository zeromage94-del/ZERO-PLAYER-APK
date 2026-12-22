package re.muwmix.yuma.playback.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.engine.flacCacheKey
import re.muwmix.yuma.playback.engine.flacStreamCacheKey
import re.muwmix.yuma.playback.resolvers.rejectLocalFirstFile

/**
 * A faixa do Qobuz de [mediaId] mudou: esquece o FLAC guardado da versão antiga e, se ela está tocando em
 * FLAC, recomeça já com a nova. O arquivo que o usuário baixou não é apagado, só deixa de ser usado agora.
 */
internal fun MusicService.reloadQobuzVersion(mediaId: String) {
    scope.launch {
        val isCurrent = player.currentMediaItem?.mediaId == mediaId
        val restart = isCurrent && currentPlaybackSource == PlaybackSource.FLAC
        val resume = player.playWhenReady
        val index = player.currentMediaItemIndex
        if (restart) player.stop()
        withContext(Dispatchers.IO) {
            rejectLocalFirstFile(mediaId)
            invalidateLosslessUrlCache(mediaId)
            listOf(flacStreamCacheKey(mediaId), flacCacheKey(mediaId)).forEach { key ->
                runCatching { playerCache.removeResource(key) }
                runCatching { downloadCache.removeResource(key) }
                contentLengthCache.remove(key)
            }
        }
        if (restart && player.currentMediaItem?.mediaId == mediaId) {
            player.seekTo(index, 0L)
            player.prepare()
            player.playWhenReady = resume
        }
    }
}
