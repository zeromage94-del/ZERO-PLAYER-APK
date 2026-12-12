package moe.rukamori.archivetune.playback.engine

import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.playback.service.resolvePlaybackDataSpec

import android.media.MediaCodecList
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import moe.rukamori.archivetune.playback.engine.ResolvedUrlRoutingDataSource
import moe.rukamori.archivetune.playback.engine.SchemeRoutingDataSource
import moe.rukamori.archivetune.utils.isLowDataModeActive
import java.util.Locale

internal fun MusicService.createPlayerCacheDataSourceFactory(cacheWriteEnabled: Boolean): CacheDataSource.Factory =
    CacheDataSource
        .Factory()
        .setCache(playerCache)
        .setUpstreamDataSourceFactory(createResolvedUpstreamDataSourceFactory())
        .apply {
            if (!cacheWriteEnabled) {
                setCacheWriteDataSinkFactory(null)
            }
        }.setFlags(FLAG_IGNORE_CACHE_ON_ERROR)

internal fun MusicService.createCacheDataSource(): CacheDataSource.Factory =
    CacheDataSource
        .Factory()
        .setCache(downloadCache)
        .setUpstreamDataSourceFactory(
            DataSource.Factory {
                createPlayerCacheDataSourceFactory(
                    cacheWriteEnabled = !applicationContext.isLowDataModeActive(),
                ).createDataSource()
            },
        ).setCacheWriteDataSinkFactory(null)
        .setFlags(FLAG_IGNORE_CACHE_ON_ERROR)

internal fun MusicService.createDataSourceFactory(): DataSource.Factory {
    val directFactory = createResolvedUpstreamDataSourceFactory()
    val cachedFactory =
        ResolvingDataSource.Factory(localFileAwareFactory(createCacheDataSource(), directFactory)) { dataSpec ->
            resolvePlaybackDataSpec(
                dataSpec = dataSpec,
                allowCacheShortCircuit = true,
            )
        }

    return localFileAwareFactory(cachedFactory, directFactory)
}

/**
 * O resolver pode trocar o ID da faixa por um arquivo do aparelho (Local-First) mantendo a chave de cache.
 * Esse arquivo não passa pelo cache: sob a mesma chave estão os bytes do YouTube, que tocariam no lugar dele.
 */
internal fun localFileAwareFactory(
    cachedFactory: DataSource.Factory,
    directFactory: DataSource.Factory,
): DataSource.Factory =
    DataSource.Factory {
        SchemeRoutingDataSource(
            cachedFactory = cachedFactory,
            directFactory = directFactory,
        )
    }

internal fun MusicService.createResolvedUpstreamDataSourceFactory(): DataSource.Factory {
    val youtubeMediaFactory =
        DefaultDataSource.Factory(
            applicationContext,
            ChunkedDataSource.Factory(
                upstream = OkHttpDataSource.Factory(mediaOkHttpClient),
                chunkBytes = STREAM_CHUNK_BYTES,
            ),
        )
    val extractorMediaFactory =
        DefaultDataSource.Factory(
            applicationContext,
            OkHttpDataSource.Factory(extractorMediaOkHttpClient),
        )
    val routingFactory =
        DataSource.Factory {
            ResolvedUrlRoutingDataSource(
                defaultFactory = youtubeMediaFactory,
                extractorFactory = extractorMediaFactory,
                shouldUseExtractorFactory = ::isExtractorPlaybackUri,
            )
        }

    return ResolvingDataSource.Factory(routingFactory) { dataSpec ->
        resolvePlaybackDataSpec(
            dataSpec = dataSpec,
            allowCacheShortCircuit = false,
        )
    }
}

internal fun MusicService.createMediaSourceFactory() =
    DefaultMediaSourceFactory(
        createDataSourceFactory(),
        DefaultExtractorsFactory(),
    )

internal fun MusicService.resolveMediaItemForCast(mediaItem: MediaItem): MediaItem {
    val uri = mediaItem.localConfiguration?.uri ?: return mediaItem
    if (uri.shouldBypassYouTubeResolver()) return mediaItem
    val dataSpec =
        DataSpec
            .Builder()
            .setUri(uri)
            .setKey(mediaItem.localConfiguration?.customCacheKey ?: mediaItem.mediaId)
            .build()
    val resolvedDataSpec =
        resolvePlaybackDataSpec(
            dataSpec = dataSpec,
            allowCacheShortCircuit = false,
            allowLocalFile = false, // O receptor do Cast não abre content:// nem file:// deste aparelho.
        )
    return if (resolvedDataSpec.uri == uri) {
        mediaItem
    } else {
        mediaItem
            .buildUpon()
            .setUri(resolvedDataSpec.uri)
            .build()
    }
}

internal fun MusicService.isExtractorPlaybackUri(uri: Uri): Boolean {
    val url = uri.toString()
    return extractorPlaybackUrlCache.values.any { it.url == url } ||
        uri.path?.startsWith("/api/play/") == true
}

internal fun Uri.shouldBypassPlayerCache(): Boolean {
    val normalizedScheme = scheme?.lowercase(Locale.US)
    return normalizedScheme == "content" ||
        normalizedScheme == "file" ||
        normalizedScheme == "android.resource"
}

internal fun deviceSupportsMimeType(mimeType: String): Boolean =
    runCatching {
        val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
        codecList.codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
        }
    }.getOrDefault(false)
