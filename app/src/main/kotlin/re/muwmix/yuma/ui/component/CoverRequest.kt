/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.BitmapImage
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest

private val googleImageSize = Regex("=[sw]\\d+.*$|w\\d+-h\\d+")
private val youtubeFrameFile = Regex("(ytimg\\.com/vi(?:_webp)?/[^/]+)/.*")

/** O que duas URLs da mesma capa em tamanhos diferentes têm em comum. */
internal fun coverIdentity(url: String): String =
    when {
        "googleusercontent.com" in url || "ggpht.com" in url -> url.replace(googleImageSize, "")
        "ytimg.com" in url -> url.replace(youtubeFrameFile, "$1")
        else -> url
    }

/** A maior cópia desta capa, em qualquer tamanho, que já está na memória. */
internal fun copyInMemory(
    context: Context,
    url: String,
): MemoryCache.Key? {
    val memory = context.imageLoader.memoryCache ?: return null
    val identity = coverIdentity(url)
    return memory.keys
        .filter { coverIdentity(it.key) == identity }
        .maxByOrNull { memory[it]?.image?.width ?: 0 }
}

internal fun coverBitmapInMemory(
    context: Context,
    url: String,
): Bitmap? {
    val key = copyInMemory(context, url) ?: return null
    return (context.imageLoader.memoryCache?.get(key)?.image as? BitmapImage)?.bitmap
}

/** Capa grande: enquanto ela chega aparece a cópia menor que a tela anterior já mostrava, e não um vazio. */
@Composable
internal fun rememberLargeCoverRequest(url: String): ImageRequest {
    val context = LocalContext.current
    return remember(url, context) {
        ImageRequest
            .Builder(context)
            .data(url)
            .placeholderMemoryCacheKey(copyInMemory(context, url))
            .build()
    }
}
