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
import re.muwmix.yuma.storage.StorageFolderKind
import re.muwmix.yuma.storage.StorageLocationRepository
import re.muwmix.yuma.utils.PreferenceStore
import coil3.bitmapFactoryMaxParallelism

internal fun App.createAppImageLoader(context: PlatformContext): ImageLoader {
    // Leitura em memória via PreferenceStore + DiskCache lazy para evitar DiskRead/DiskWrite na main thread (StrictMode).
    val smartTrimmer = PreferenceStore.get(SmartTrimmerKey) ?: false
    val imageCacheConfig = resolveImageDiskCacheConfig(PreferenceStore.get(MaxImageCacheSizeKey))

    return ImageLoader
        .Builder(this)
        .crossfade(true)
        .precision(Precision.INEXACT)
        .allowHardware(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        // RGB_565 corta pela metade a RAM de capas opacas (JPG/álbuns) mantendo transparência em PNGs.
        .allowRgb565(true)
        // Capas grandes decodificadas várias ao mesmo tempo enchiam o Large Object Space e disparavam GCs
        // em série (até 111 MB liberados de uma vez, com 224 ms de pausa). 2 decodes por vez e cache enxuto.
        .bitmapFactoryMaxParallelism(2)
        .memoryCache {
            // Com android:largeHeap uma fração do heap ainda deixava o Coil reter centenas de MB de
            // bitmaps: teto de 36 MB reduz pressão de NativeAlloc GC e memória gráfica.
            MemoryCache
                .Builder()
                .maxSizeBytes(minOf(MEMORY_CACHE_MAX_BYTES, memoryCacheBytesFor(this)))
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
            add(YouTubeThumbnailFallbackInterceptor())
            add(EmbeddedCoverKeyer())
            add(EmbeddedCoverFetcher.Factory(this@createAppImageLoader))
        }
        .build()
}

/** Teto do cache de bitmaps em memória (36 MB: reduz NativeAlloc GC e GL mtrack). */
internal const val MEMORY_CACHE_MAX_BYTES = 36L * 1024L * 1024L

/** 12% da memória que o Android dá ao app, como o Coil calcularia com maxSizePercent(0.12). */
private fun memoryCacheBytesFor(context: PlatformContext): Long {
    val activityManager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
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
