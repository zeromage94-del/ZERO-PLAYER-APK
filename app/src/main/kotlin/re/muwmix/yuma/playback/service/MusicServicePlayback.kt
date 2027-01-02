/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.service

import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import re.muwmix.yuma.MainActivity
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.constants.AutoSkipNextOnErrorKey
import re.muwmix.yuma.constants.CarLightweightStreamingKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlayerStreamClient
import re.muwmix.yuma.extensions.directorySizeBytes
import re.muwmix.yuma.extensions.findNextMediaItemById
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.crossfade.cancelCrossfade
import re.muwmix.yuma.playback.crossfade.isTrackFullyCached
import re.muwmix.yuma.playback.engine.LEGACY_FLAC_CACHE_KEY_PREFIX
import re.muwmix.yuma.playback.engine.STREAM_V2_FLAC_PREFIX
import re.muwmix.yuma.playback.engine.UnreadableDownloads
import re.muwmix.yuma.playback.engine.extractMediaIdFromCacheKey
import re.muwmix.yuma.playback.engine.flacCacheKey
import re.muwmix.yuma.playback.engine.flacStreamCacheKey
import re.muwmix.yuma.playback.engine.shouldBypassYouTubeResolver
import re.muwmix.yuma.playback.engine.streamCacheKey
import re.muwmix.yuma.playback.engine.validateLegacyCacheKeyAcrossCaches
import re.muwmix.yuma.playback.engine.ytStreamCacheKey
import re.muwmix.yuma.playback.recovery.PlaybackRecoveryEngine
import re.muwmix.yuma.playback.resolvers.downloadedYouTubeIdFor
import re.muwmix.yuma.playback.resolvers.effectiveSource
import re.muwmix.yuma.playback.resolvers.formatForSource
import re.muwmix.yuma.playback.resolvers.getOrResolveContentLength
import re.muwmix.yuma.playback.resolvers.isKeyFullyCached
import re.muwmix.yuma.playback.resolvers.persistPlaybackFormat
import re.muwmix.yuma.playback.resolvers.probeDiskCacheShortCircuit
import re.muwmix.yuma.playback.resolvers.forgetMissingLocalFirstFile
import re.muwmix.yuma.playback.resolvers.rejectLocalFirstFile
import re.muwmix.yuma.playback.resolvers.resolveArchiveTuneExtractorDataSpec
import re.muwmix.yuma.playback.resolvers.resolveFlacPlaybackDataSpec
import re.muwmix.yuma.playback.resolvers.resolveFromMemoryUrlPolicy
import re.muwmix.yuma.playback.resolvers.resolveLocalFirstDataSpec
import re.muwmix.yuma.playback.resolvers.resolveYtPlaybackResponse
import re.muwmix.yuma.playback.resolvers.shouldBypassFlac
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.storage.StorageFolderKind
import re.muwmix.yuma.storage.StorageLocationRepository
import re.muwmix.yuma.ui.screens.login.buildLoginRoute
import re.muwmix.yuma.utils.AuthScopedCacheValue
import re.muwmix.yuma.utils.StreamUrlCache
import re.muwmix.yuma.utils.get
import timber.log.Timber
import java.io.IOException
import java.io.InterruptedIOException

internal fun MusicService.isCarLightweightStreamingActive(): Boolean =
    CarMode.isOpen.value && dataStore.get(CarLightweightStreamingKey, true)

internal fun isCompleteInDownloadCache(
    cache: Cache,
    key: String,
): Boolean {
    val contentLength = androidx.media3.datasource.cache.ContentMetadata.getContentLength(cache.getContentMetadata(key))
    return contentLength > 0L && cache.isCached(key, 0L, contentLength)
}

/**
 * O player reabre a mesma faixa no meio do arquivo (ao pular para outro ponto, por exemplo). Se ela começou
 * pelo YouTube, continua por ele: procurar o FLAC de novo pararia a música, e os bytes seriam de outro arquivo.
 */
