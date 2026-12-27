package re.muwmix.yuma.ui.component

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.theme.extractSeedColor
import re.muwmix.yuma.utils.reportException

@Immutable
data class ArtworkBackgroundState(
    val targetSurface: Color,
    val animatedColor: State<Color>,
    val isActive: Boolean = true,
) {
    val backgroundColor: Color get() = animatedColor.value
    val surfaceColor: Color get() = targetSurface
}

private val artworkSurfaceCache = LruCache<String, Color>(256)

private fun deriveMutedBackgroundColor(seedColor: Color, isDarkTheme: Boolean): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(seedColor.toArgb(), hsl)
    return if (isDarkTheme) {
        hsl[1] = (hsl[1] * 0.9f).coerceAtMost(0.62f)
        hsl[2] = (hsl[2] * 0.5f).coerceIn(0.09f, 0.30f)
        Color(ColorUtils.HSLToColor(hsl))
    } else {
        hsl[1] = (hsl[1] * 0.45f).coerceAtMost(0.35f)
        hsl[2] = (0.90f + hsl[2] * 0.08f).coerceIn(0.90f, 0.96f)
        Color(ColorUtils.HSLToColor(hsl))
    }
}

@Composable
fun rememberArtworkBackground(
    artworkModel: Any?,
    enabled: Boolean = true,
): ArtworkBackgroundState {
    val defaultSurface = MaterialTheme.colorScheme.surface
    val isDarkTheme = defaultSurface.luminance() < 0.5f
    val animationsDisabled = LocalAnimationsDisabled.current
    val context = LocalContext.current

    val cacheKey = remember(artworkModel, isDarkTheme) {
        if (artworkModel != null) {
            "muted_v1_${if (isDarkTheme) "d" else "l"}:$artworkModel"
        } else {
            null
        }
    }

    val initialColor = remember(cacheKey, enabled, defaultSurface) {
        if (enabled && cacheKey != null) {
            artworkSurfaceCache.get(cacheKey) ?: defaultSurface
        } else {
            defaultSurface
        }
    }

    var targetSurface by remember(artworkModel, enabled, isDarkTheme, defaultSurface) {
        mutableStateOf(initialColor)
    }

    LaunchedEffect(artworkModel, enabled, isDarkTheme, defaultSurface, context) {
        if (!enabled || artworkModel == null) {
            return@LaunchedEffect
        }
        val cached = cacheKey?.let(artworkSurfaceCache::get)
        if (cached != null) {
            targetSurface = cached
            return@LaunchedEffect
        }
        try {
            // A capa que já está na memória dá a cor na hora; sem ela, uma busca só para isto.
            val shownCover = (artworkModel as? String)?.let { coverBitmapInMemory(context, it) }
            if (shownCover != null) {
                val mutedColor = withContext(Dispatchers.Default) {
                    val readable = if (shownCover.config == Bitmap.Config.HARDWARE) shownCover.copy(Bitmap.Config.ARGB_8888, false) else shownCover
                    readable?.let { deriveMutedBackgroundColor(extractSeedColor(it), isDarkTheme) }
                }
                if (mutedColor != null) {
                    if (cacheKey != null) artworkSurfaceCache.put(cacheKey, mutedColor)
                    targetSurface = mutedColor
                    return@LaunchedEffect
                }
            }
            val result = withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(artworkModel)
                    .size(128, 128)
                    .allowHardware(false)
                    // Na memória ela tomaria o lugar da mesma capa em tamanho maior.
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build()
                context.imageLoader.execute(request)
            }
            when (result) {
                is SuccessResult -> {
                    val seedColor = withContext(Dispatchers.Default) {
                        extractSeedColor(result.image.toBitmap())
                    }
                    val mutedColor = withContext(Dispatchers.Default) {
                        deriveMutedBackgroundColor(seedColor, isDarkTheme)
                    }
                    if (cacheKey != null) {
                        artworkSurfaceCache.put(cacheKey, mutedColor)
                    }
                    targetSurface = mutedColor
                }
                is ErrorResult -> {
                    reportException(result.throwable)
                    targetSurface = defaultSurface
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportException(e)
            targetSurface = defaultSurface
        }
    }

    val animatedColor = animateColorAsState(
        targetValue = if (enabled) targetSurface else defaultSurface,
        animationSpec = if (animationsDisabled) {
            snap()
        } else {
            tween(durationMillis = 260, easing = FastOutSlowInEasing)
        },
        label = "artworkBackground",
    )

    return remember(targetSurface, animatedColor, enabled) {
        ArtworkBackgroundState(
            targetSurface = targetSurface,
            animatedColor = animatedColor,
            isActive = enabled,
        )
    }
}
