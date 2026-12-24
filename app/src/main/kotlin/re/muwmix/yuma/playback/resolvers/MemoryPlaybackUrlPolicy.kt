package re.muwmix.yuma.playback.resolvers

import re.muwmix.yuma.playback.engine.*

import androidx.core.net.toUri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.constants.FlacStreamingQualityKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.PlaybackConstants
import re.muwmix.yuma.playback.engine.legacyDataKey
import re.muwmix.yuma.playback.engine.streamCacheKey
import re.muwmix.yuma.playback.engine.validateLegacyCacheKeyAcrossCaches
import re.muwmix.yuma.utils.AuthScopedCacheValue
import re.muwmix.yuma.utils.StreamUrlCache
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.get
import timber.log.Timber
import java.util.Locale

private val LOSSY_STREAM_CODECS = setOf("mp3", "m4a", "aac", "ogg", "opus")

internal fun isLossyStreamCodec(
    codec: String?,
    mimeType: String? = null,
): Boolean {
    val c = codec?.trim()?.lowercase(Locale.ROOT).orEmpty()
    if (c in LOSSY_STREAM_CODECS) return true
    val m = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return m.contains("mpeg") || m.contains("mp4") || m.contains("aac") || m.contains("ogg") || m.contains("opus")
}

internal fun mimeTypeForQobuzStream(codec: String?): String =
    when (codec?.trim()?.lowercase(Locale.ROOT)) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        else -> "audio/flac"
    }

internal fun resolveFlacKeyMetadataLength(
    targetKey: String,
    caches: List<Cache>,
): Long {
    for (cache in caches) {
        try {
            val length = cache.getContentMetadata(targetKey).get(ContentMetadata.KEY_CONTENT_LENGTH, -1L)
            if (length > 0L) return length
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("MemoryPlaybackUrlPolicy").w(e, "Failed to read content metadata for $targetKey")
        }
    }
    return 0L
}

internal fun resolvePreservedFlacContentLength(
    targetKey: String,
    existingLength: Long? = null,
    inMemoryLength: Long? = null,
    caches: List<Cache> = emptyList(),
): Long {
    if (existingLength != null && existingLength > 0L) {
        return existingLength
    }
    if (inMemoryLength != null && inMemoryLength > 0L) {
        return inMemoryLength
    }
    return resolveFlacKeyMetadataLength(targetKey, caches)
}

internal fun MusicService.resolveTargetDataKey(mediaId: String, source: PlaybackSource): String {
    val versioned = streamCacheKey(mediaId, source)
    val hasVersioned = runCatching {
        downloadCache.getCachedSpans(versioned).isNotEmpty() || playerCache.getCachedSpans(versioned).isNotEmpty()
    }.getOrDefault(false)
    if (hasVersioned) return versioned

    val legacy = legacyDataKey(mediaId, source)
    if (validateLegacyCacheKeyAcrossCaches(downloadCache, playerCache, legacy, source)) {
        return legacy
    }

    return versioned
}

/**
 * Chave onde gravar o streaming do YouTube. A chave antiga (`<id>`) guarda os bytes do download: só serve
 * se for o mesmo arquivo; outro formato ali se misturaria ao download.
 */
internal fun MusicService.resolveYtTargetDataKey(mediaId: String, contentLength: Long?): String {
    val versioned = ytStreamCacheKey(mediaId)
    val target = resolveTargetDataKey(mediaId, PlaybackSource.YT_MUSIC)
    if (target == versioned || contentLength == null || contentLength <= 0L) return target
    val recordedLength = resolveFlacKeyMetadataLength(target, listOf(downloadCache, playerCache))
    return if (recordedLength > 0L && recordedLength != contentLength) versioned else target
}

/** Origens lossless reais (Qobuz). Provedores lossless antigos de terceiros foram removidos. */
private val QobuzOrigins = setOf("qobuz", "qbdlx")