private fun MusicService.continuesYouTubeStream(
    dataSpec: DataSpec,
    mediaId: String,
): Boolean = dataSpec.position > 0L && actualPlaybackSources.value[mediaId] == PlaybackSource.YT_MUSIC

internal fun MusicService.resolvePlaybackDataSpec(
    dataSpec: DataSpec,
    allowCacheShortCircuit: Boolean,
    allowLocalFile: Boolean = true,
    skipPrimaryFlac: Boolean = false,
): DataSpec {
    if (dataSpec.uri.shouldBypassYouTubeResolver()) {
        val scheme = dataSpec.uri.scheme?.lowercase(java.util.Locale.US)
        if (scheme == "content" || scheme == "file") {
            val localId = extractMediaIdFromCacheKey(dataSpec.key ?: dataSpec.uri.toString())
            setActualPlaybackSource(localId, PlaybackSource.FLAC)
        }
        return dataSpec
    }
    val mediaId = extractMediaIdFromCacheKey(dataSpec.key ?: return dataSpec)
    // Antes do par no YouTube e dos caches: o arquivo baixado toca sem rede e em qualquer fonte selecionada.
    if (allowLocalFile) {
        resolveLocalFirstDataSpec(dataSpec, mediaId)?.let { localDataSpec ->
            setActualPlaybackSource(mediaId, PlaybackSource.FLAC)
            return localDataSpec
        }
        val isExplicitYoutubeDownload =
            allowCacheShortCircuit && (
                isCompleteInDownloadCache(downloadCache, ytStreamCacheKey(mediaId)) ||
                    isCompleteInDownloadCache(downloadCache, mediaId)
            )
        if (isExplicitYoutubeDownload) {
            // Faixa explicitamente baixada no downloadCache do YouTube (ex.: fallback ou download offline):
            // toca direto do disco em 0 ms sem disparar requisições online ao Qobuz/Monochrome/Comunidade.
            probeDiskCacheShortCircuit(
                dataSpec = dataSpec,
                mediaId = mediaId,
                currentSource = PlaybackSource.YT_MUSIC,
                storedFormat = null,
                allowCacheShortCircuit = true,
            )?.let { offlineYtSpec ->
                setActualPlaybackSource(mediaId, PlaybackSource.YT_MUSIC)
                Timber.tag("PlaybackTiming").i("[$mediaId] Offline YouTube download hit (0 ms network)")
                return offlineYtSpec
            }
        }
        val canUseYouTubeDownload =
            allowCacheShortCircuit &&
                (
                    currentPlaybackSource == PlaybackSource.YT_MUSIC ||
                        isCarLightweightStreamingActive() ||
                        connectivityManager.activeNetwork == null ||
                        re.muwmix.yuma.download.DownloadFallbackGuard.hasFallbackBadge(mediaId, this)
                )
        if (canUseYouTubeDownload) {
            downloadedYouTubeIdFor(dataSpec, mediaId)?.let { youtubeId ->
                Timber.tag("PlaybackTiming").i("[$mediaId] already downloaded as $youtubeId")
                return resolvePlaybackDataSpec(
                    dataSpec = dataSpec.buildUpon().setUri(youtubeId).setKey(youtubeId).build(),
                    allowCacheShortCircuit = true,
                    allowLocalFile = false,
                )
            }
        }
    }
    if (SpotifyPlaceholders.isPlaceholder(mediaId)) {
        // Garante que metadados da fila (ex.: Tocadas recentemente após reiniciar o app) estejam
        // registrados antes de resolver o placeholder do Spotify.
        if (SpotifyPlaceholders.metadataFor(mediaId) == null) {
            val snapshotMeta = (dataSpec.customData as? re.muwmix.yuma.models.MediaMetadata) ?: queueMetadataSnapshot[mediaId]
            if (snapshotMeta != null) {
                SpotifyPlaceholders.register(listOf(snapshotMeta))
            }
        }
        // Quando a fonte primária de streaming é Qobuz / Comunidade (MP3 320 kbps ou FLAC),
        // tenta resolver direto pelos metadados/ISRC do Spotify ANTES de buscar no YouTube Music
        // (YouTube fica estritamente como fallback final caso a faixa não exista no catálogo).
        val isMeteredSpotify = connectivityManager.isActiveNetworkMetered
        val carLightweightSpotify = isCarLightweightStreamingActive()
        val bypassPrimarySpotify =
            shouldBypassFlac(
                lowData = isLowDataEnabled,
                metered = isMeteredSpotify,
                carLightweightStreaming = carLightweightSpotify,
            )
        var triedPrimarySpotifyDirect = false
        if (
            !skipPrimaryFlac &&
            !continuesYouTubeStream(dataSpec, SpotifyPlaceholders.streamIdFor(mediaId)) &&
            currentPlaybackSource == PlaybackSource.FLAC &&
            preferredStreamClient != PlayerStreamClient.ARCHIVETUNE_EXTRACTOR &&
            !bypassPrimarySpotify
        ) {
            triedPrimarySpotifyDirect = true
            val authFp = YouTube.currentPlaybackAuthState().fingerprint
            resolveFromMemoryUrlPolicy(
                dataSpec = dataSpec,
                mediaId = mediaId,
                authFingerprint = authFp,
                effectiveSource = PlaybackSource.FLAC,
                knownContentLength = null,
                storedFormat = null,
            )?.let { cachedDirect ->
                setActualPlaybackSource(mediaId, PlaybackSource.FLAC)
                return cachedDirect
            }
            probeDiskCacheShortCircuit(
                dataSpec = dataSpec,
                mediaId = mediaId,
                currentSource = PlaybackSource.FLAC,
                storedFormat = null,
                allowCacheShortCircuit = allowCacheShortCircuit,
            )?.let { diskDirect ->
                setActualPlaybackSource(mediaId, PlaybackSource.FLAC)
                return diskDirect
            }
            resolveFlacPlaybackDataSpec(
                dataSpec = dataSpec,
                mediaId = mediaId,
                shouldBypassFlac = false,
                currentSource = PlaybackSource.FLAC,
                lowDataEnabled = isLowDataEnabled,
                isMeteredConnection = isMeteredSpotify,
            )?.let { directSpec ->
                Timber.tag("PlaybackTiming").i("[$mediaId] Spotify direct hit via Qobuz/Community (no YouTube search)")
                setActualPlaybackSource(mediaId, PlaybackSource.FLAC)
                return directSpec
            }
        }
        val resolvedMetadata =
            try {
                SpotifyPlaceholders.resolveBlocking(mediaId, database, force = true)
            } catch (e: InterruptedException) {
                throw InterruptedIOException("Placeholder match cancelled").apply { initCause(e) }
            } catch (e: CancellationException) {
                throw InterruptedIOException("Placeholder match cancelled").apply { initCause(e) }
            } catch (e: IOException) {
                if (isNetworkConnected.value) {
                    SpotifyPlaceholders.markUnmatched(mediaId)
                }
                // Antes de falhar por erro de rede no YouTube, tenta tocar direto via Qobuz/Comunidade
                // caso ainda não tenhamos tentado acima.
                if (!triedPrimarySpotifyDirect) {
                    resolveFlacPlaybackDataSpec(
                        dataSpec = dataSpec,
                        mediaId = mediaId,
                        shouldBypassFlac = false,
                        currentSource = PlaybackSource.FLAC,
                        lowDataEnabled = false,
                        isMeteredConnection = false,
                    )?.let { flacDataSpec ->
                        setActualPlaybackSource(mediaId, PlaybackSource.FLAC)
                        return flacDataSpec
                    }
                }
                throw PlaybackException(
                    "Network error resolving $mediaId",
                    e,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                )
            } ?: run {
                // Sem match no YouTube Music (ex.: remixes/Main Mix de playlists Spotify): tenta tocar
                // direto via Qobuz / Comunidade antes de exibir erro ao usuário.
                if (!triedPrimarySpotifyDirect) {
                    resolveFlacPlaybackDataSpec(
                        dataSpec = dataSpec,
                        mediaId = mediaId,
                        shouldBypassFlac = false,
                        currentSource = PlaybackSource.FLAC,
                        lowDataEnabled = false,
                        isMeteredConnection = false,
                    )?.let { flacDataSpec ->
                        Timber.tag("PlaybackTiming").i("[$mediaId] No YouTube match; served directly via Qobuz/Community")
                        setActualPlaybackSource(mediaId, PlaybackSource.FLAC)
                        return flacDataSpec
                    }
                }
                SpotifyPlaceholders.markUnmatched(mediaId)
                throw PlaybackException(
                    "No YouTube match for $mediaId",
                    null,
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
                )
            }
        val youtubeId = resolvedMetadata.id
        // Preserva metadados resolvidos no snapshot para o FLAC_PLAYBACK encontrar título/artista/ISRC sem reler a fila.
        queueMetadataSnapshot[youtubeId] = resolvedMetadata
        return resolvePlaybackDataSpec(
            dataSpec = dataSpec.buildUpon().setUri(youtubeId).setKey(youtubeId).build(),
            allowCacheShortCircuit = allowCacheShortCircuit,
            allowLocalFile = allowLocalFile,
            skipPrimaryFlac = triedPrimarySpotifyDirect,
        )
    }
    val startTime = android.os.SystemClock.elapsedRealtime()

    Timber.tag("PlaybackTiming").i("[$mediaId] START resolvePlaybackDataSpec (allowCache=$allowCacheShortCircuit)")

    val authFingerprint = YouTube.currentPlaybackAuthState().fingerprint
    val currentSource =
        if (continuesYouTubeStream(dataSpec, mediaId)) PlaybackSource.YT_MUSIC else currentPlaybackSource

    val memProbeStart = android.os.SystemClock.elapsedRealtime()
    val memoryUrl = resolveFromMemoryUrlPolicy(
        dataSpec = dataSpec,
        mediaId = mediaId,
        authFingerprint = authFingerprint,
        effectiveSource = currentSource,
        knownContentLength = null,
        storedFormat = null,
    )
    val memProbeDuration = android.os.SystemClock.elapsedRealtime() - memProbeStart

    if (memoryUrl != null) {
        val actual = when {
            memoryUrl.key?.startsWith(STREAM_V2_FLAC_PREFIX) == true || memoryUrl.key?.startsWith(LEGACY_FLAC_CACHE_KEY_PREFIX) == true -> PlaybackSource.FLAC
            else -> PlaybackSource.YT_MUSIC
        }
        setActualPlaybackSource(mediaId, actual)
        Timber.tag("PlaybackTiming").i(
            "[$mediaId] MEMORY URL HIT! Resolved in ${memProbeDuration}ms (Total: ${android.os.SystemClock.elapsedRealtime() - startTime}ms)"
        )
        return memoryUrl
    } else {
        Timber.tag("PlaybackTiming").d("[$mediaId] MEMORY URL MISS (checked in ${memProbeDuration}ms)")
    }

    val cacheProbeStart = android.os.SystemClock.elapsedRealtime()
    val diskShortCircuit = probeDiskCacheShortCircuit(
        dataSpec = dataSpec,
        mediaId = mediaId,
        currentSource = currentSource,
        storedFormat = null,
        allowCacheShortCircuit = allowCacheShortCircuit,
    )
    val cacheProbeDuration = android.os.SystemClock.elapsedRealtime() - cacheProbeStart

    if (diskShortCircuit != null) {
        val actual = when {
            diskShortCircuit.key?.startsWith(STREAM_V2_FLAC_PREFIX) == true || diskShortCircuit.key?.startsWith(LEGACY_FLAC_CACHE_KEY_PREFIX) == true -> PlaybackSource.FLAC
            else -> PlaybackSource.YT_MUSIC
        }
        setActualPlaybackSource(mediaId, actual)
        Timber.tag("PlaybackTiming").i(
            "[$mediaId] DISK CACHE HIT! Short-circuit in ${cacheProbeDuration}ms (Total: ${android.os.SystemClock.elapsedRealtime() - startTime}ms)"
        )
        return diskShortCircuit
    } else {
        Timber.tag("PlaybackTiming").d("[$mediaId] DISK CACHE MISS (checked in ${cacheProbeDuration}ms)")
    }

    if (preferredStreamClient == PlayerStreamClient.ARCHIVETUNE_EXTRACTOR && re.muwmix.yuma.BuildConfig.EXTRACTOR_BEARER.isNotBlank()) {
        setActualPlaybackSource(mediaId, PlaybackSource.YT_MUSIC)
        val res = resolveArchiveTuneExtractorDataSpec(dataSpec = dataSpec, mediaId = mediaId)
        Timber.tag("PlaybackTiming").i("[$mediaId] EXTRACTOR RESOLVE in ${android.os.SystemClock.elapsedRealtime() - startTime}ms")
        return res
    }

    val isMeteredConnection = connectivityManager.isActiveNetworkMetered
    val lowDataEnabled = isLowDataEnabled
    val carLightweightStreaming = isCarLightweightStreamingActive()
    val shouldBypassFlac =
        shouldBypassFlac(
            lowData = lowDataEnabled,
            metered = isMeteredConnection,
            carLightweightStreaming = carLightweightStreaming,
        )
    val effectiveSource = if (currentSource == PlaybackSource.YT_MUSIC) {
        PlaybackSource.YT_MUSIC
    } else {
        val isFlacFullyCached = isKeyFullyCached(flacStreamCacheKey(mediaId), mediaId) ||
                (validateLegacyCacheKeyAcrossCaches(downloadCache, playerCache, flacCacheKey(mediaId), PlaybackSource.FLAC) &&
                        isKeyFullyCached(flacCacheKey(mediaId), mediaId))
        effectiveSource(source = currentSource, shouldBypassFlac = shouldBypassFlac && !isFlacFullyCached)
    }

    if (audioNormalizationEnabled && !audioNormalizationFactorCache.containsKey(mediaId)) {
        scope.launch(Dispatchers.IO) {
            database.formatForSource(mediaId, effectiveSource).firstOrNull()?.let {
                audioNormalizationFactorCache[mediaId] = calculateAudioNormalizationFactor(it, normalizeAudio = audioNormalizationEnabled)
            }
        }
    }

    val primaryVersionedKey = streamCacheKey(mediaId, effectiveSource)
    val knownContentLength = getOrResolveContentLength(targetKey = primaryVersionedKey, mediaId = mediaId, storedFormat = null)

    if (effectiveSource == PlaybackSource.FLAC && !skipPrimaryFlac) {
        val flacStart = android.os.SystemClock.elapsedRealtime()
        val flacDataSpec = resolveFlacPlaybackDataSpec(
            dataSpec = dataSpec,
            mediaId = mediaId,
            shouldBypassFlac = shouldBypassFlac,
            currentSource = currentSource,
            lowDataEnabled = lowDataEnabled,
            isMeteredConnection = isMeteredConnection,
        )
        if (flacDataSpec != null) {
            setActualPlaybackSource(mediaId, PlaybackSource.FLAC)
            Timber.tag("PlaybackTiming").i(
                "[$mediaId] FLAC HIT! Resolved in ${android.os.SystemClock.elapsedRealtime() - flacStart}ms (Total: ${android.os.SystemClock.elapsedRealtime() - startTime}ms)"
            )
            return flacDataSpec
        }
    }

    setActualPlaybackSource(mediaId, PlaybackSource.YT_MUSIC)

    // No fallback final para YouTube Music (quando Qobuz/Comunidade não tem a faixa ou está em economia de dados),
    // reaproveita eventual URL em cache do YouTube antes de disparar uma nova chamada ao InnerTube.
    if (currentSource == PlaybackSource.FLAC) {
        resolveFromMemoryUrlPolicy(
            dataSpec = dataSpec,
            mediaId = mediaId,
            authFingerprint = authFingerprint,
            effectiveSource = PlaybackSource.YT_MUSIC,
            knownContentLength = knownContentLength,
            storedFormat = null,
        )?.let { cachedYtFallback ->
            Timber.tag("PlaybackTiming").i(
                "[$mediaId] YT FALLBACK MEMORY HIT in ${android.os.SystemClock.elapsedRealtime() - startTime}ms"
            )
            return cachedYtFallback
        }
    }

    val ytResolveStart = android.os.SystemClock.elapsedRealtime()
    val playbackData = resolveYtPlaybackResponse(
        mediaId = mediaId,
        shouldBypassFlac = shouldBypassFlac,
        isMeteredConnection = isMeteredConnection,
        carLightweightStreaming = carLightweightStreaming,
    )
    Timber.tag("PlaybackTiming").i(
        "[$mediaId] YT RESOLVE COMPLETED in ${android.os.SystemClock.elapsedRealtime() - ytResolveStart}ms (Total: ${android.os.SystemClock.elapsedRealtime() - startTime}ms)"
    )

    val networkCacheKey = "${mediaId}_${PlaybackSource.YT_MUSIC.name}"
    val persisted = persistPlaybackFormat(
        dataSpec = dataSpec,
        mediaId = mediaId,
        networkCacheKey = networkCacheKey,
        knownContentLength = knownContentLength,
        playbackData = playbackData,
    )
    val totalTime = android.os.SystemClock.elapsedRealtime() - startTime
    Timber.tag("PlaybackTiming").i("[$mediaId] FULL RESOLVE COMPLETED in ${totalTime}ms")
    return persisted
}

