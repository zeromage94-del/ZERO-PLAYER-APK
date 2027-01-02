/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.service

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlayerStreamClient
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.engine.ytStreamCacheKey
import re.muwmix.yuma.playback.resolvers.resolveFlacPlaybackDataSpec
import re.muwmix.yuma.playback.resolvers.shouldBypassFlac
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.isLocalMediaId
import timber.log.Timber

/**
 * O FLAC pode ter voltado (verificação do Monochrome concluída, fonte ligada ou trocada). Se a faixa atual caiu
 * para o YouTube por falta dele, procura de novo e só troca, na mesma posição, quando o FLAC foi encontrado.
 */
internal fun MusicService.upgradeCurrentTrackToFlac() {
    flacUpgradeJob?.cancel()
    flacUpgradeJob =
        scope.launch {
            val item = fallenBackItem() ?: return@launch
            val mediaId = item.mediaId
            val found =
                withContext(Dispatchers.IO) {
                    val streamId = SpotifyPlaceholders.streamIdFor(mediaId)
                    val playsFromDownload =
                        listOf(ytStreamCacheKey(streamId), streamId).any { isCompleteInDownloadCache(downloadCache, it) }
                    val metered = connectivityManager.isActiveNetworkMetered
                    val bypassFlac =
                        shouldBypassFlac(
                            lowData = isLowDataEnabled,
                            metered = metered,
                            carLightweightStreaming = isCarLightweightStreamingActive(),
                        )
                    !playsFromDownload && !bypassFlac &&
                        resolveFlacPlaybackDataSpec(
                            dataSpec = DataSpec.Builder().setUri(mediaId.toUri()).setKey(mediaId).setCustomData(item.metadata).build(),
                            mediaId = mediaId,
                            shouldBypassFlac = false,
                            currentSource = PlaybackSource.FLAC,
                            lowDataEnabled = isLowDataEnabled,
                            isMeteredConnection = metered,
                        ) != null
                }
            // A busca leva alguns segundos: a faixa pode ter mudado, ou já ter virado FLAC.
            if (!found || fallenBackItem()?.mediaId != mediaId) return@launch
            Timber.tag("FLAC_PLAYBACK").i("FLAC available again for $mediaId; switching in place")
            val index = player.currentMediaItemIndex
            val position = player.currentPosition.coerceAtLeast(0L)
            val resume = player.playWhenReady
            player.stop()
            player.seekTo(index, position)
            player.prepare()
            player.playWhenReady = resume
        }
}

/** A faixa atual, se ela toca pelo YouTube embora a fonte escolhida seja FLAC. */
private fun MusicService.fallenBackItem(): MediaItem? {
    if (!playerInitialized.value || isCrossfading) return null
    if (currentPlaybackSource != PlaybackSource.FLAC) return null
    if (preferredStreamClient == PlayerStreamClient.ARCHIVETUNE_EXTRACTOR) return null
    val item = player.currentMediaItem?.takeUnless { it.mediaId.isLocalMediaId() } ?: return null
    val sources = actualPlaybackSources.value
    val actual = sources[item.mediaId] ?: sources[SpotifyPlaceholders.streamIdFor(item.mediaId)]
    return item.takeIf { actual == PlaybackSource.YT_MUSIC }
}
