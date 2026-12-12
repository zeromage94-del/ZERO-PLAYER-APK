package moe.rukamori.archivetune.ui.player.player_0

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.request.transformations
import coil3.size.Scale
import moe.rukamori.archivetune.utils.FastBlurTransformation

/** Stretched over the screen, this blur looks like one of 56 dp over the whole player. */
private const val BlurredCoverSizePx = 128
private const val BlurredCoverRadiusPx = 11

/** The cover for the background, or null while there is none. */
@Composable
internal fun rememberPlayerClearPainter(targetUrl: String?): Painter? {
    val context = LocalContext.current
    val request = remember(targetUrl) {
        ImageRequest.Builder(context)
            .data(targetUrl)
            .apply {
                if (targetUrl != null) {
                    memoryCacheKey(targetUrl)
                    diskCacheKey(targetUrl)
                }
            }
            .playerCoverSize(context)
            .crossfade(500)
            .build()
    }

    val painter = rememberAsyncImagePainter(model = request)
    var current by remember { mutableStateOf<Painter?>(null) }
    LaunchedEffect(painter, targetUrl) {
        if (targetUrl == null) {
            current = null
            return@LaunchedEffect
        }
        painter.state.collect { state ->
            when (state) {
                is AsyncImagePainter.State.Success -> if (state.result.request.data == targetUrl) current = state.painter
                is AsyncImagePainter.State.Error -> current = null
                else -> {}
            }
        }
    }
    return current
}

/**
 * The cover already blurred, in a small picture kept in memory. The GPU only has to stretch it, so it
 * costs the same to draw as any other picture while the player moves. Keeps the last one while the next loads.
 */
@Composable
internal fun rememberPlayerBlurPainter(targetUrl: String?): Painter? {
    val context = LocalContext.current
    val request = remember(targetUrl) {
        ImageRequest.Builder(context)
            .data(targetUrl)
            .apply {
                if (targetUrl != null) {
                    memoryCacheKey("player-blur:$targetUrl")
                    diskCacheKey(targetUrl)
                }
            }
            .size(BlurredCoverSizePx)
            .scale(Scale.FILL)
            .allowHardware(false)
            .transformations(FastBlurTransformation(radius = BlurredCoverRadiusPx))
            .crossfade(400)
            .build()
    }

    val painter = rememberAsyncImagePainter(model = request)
    var current by remember { mutableStateOf<Painter?>(null) }
    LaunchedEffect(painter) {
        painter.state.collect { state ->
            if (state is AsyncImagePainter.State.Success) current = state.painter
        }
    }
    return current
}