internal fun MusicService.createPlaybackRecoveryEngine(): PlaybackRecoveryEngine =
    PlaybackRecoveryEngine(
        scope = scope,
        playerActions = object : PlaybackRecoveryEngine.PlayerActions {
            override val currentMediaItem: MediaItem? get() = player.currentMediaItem
            override val currentMediaItemIndex: Int get() = player.currentMediaItemIndex
            override val currentPosition: Long get() = player.currentPosition
            override val playWhenReady: Boolean get() = player.playWhenReady
            override val playbackState: Int get() = player.playbackState
            override val isPlaying: Boolean get() = player.isPlaying
            override val playbackSuppressionReason: Int get() = player.playbackSuppressionReason
            override val nextMediaItemIndex: Int get() = player.nextMediaItemIndex
            override val mediaItemCount: Int get() = player.mediaItemCount
            override fun findNextMediaItemById(mediaId: String): MediaItem? = player.findNextMediaItemById(mediaId)
            override fun prepare() = player.prepare()
            override fun play() = player.play()
            override fun pause() = player.pause()
            override fun stop() = player.stop()
            override fun seekTo(mediaItemIndex: Int, positionMs: Long) = player.seekTo(mediaItemIndex, positionMs)
            override fun seekTo(positionMs: Long) = player.seekTo(positionMs)
            override fun evictMediaConnectionPools() = this@createPlaybackRecoveryEngine.evictMediaConnectionPools()
            override val isCrossfading: Boolean get() = this@createPlaybackRecoveryEngine.isCrossfading
            override fun cancelCrossfade(resetVolume: Boolean, resetPauseAtEnd: Boolean) =
                this@createPlaybackRecoveryEngine.cancelCrossfade(resetVolume, resetPauseAtEnd)
            override fun registerRetryAttempt(mediaId: String): Boolean =
                playbackStreamRecoveryTracker.registerRetryAttempt(mediaId)
            override fun registerRefusedStreamRetry(mediaId: String): Boolean =
                playbackStreamRecoveryTracker.registerRefusedStreamRetry(mediaId)
            override fun shouldAutoSkipOnError(): Boolean =
                dataStore.get(AutoSkipNextOnErrorKey, false)
        },
        cacheOps = object : PlaybackRecoveryEngine.CacheOps {
            override val playerCache: Cache get() = this@createPlaybackRecoveryEngine.playerCache
            override val downloadCache: Cache get() = this@createPlaybackRecoveryEngine.downloadCache
            override fun isTrackFullyCached(mediaId: String): Boolean = this@createPlaybackRecoveryEngine.isTrackFullyCached(mediaId)
            override fun invalidatePlaybackUrlCache(mediaId: String) = this@createPlaybackRecoveryEngine.invalidatePlaybackUrlCache(mediaId)
            override fun invalidateLosslessUrlCache(mediaId: String) = this@createPlaybackRecoveryEngine.invalidateLosslessUrlCache(mediaId)
            override fun handleStreamFailureRecovery(mediaId: String) {
                val source = actualPlaybackSources.value[mediaId] ?: currentPlaybackSource
                when (source) {
                    PlaybackSource.FLAC -> {
                        rejectLocalFirstFile(mediaId)
                        invalidateLosslessUrlCache(mediaId)
                        val v2Key = flacStreamCacheKey(mediaId)
                        val legacyKey = flacCacheKey(mediaId)
                        runCatching { playerCache.removeResource(v2Key) }
                        runCatching { playerCache.removeResource(legacyKey) }
                        runCatching { downloadCache.removeResource(v2Key) }
                        runCatching { downloadCache.removeResource(legacyKey) }
                    }
                    PlaybackSource.YT_MUSIC -> {
                        invalidatePlaybackUrlCache(mediaId)
                        removeExtractorPlaybackUrl(mediaId)
                        val v2Key = ytStreamCacheKey(mediaId)
                        runCatching { playerCache.removeResource(v2Key) }
                        runCatching { playerCache.removeResource(mediaId) }
                        val hasKnownLength = runCatching {
                            downloadCache.getContentMetadata(v2Key).get(androidx.media3.datasource.cache.ContentMetadata.KEY_CONTENT_LENGTH, -1L) > 0L
                        }.getOrDefault(false)
                        if (hasKnownLength && !isKeyFullyCached(v2Key, mediaId)) {
                            runCatching { downloadCache.removeResource(v2Key) }
                        }
                        // Tamanho do arquivo descartado: o próximo formato seria cortado por ele.
                        contentLengthCache.remove(v2Key)
                        contentLengthCache.remove(mediaId)
                    }
                }
            }
            override fun onLocalFileMissing(mediaId: String) = forgetMissingLocalFirstFile(mediaId)
            override fun handleCacheCorruptionRecovery(mediaId: String) {
                handleStreamFailureRecovery(mediaId)
                // O download permanente não é apagado aqui; com rede, a nova tentativa toca por streaming.
                if (isNetworkConnected.value) UnreadableDownloads.add(mediaId)
            }
            override fun removeExtractorPlaybackUrl(mediaId: String) {
                extractorPlaybackUrlCache.remove(mediaId)
            }
            override fun getCachedFailedPlaybackUrl(mediaId: String, failedUrl: String): AuthScopedCacheValue? {
                return StreamUrlCache.getCachedStreamUrl(mediaId)?.takeIf { it.url == failedUrl }?.toAuthScopedCacheValue()
            }
            override fun getCachedExtractorFailedPlaybackUrl(mediaId: String, failedUrl: String): AuthScopedCacheValue? {
                return extractorPlaybackUrlCache[mediaId]?.takeIf { it.url == failedUrl }
            }
            override fun getPlayerCacheDirectorySizeBytes(): Long {
                val cacheDir = StorageLocationRepository.cacheDirectory(this@createPlaybackRecoveryEngine, StorageFolderKind.SONG_CACHE)
                return cacheDir.directorySizeBytes()
            }
        },
        networkState = { isNetworkConnected.value },
        loginPrompt = object : PlaybackRecoveryEngine.LoginPrompt {
            override fun isAppInForeground(): Boolean = this@createPlaybackRecoveryEngine.isAppInForeground()
            override fun openLogin(mediaId: String, targetUrl: String) {
                val intent =
                    Intent(this@createPlaybackRecoveryEngine, MainActivity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        putExtra("navigate_to", buildLoginRoute(targetUrl))
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                runCatching {
                    startActivity(intent)
                }.onFailure {
                    Timber.e(it, "Failed to open login recovery for %s", mediaId)
                }
            }
        },
        databaseProvider = { database },
    )
