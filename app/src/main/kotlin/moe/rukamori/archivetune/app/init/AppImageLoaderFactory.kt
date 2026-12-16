/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.app.init

import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.size.Precision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.App
import moe.rukamori.archivetune.constants.MaxImageCacheSizeKey
import moe.rukamori.archivetune.constants.SmartTrimmerKey
import moe.rukamori.archivetune.storage.StorageFolderKind
import moe.rukamori.archivetune.storage.StorageLocationRepository
import moe.rukamori.archivetune.utils.PreferenceStore
import java.io.File

internal fun App.createAppImageLoader(context: PlatformContext): ImageLoader {
    // Leitura em memória via PreferenceStore + DiskCache lazy para evitar DiskRead/DiskWrite na main thread (StrictMode).
    val smartTrimmer = PreferenceStore.get(SmartTrimmerKey) ?: false
    val imageCacheConfig = resolveImageDiskCacheConfig(PreferenceStore.get(MaxImageCacheSizeKey))

    return ImageLoader
        .Builder(this)
        .crossfade(true)
        .precision(Precision.INEXACT)
        .allowHardware(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        .memoryCache {
            MemoryCache
                .Builder()
                .maxSizePercent(this, 0.25)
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

internal fun trimImageDiskCache(diskCache: DiskCache) {
    try {
        val limitBytes = diskCache.maxSize
        if (limitBytes <= 0L || limitBytes == Long.MAX_VALUE) return

        val dir = File(diskCache.directory.toString())
        if (!dir.exists()) return

        val files =
            dir
                .walkTopDown()
                .filter { it.isFile }
                .sortedBy { it.lastModified() }
                .toList()
        var currentSize = files.sumOf { it.length() }
        if (currentSize <= limitBytes) return

        for (file in files) {
            if (currentSize <= limitBytes) break
            val size = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) currentSize -= size
        }
    } catch (_: Exception) {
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
