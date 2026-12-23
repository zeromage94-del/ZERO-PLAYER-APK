package re.muwmix.yuma.playback.engine

import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.service.resolvePlaybackDataSpec

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import re.muwmix.yuma.playback.engine.ResolvedUrlRoutingDataSource
import re.muwmix.yuma.playback.engine.SchemeRoutingDataSource
import re.muwmix.yuma.utils.isLowDataModeActive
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
