package re.muwmix.yuma.app.init

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult

/**
 * Nem todo vídeo tem `maxresdefault.jpg` no i.ytimg.com (404 em uploads antigos/baixa resolução).
 * Quando ele falha, tenta `hqdefault.jpg`, que sempre existe, em vez de mostrar placeholder.
 */
internal class YouTubeThumbnailFallbackInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val result = chain.proceed()
        if (result !is ErrorResult) return result
        // A notificação pede a capa como Uri, as telas como texto.
        val fallback = youTubeMaxresFallbackUrl(chain.request.data.toString()) ?: return result
        return chain.withRequest(chain.request.newBuilder().data(fallback).build()).proceed()
    }
}

private val MaxresThumbnailRegex = Regex("""^(https?://i\d*\.ytimg\.com/vi(?:_webp)?/[^/]+/)maxresdefault(\.jpg|\.webp)(\?.*)?$""")

/** URL `hqdefault` equivalente a uma thumbnail `maxresdefault` do YouTube, ou null se não for uma. */
internal fun youTubeMaxresFallbackUrl(url: String): String? {
    val match = MaxresThumbnailRegex.matchEntire(url) ?: return null
    val (prefix, extension, query) = match.destructured
    return "${prefix}hqdefault$extension$query"
}
