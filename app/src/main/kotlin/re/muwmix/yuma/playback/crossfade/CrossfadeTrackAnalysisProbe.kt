/*
 * Copyright (C) 2026 MuwMix <https://github.com/MuwMix> (YumaPlayer)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package re.muwmix.yuma.playback.crossfade

import re.muwmix.yuma.playback.engine.*
import kotlin.coroutines.cancellation.CancellationException

import re.muwmix.yuma.playback.PlaybackConstants

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.audiodsp.TrackAnalysisResult
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.playback.engine.flacCacheKey
import re.muwmix.yuma.playback.engine.flacStreamCacheKey
import re.muwmix.yuma.playback.engine.ytStreamCacheKey
import re.muwmix.yuma.playback.engine.streamCacheKey
import re.muwmix.yuma.playback.engine.legacyDataKey
import re.muwmix.yuma.playback.engine.validateLegacyCacheKey
import re.muwmix.yuma.playback.engine.validateLegacyCacheKeyAcrossCaches
import re.muwmix.yuma.playback.audio.isPlayerInitialized
import re.muwmix.yuma.playback.smart.TrackAnalyzer
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.isLocalMediaId
import timber.log.Timber

internal fun MusicService.kickOffUpcomingTrackAnalysis(currentIndex: Int) {
    if (!(automixEnabled || transitionMode == TransitionMode.CROSSMIX)) return
    upcomingAnalysisDebounceJob?.cancel()
    upcomingAnalysisDebounceJob = scope.launch {
        delay(2_500L)
        if (!isPlayerInitialized()) return@launch
        if (!(automixEnabled || transitionMode == TransitionMode.CROSSMIX)) return@launch
        val activeIndex = player.currentMediaItemIndex
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex !in 0 until player.mediaItemCount) return@launch
        if (player.repeatMode == Player.REPEAT_MODE_ONE || nextIndex == activeIndex) return@launch
        val nextMediaItem = runCatching { player.getMediaItemAt(nextIndex) }.getOrNull() ?: return@launch
        kickOffTrackAnalysis(nextMediaItem)
    }
}

internal fun isFullyCached(cache: Cache, key: String): Boolean = runCatching {
    val spans = cache.getCachedSpans(key)
    if (spans.isEmpty()) return@runCatching false
    val contentLength = cache.getContentMetadata(key).get(ContentMetadata.KEY_CONTENT_LENGTH, -1L)
    contentLength > 0L && cache.isCached(key, 0L, contentLength)
}.getOrDefault(false)

internal fun MusicService.isSourceFullyCached(mediaId: String, source: PlaybackSource): Boolean {
    if (mediaId.isBlank()) return false
    val versioned = streamCacheKey(mediaId, source)
    if (isFullyCached(downloadCache, versioned) || isFullyCached(playerCache, versioned)) return true

    val legacy = legacyDataKey(mediaId, source)
    return validateLegacyCacheKeyAcrossCaches(downloadCache, playerCache, legacy, source) &&
        (isFullyCached(downloadCache, legacy) || isFullyCached(playerCache, legacy))
}

internal fun MusicService.isTrackFullyCached(mediaId: String): Boolean =
    isSourceFullyCached(mediaId, PlaybackSource.FLAC) ||
        isSourceFullyCached(mediaId, PlaybackSource.YT_MUSIC)

internal fun MusicService.registerCacheListenerForKey(key: String) {
    if (key.isBlank()) return
    if (registeredCacheKeys.add(key)) {
        // Evita DiskRead na Main Thread (StrictMode) durante onMediaItemTransition.
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { downloadCache.addListener(key, automixCacheListener) }
        }
    }
}

internal fun MusicService.registerCacheListenersForMediaItem(mediaItem: MediaItem?) {
    if (mediaItem == null) return
    val mediaId = mediaItem.mediaId.ifBlank { mediaItem.metadata?.id.orEmpty() }
    if (mediaId.isBlank()) return
    registerCacheListenerForKey(ytStreamCacheKey(mediaId))
    registerCacheListenerForKey(flacStreamCacheKey(mediaId))
    registerCacheListenerForKey(mediaId)
    registerCacheListenerForKey(flacCacheKey(mediaId))
}

internal fun MusicService.checkTrackCacheReadiness(mediaItem: MediaItem?) {
    if (mediaItem == null || !(automixEnabled || transitionMode == TransitionMode.CROSSMIX)) return
    val mediaId = mediaItem.mediaId.ifBlank { mediaItem.metadata?.id.orEmpty() }
    if (mediaId.isBlank() || TrackAnalyzer.hasCached(mediaId)) return

    if (isTrackFullyCached(mediaId)) {
        kickOffTrackAnalysis(mediaItem)
    }
}

internal fun MusicService.recheckCacheReadinessForCurrentAndNext() {
    if (!isPlayerInitialized() || !(automixEnabled || transitionMode == TransitionMode.CROSSMIX)) return
    val currentItem = player.currentMediaItem
    registerCacheListenersForMediaItem(currentItem)
    checkTrackCacheReadiness(currentItem)

    val nextIndex = player.nextMediaItemIndex
    if (nextIndex != C.INDEX_UNSET &&
        nextIndex in 0 until player.mediaItemCount &&
        player.repeatMode != Player.REPEAT_MODE_ONE &&
        nextIndex != player.currentMediaItemIndex
    ) {
        val nextItem = runCatching { player.getMediaItemAt(nextIndex) }.getOrNull()
        registerCacheListenersForMediaItem(nextItem)
        checkTrackCacheReadiness(nextItem)
    }
}

internal fun MusicService.unregisterAllCacheListeners() {
    for (key in registeredCacheKeys) {
        runCatching { playerCache.removeListener(key, automixCacheListener) }
        runCatching { downloadCache.removeListener(key, automixCacheListener) }
    }
    registeredCacheKeys.clear()
}

internal fun MusicService.kickOffTrackAnalysis(mediaItem: MediaItem?) {
    if (mediaItem == null || !(automixEnabled || transitionMode == TransitionMode.CROSSMIX)) return
    val mediaId = mediaItem.mediaId.ifBlank { mediaItem.metadata?.id.orEmpty() }
    kickOffTrackAnalysis(mediaId, mediaItem)
}

internal fun MusicService.kickOffTrackAnalysis(mediaId: String, mediaItem: MediaItem? = null) {
    if (mediaId.isBlank() || !(automixEnabled || transitionMode == TransitionMode.CROSSMIX)) return
    if (SpotifyPlaceholders.isPlaceholder(mediaId)) return
    if (TrackAnalyzer.shouldThrottleKickOff(mediaId)) return

    val isMainThread = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
    val currentId =
        if (isMainThread) {
            runCatching { player.currentMediaItem?.mediaId }.getOrNull()
        } else {
            currentMediaMetadata.value?.id
        }
    val currentDurationMs =
        if (isMainThread && currentId == mediaId) {
            runCatching { player.duration }.getOrDefault(0L)
        } else {
            0L
        }
    val playlistDurations: Map<String, Double> = if (currentDurationMs > 0L) {
        emptyMap()
    } else if (isMainThread) {
        runCatching {
            buildMap {
                for (i in 0 until player.mediaItemCount) {
                    val item = player.getMediaItemAt(i)
                    val id = item.mediaId.ifBlank { item.metadata?.id.orEmpty() }
                    val seconds = item.metadata?.duration?.takeIf { it > 0 }?.toDouble()
                    if (id.isNotBlank() && seconds != null) put(id, seconds)
                }
            }
        }.getOrDefault(emptyMap())
    } else {
        queueMetadataSnapshot[mediaId]?.duration?.takeIf { it > 0 }?.let { mapOf(mediaId to it.toDouble()) }.orEmpty()
    }

    val service = this
    ioScope.launch {
        try {
            val cached = TrackAnalyzer.getOrFetchCached(mediaId)
            if (cached != null) {
                Timber.tag(PlaybackConstants.TAG).d("kickOffTrackAnalysis ready from cache/Room: mediaId=$mediaId bpm=${cached.bpm}")
                return@launch
            }

            var durationSeconds = mediaItem?.metadata?.duration?.takeIf { it > 0 }?.toDouble()
            if (durationSeconds == null || durationSeconds <= 0.0) {
                durationSeconds = if (currentId == mediaId && currentDurationMs > 0L) {
                    currentDurationMs / 1000.0
                } else {
                    playlistDurations[mediaId]
                }
            }

            if (mediaId.isLocalMediaId()) {
                val uri = mediaItem?.localConfiguration?.uri ?: mediaId.toUri()
                val scheme = uri.scheme?.lowercase()
                if (scheme == "content" || scheme == "file" || scheme == "android.resource") {
                    TrackAnalyzer.analyze(mediaId, service, uri, durationSeconds = durationSeconds)
                    return@launch
                }
            }

            if (mediaId.startsWith("/")) {
                val file = File(mediaId)
                if (file.exists() && file.canRead()) {
                    TrackAnalyzer.analyze(mediaId, file, durationSeconds = durationSeconds)
                    return@launch
                }
            }

            val directUri = mediaItem?.localConfiguration?.uri
            if (directUri != null) {
                val scheme = directUri.scheme?.lowercase()
                if (scheme == "content" || scheme == "file" || scheme == "android.resource") {
                    TrackAnalyzer.analyze(mediaId, service, directUri, durationSeconds = durationSeconds)
                    return@launch
                }
            }

            if (isTrackFullyCached(mediaId)) {
                Timber.tag(PlaybackConstants.TAG).d("kickOffTrackAnalysis start: fully cached track mediaId=$mediaId")
                analyzeCachedTrack(mediaId, durationSeconds = durationSeconds)
                return@launch
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(PlaybackConstants.TAG).v(e, "Background TrackAnalyzer failed for mediaId=$mediaId")
        }
    }
}

internal suspend fun MusicService.analyzeCachedTrack(
    mediaId: String,
    durationSeconds: Double? = null,
): TrackAnalysisResult? {
    if (mediaId.isBlank()) return null
    TrackAnalyzer.getCached(mediaId)?.let { return it }

    val (cache, key) = findAnalysisSource(mediaId, downloadCache, playerCache) ?: return null
    return TrackAnalyzer.analyze(mediaId, cache, key, durationSeconds = durationSeconds)
}

/**
 * De onde ler a faixa para analisá-la: o download, ou o que já foi tocado e está inteiro no cache do player.
 * Nada aqui baixa áudio: uma faixa incompleta nos dois caches devolve null.
 */
internal fun findAnalysisSource(mediaId: String, downloadCache: Cache, playerCache: Cache): Pair<Cache, String>? {
    for (cache in listOf(downloadCache, playerCache)) {
        listOf(flacStreamCacheKey(mediaId), ytStreamCacheKey(mediaId))
            .firstOrNull { isFullyCached(cache, it) }
            ?.let { return cache to it }
        listOf(flacCacheKey(mediaId) to PlaybackSource.FLAC, mediaId to PlaybackSource.YT_MUSIC)
            .firstOrNull { (key, source) -> validateLegacyCacheKey(cache, key, source) && isFullyCached(cache, key) }
            ?.let { (key, _) -> return cache to key }
    }
    return null
}
