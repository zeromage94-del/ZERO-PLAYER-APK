/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.app.init

import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Precision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import re.muwmix.yuma.App
import re.muwmix.yuma.constants.MaxImageCacheSizeKey
import re.muwmix.yuma.constants.SmartTrimmerKey
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.network.SharedHttpClient
import re.muwmix.yuma.storage.StorageFolderKind
import re.muwmix.yuma.storage.StorageLocationRepository
import re.muwmix.yuma.utils.PreferenceStore
import re.muwmix.yuma.utils.ProxyAuth
import coil3.bitmapFactoryMaxParallelism

internal fun App.createAppImageLoader(context: PlatformContext): ImageLoader {
    // Leitura em memória via PreferenceStore + DiskCache lazy para evitar DiskRead/DiskWrite na main thread (StrictMode).
    val smartTrimmer = PreferenceStore.get(SmartTrimmerKey) ?: false
    val imageCacheConfig = resolveImageDiskCacheConfig(PreferenceStore.get(MaxImageCacheSizeKey))

    return ImageLoader
        .Builder(this)
        .crossfade(COVER_FADE_MILLIS)
        .precision(Precision.INEXACT)
        .allowHardware(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        // Em API 28+ com allowHardware(true), capas na GPU usam AHardwareBuffer (RGBA_8888);
        // allowRgb565(true) ainda reduz pela metade a RAM nas decodificações em software (ex.: widgets/paleta/API <28).
        .allowRgb565(true)
        // Capas grandes decodificadas várias ao mesmo tempo enchiam o Large Object Space e disparavam GCs
        // em série (até 111 MB liberados de uma vez, com 224 ms de pausa). O peso vinha das capas gravadas nos
        // arquivos, que hoje têm miniatura e fila próprias (EmbeddedCoverFetcher): as outras podem ir de 4 em 4.
        .bitmapFactoryMaxParallelism(4)
        .memoryCache {
            // Com android:largeHeap uma fração do heap ainda deixava o Coil reter centenas de MB de
            // bitmaps: o teto reduz pressão de NativeAlloc GC e memória gráfica.
            MemoryCache
                .Builder()
                .maxSizeBytes(memoryCacheBytesFor(this))
                .build()
        }
        .diskCache {
            DiskCache
                .Builder()
                .directory(StorageLocationRepository.cacheDirectory(this, StorageFolderKind.IMAGE_CACHE))
                .maxSizeBytes(imageCacheConfig.maxSizeBytes)
                .build()
                .also { builtCache ->
                    if (smartTrimmer && imageCacheConfig.policy == CachePolicy.ENABLED && didRunImageCacheTrim.compareAndSet(false, true)) {
                        applicationScope.launch(Dispatchers.IO) { trimImageDiskCache(builtCache) }
                    }
                }
        }
        .diskCachePolicy(imageCacheConfig.policy)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { coverHttpClient() }))
            add(YouTubeThumbnailFallbackInterceptor())
            add(EmbeddedCoverKeyer())
            add(EmbeddedCoverFetcher.Factory(this@createAppImageLoader))
        }
        .build()
}

private val sharedCoverHttpClient by lazy {
    SharedHttpClient
        .newBuilder()
        .proxySelector(
            object : java.net.ProxySelector() {
                override fun select(uri: java.net.URI?): List<java.net.Proxy> = listOf(YouTube.streamOkHttpProxy)

                override fun connectFailed(
                    uri: java.net.URI?,
                    sa: java.net.SocketAddress?,
                    ioe: java.io.IOException?,
                ) = Unit
            },
        )
        .proxyAuthenticator(ProxyAuth.proxyAuthenticator)
        .build()
}

private fun coverHttpClient(): okhttp3.Call.Factory = sharedCoverHttpClient

/** Curta: a capa que vem do disco não pode parecer que ainda está sendo baixada. */
private const val COVER_FADE_MILLIS = 120

private const val MB = 1024L * 1024L

/**
 * Teto do cache de capas em memória. Uma capa de 544 px ocupa 1,2 MB: com 36 MB cabiam 30, e voltar a uma tela
 * lia tudo do disco outra vez. Só os aparelhos com memória de sobra ganham um teto maior.
 */
internal fun coverMemoryCeiling(deviceRamBytes: Long): Long =
    when {
        deviceRamBytes >= 7_000 * MB -> 112 * MB
        deviceRamBytes >= 3_500 * MB -> 64 * MB
        else -> 36 * MB
    }

private fun memoryCacheBytesFor(context: PlatformContext): Long {
    val activityManager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
    val ram = android.app.ActivityManager.MemoryInfo().also { activityManager?.getMemoryInfo(it) }.totalMem
    val ceiling = coverMemoryCeiling(ram)
    // Com pouca memória vale também o limite de 12% do que o Android dá ao app.
    return if (ceiling > 36 * MB) ceiling else minOf(ceiling, appHeapShare(context, activityManager))
}

/** 12% da memória que o Android dá ao app, como o Coil calcularia com maxSizePercent(0.12). */
private fun appHeapShare(
    context: PlatformContext,
    activityManager: android.app.ActivityManager?,
): Long {
    val isLargeHeap = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_LARGE_HEAP) != 0
    val megabytes = activityManager?.let { if (isLargeHeap) it.largeMemoryClass else it.memoryClass } ?: 256
    return (megabytes * 1024L * 1024L * 0.12).toLong()
}

/**
 * Cache em disco acima do limite (ex.: o usuário diminuiu o tamanho nas configurações). Apagar arquivos
 * por fora corrompia o journal do DiskLruCache do Coil: só a API oficial do cache mexe nos arquivos.
 */
internal fun trimImageDiskCache(diskCache: DiskCache) {
    try {
        val limitBytes = diskCache.maxSize
        if (limitBytes <= 0L || limitBytes == Long.MAX_VALUE) return
        if (diskCache.size > limitBytes) diskCache.clear()
    } catch (e: Exception) {
        timber.log.Timber.w(e, "Image disk cache trim failed")
    }
}

internal data class ImageDiskCacheConfig(
    val policy: CachePolicy,
    val maxSizeBytes: Long,
)

internal fun resolveImageDiskCacheConfig(maxImageCacheSizeMb: Int?): ImageDiskCacheConfig {
    val sizeMb = maxImageCacheSizeMb ?: 512
    if (sizeMb == 0) return ImageDiskCacheConfig(policy = CachePolicy.DISABLED, maxSizeBytes = 1L)
    if (sizeMb < 0) return ImageDiskCacheConfig(policy = CachePolicy.ENABLED, maxSizeBytes = Long.MAX_VALUE)
    val bytesPerMb = 1024L * 1024L
    val safeSizeMb = sizeMb.toLong().coerceAtMost(Long.MAX_VALUE / bytesPerMb)
    return ImageDiskCacheConfig(policy = CachePolicy.ENABLED, maxSizeBytes = safeSizeMb * bytesPerMb)
}