internal fun MusicService.buildResolvedFlacDataSpec(
    dataSpec: DataSpec,
    mediaId: String,
    streamUrl: StreamUrl,
    explicitKey: String? = null,
): DataSpec {
    val headers = mutableMapOf<String, String>()
    if (streamUrl.origin in QobuzOrigins) {
        headers["User-Agent"] =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }

    val targetKey = explicitKey ?: resolveTargetDataKey(mediaId, PlaybackSource.FLAC)
    val flacFormatId = formatIdForSource(mediaId, PlaybackSource.FLAC)
    val newIsLossy = isLossyStreamCodec(streamUrl.codec)
    val previousFormat = runCatching { database.getFormatById(flacFormatId) }.getOrNull()
    val previousWasLossy = previousFormat?.let { isLossyStreamCodec(it.codecs, it.mimeType) }
    val codecSwitched = previousWasLossy != null && previousWasLossy != newIsLossy
    if (codecSwitched) {
        Timber.tag("FLAC_PLAYBACK").i(
            "Codec switched for $mediaId (lossy=$previousWasLossy -> $newIsLossy); purging playerCache key $targetKey",
        )
        runCatching { playerCache.removeResource(targetKey) }
        contentLengthCache.remove(targetKey)
    }

    val inMemoryLength = if (codecSwitched) null else contentLengthCache[targetKey]
    val metadataLength = if (codecSwitched) 0L else resolveFlacKeyMetadataLength(targetKey, listOf(playerCache, downloadCache))
    val externalLength = inMemoryLength?.takeIf { it > 0L } ?: metadataLength

    if (externalLength > 0L) {
        contentLengthCache[targetKey] = externalLength
    }

    // A gravação do formato no banco não pode atrasar o início da reprodução: roda em segundo plano.
    scope.launch(Dispatchers.IO) {
        runCatching {
            database.transaction {
                val existing = getFormatById(flacFormatId)
                val existingIsLossy = existing?.let { isLossyStreamCodec(it.codecs, it.mimeType) }
                val preservedLength =
                    if (codecSwitched || (existingIsLossy != null && existingIsLossy != newIsLossy)) {
                        0L
                    } else {
                        resolvePreservedFlacContentLength(
                            targetKey = targetKey,
                            existingLength = existing?.contentLength,
                            inMemoryLength = externalLength,
                        )
                    }
                if (preservedLength > 0L) {
                    contentLengthCache[targetKey] = preservedLength
                }

                val resolvedMime = mimeTypeForQobuzStream(streamUrl.codec)
                val resolvedCodec = streamUrl.codec?.takeIf { it.isNotBlank() } ?: if (newIsLossy) "mp3" else "flac"
                val resolvedBitrate = (streamUrl.bitrateKbps ?: if (newIsLossy) 320 else 0) * 1000
                val flacFormat =
                    FormatEntity(
                        id = flacFormatId,
                        itag = 0,
                        mimeType = resolvedMime,
                        codecs = resolvedCodec,
                        bitrate = resolvedBitrate,
                        sampleRate = streamUrl.sampleRateHz,
                        contentLength = preservedLength,
                        loudnessDb = existing?.loudnessDb,
                        perceptualLoudnessDb = existing?.perceptualLoudnessDb,
                        playbackUrl = streamUrl.url,
                        bitsPerSample = if (newIsLossy) null else (streamUrl.bitsPerSample ?: existing?.bitsPerSample),
                    )
                upsert(flacFormat)
            }
        }.onFailure { e ->
            if (e is CancellationException) throw e
            Timber.tag("FlacPipeline").w(e, "Failed to persist FLAC format for $mediaId")
        }
    }

    return dataSpec.buildUpon()
        .setKey(targetKey)
        .setUri(streamUrl.url.toUri())
        .setHttpRequestHeaders(headers)
        .build()
}

internal fun MusicService.buildResolvedPlaybackDataSpec(
    dataSpec: DataSpec,
    mediaId: String,
    cached: AuthScopedCacheValue,
    knownContentLength: Long?,
    storedFormat: FormatEntity?,
    explicitKey: String? = null,
): DataSpec {
    scope.launch(Dispatchers.IO) { recoverSong(mediaId) }
    val targetKey = explicitKey ?: resolveTargetDataKey(mediaId, PlaybackSource.YT_MUSIC)
    val specWithKey = if (dataSpec.key != targetKey) dataSpec.buildUpon().setKey(targetKey).build() else dataSpec
    val resolvedDataSpec = specWithKey.withUri(cached.url.toUri())
    val length =
        resolveStreamChunkLength(
            requestedLength = dataSpec.length,
            position = dataSpec.position,
            knownContentLength = knownContentLength,
            chunkLength = PlaybackConstants.CHUNK_LENGTH,
            mimeType = storedFormat?.mimeType,
        )
    return length?.let { nonNullLength ->
        resolvedDataSpec.subrange(0L, nonNullLength)
    } ?: resolvedDataSpec
}

internal fun MusicService.resolveFromMemoryUrlPolicy(
    dataSpec: DataSpec,
    mediaId: String,
    authFingerprint: String,
    effectiveSource: PlaybackSource,
    knownContentLength: Long?,
    storedFormat: FormatEntity?,
): DataSpec? {
    // 1. Se streaming via Qobuz/Comunidade estiver ligado, confere apenas o cache em memória da fonte
    // primária na qualidade atual — nunca desvia para cache em memória do YouTube antes de tentar Qobuz/Comunidade.
    if (effectiveSource == PlaybackSource.FLAC) {
        val requestedQuality = dataStore.get(FlacStreamingQualityKey, FlacQuality.CD.name).toEnum(FlacQuality.CD)
        val cachedLossless = if (enableMemoryCache) {
            losslessUrlCache.get(formatIdForSource(mediaId, PlaybackSource.FLAC))
                ?.takeIf { cached ->
                    isLossyStreamCodec(cached.codec) == requestedQuality.isLossy
                }
        } else null

        if (cachedLossless != null) {
            Timber.tag("FLAC_PLAYBACK").d("Using cached Qobuz/Community URL for $mediaId (codec=${cachedLossless.codec})")
            return buildResolvedFlacDataSpec(dataSpec, mediaId, cachedLossless)
        }
        return null
    }

    val cachedPlayback = StreamUrlCache.getValidCachedStreamUrl(
        mediaId = mediaId,
        authFingerprint = authFingerprint,
        minimumRemainingMs = YTPlayerUtils.STREAM_URL_EXPIRY_SAFETY_MS,
    )

    if (cachedPlayback != null) {
        val dbFormat = storedFormat ?: database.getFormatById(formatIdForSource(mediaId, PlaybackSource.YT_MUSIC))
        val effectiveFormat = if (dbFormat != null && dbFormat.itag == cachedPlayback.itag) {
            dbFormat
        } else {
            null
        }
        val resolvedLength = effectiveFormat?.contentLength?.takeIf { it > 0L } ?: knownContentLength
        if (prepareCachedStreamFormat(playerCache, ytStreamCacheKey(mediaId), cachedPlayback.itag, resolvedLength)) {
            contentLengthCache.remove(ytStreamCacheKey(mediaId))
        }
        return buildResolvedPlaybackDataSpec(
            dataSpec = dataSpec,
            mediaId = mediaId,
            cached = cachedPlayback.toAuthScopedCacheValue(),
            knownContentLength = resolvedLength,
            storedFormat = effectiveFormat,
            explicitKey = resolveYtTargetDataKey(mediaId, resolvedLength),
        )
    }

    return null
}
