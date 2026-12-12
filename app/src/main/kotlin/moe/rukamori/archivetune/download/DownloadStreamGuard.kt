/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import moe.rukamori.archivetune.playback.engine.CACHED_ITAG_METADATA_KEY
import moe.rukamori.archivetune.playback.engine.itagFromStreamUrl
import moe.rukamori.archivetune.playback.engine.prepareCachedStreamFormat
import moe.rukamori.archivetune.utils.AuthScopedCacheValue
import moe.rukamori.archivetune.utils.StreamClientUtils
import moe.rukamori.archivetune.utils.StreamUrlCache
import moe.rukamori.archivetune.utils.YTPlayerUtils
import moe.rukamori.archivetune.utils.resolver.PinnedStreamFormat
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

private const val UNKNOWN_ITAG = -1L
internal const val HTTP_TOO_MANY_REQUESTS = 429
private val URL_CONTENT_LENGTH = Regex("[?&/]clen[=/](\\d+)")
private val ANY_URL = Regex("https?://\\S+")

/**
 * Ritmo do lote do YouTube. Espaça os pedidos de faixa e, quando o YouTube acusa robô ou excesso de pedidos,
 * para o lote inteiro por [backoffsMs], uma espera maior a cada reincidência. Se nem a última espera resolver,
 * as faixas falham na hora por [blockedMs], em vez de insistir e prolongar o bloqueio.
 */
internal class DownloadPacer(
    private val spacingMs: Long = 750L,
    private val backoffsMs: List<Long> = listOf(30_000L, 60_000L, 120_000L),
    private val blockedMs: Long = 180_000L,
) {
    private var nextSlotAt = 0L
    private var pausedUntil = 0L
    private var blockedUntil = 0L
    private var level = 0

    @Synchronized
    fun pauseRemainingMs(nowMs: Long): Long = (pausedUntil - nowMs).coerceAtLeast(0L)

    @Synchronized
    fun isBlocked(nowMs: Long): Boolean = nowMs < blockedUntil

    /** Reserva a vez de um pedido ao YouTube e devolve quanto ele precisa esperar. */
    @Synchronized
    fun reserveSlot(nowMs: Long): Long {
        val slot = maxOf(nowMs, nextSlotAt)
        nextSlotAt = slot + spacingMs
        return slot - nowMs
    }

    /** Os pedidos paralelos recusados no mesmo bloqueio contam uma vez só. */
    @Synchronized
    fun onThrottled(nowMs: Long) {
        if (nowMs < pausedUntil || nowMs < blockedUntil) return
        if (level >= backoffsMs.size) {
            blockedUntil = nowMs + blockedMs
        } else {
            pausedUntil = nowMs + backoffsMs[level]
            level++
        }
    }

    @Synchronized
    fun onSuccess(nowMs: Long) {
        if (nowMs >= pausedUntil) level = 0
    }
}

/** URLs já resolvidas para download. Uma URL recusada sai daqui e do cache do player antes da próxima tentativa. */
internal class DownloadStreamUrls {
    private val urls = ConcurrentHashMap<String, AuthScopedCacheValue>()

    operator fun get(key: String): AuthScopedCacheValue? = urls[key]

    operator fun set(
        key: String,
        value: AuthScopedCacheValue,
    ) {
        urls[key] = value
    }

    fun remove(key: String) {
        urls.remove(key)
    }

    fun clear() = urls.clear()

    /**
     * O servidor recusou [url]. Sem isto as novas tentativas do DownloadManager repetiam a mesma URL morta:
     * ela voltava deste cache e do [StreamUrlCache], e o cliente que a gerou era sempre o primeiro escolhido.
     */
    fun onRejected(
        streamId: String,
        url: String,
        httpStatusCode: Int,
    ) {
        urls.values.removeIf { it.url == url }
        YTPlayerUtils.invalidateCachedStreamUrls(streamId)
        YTPlayerUtils.markStreamClientFailed(streamId, StreamClientUtils.resolveRequestProfile(url).clientKey, httpStatusCode)
    }
}

/** Avisa [onRejected] quando o servidor recusa um trecho; a chave do [DataSpec] diz de qual download ele é. */
internal class RejectionReportingDataSource(
    private val upstream: DataSource,
    private val onRejected: (mediaId: String, url: String, httpStatusCode: Int) -> Unit,
) : DataSource by upstream {
    override fun open(dataSpec: DataSpec): Long =
        try {
            upstream.open(dataSpec)
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            dataSpec.key?.let { onRejected(it, dataSpec.uri.toString(), e.responseCode) }
            throw e
        }

    // `by` só delega métodos abstratos: este tem corpo padrão em DataSource.
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    class Factory(
        private val upstream: DataSource.Factory,
        private val onRejected: (mediaId: String, url: String, httpStatusCode: Int) -> Unit,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = RejectionReportingDataSource(upstream.createDataSource(), onRejected)
    }
}

/** Formato do que já foi baixado de [mediaId], para a nova tentativa pedir o mesmo arquivo a outro cliente. */
internal fun partialDownloadFormat(
    downloadCache: Cache,
    mediaId: String,
): PinnedStreamFormat? {
    if (downloadCache.getCachedSpans(mediaId).isEmpty()) return null
    val metadata = downloadCache.getContentMetadata(mediaId)
    val itag = metadata.get(CACHED_ITAG_METADATA_KEY, UNKNOWN_ITAG).takeIf { it > 0L } ?: return null
    return PinnedStreamFormat(itag.toInt(), metadata.get(ContentMetadata.KEY_CONTENT_LENGTH, 0L))
}

/** Os bytes do cache do player só podem continuar um download do mesmo formato. */
internal fun playerCacheContinuesDownload(
    downloadCache: Cache,
    playerCache: Cache,
    mediaId: String,
): Boolean {
    val cachedItag = playerCache.getContentMetadata(mediaId).get(CACHED_ITAG_METADATA_KEY, UNKNOWN_ITAG)
    if (downloadCache.getCachedSpans(mediaId).isNotEmpty()) {
        return cachedItag != UNKNOWN_ITAG &&
            cachedItag == downloadCache.getContentMetadata(mediaId).get(CACHED_ITAG_METADATA_KEY, UNKNOWN_ITAG)
    }
    if (cachedItag != UNKNOWN_ITAG) {
        downloadCache.applyContentMetadataMutations(mediaId, ContentMetadataMutations().set(CACHED_ITAG_METADATA_KEY, cachedItag))
    }
    return true
}

/**
 * Garante que o resto do arquivo venha no formato do começo. Se o YouTube só entregou outro formato, descarta o
 * pedaço baixado e falha de propósito: a próxima tentativa do DownloadManager recomeça do zero.
 */
internal fun prepareDownloadFormat(
    downloadCache: Cache,
    playerCache: Cache,
    mediaId: String,
    streamUrl: String,
    itag: Int = itagFromStreamUrl(streamUrl),
) {
    if (itag <= 0) return
    val contentLength = URL_CONTENT_LENGTH.find(streamUrl)?.groupValues?.get(1)?.toLongOrNull()
    prepareCachedStreamFormat(playerCache, mediaId, itag, contentLength)
    if (prepareCachedStreamFormat(downloadCache, mediaId, itag, contentLength)) {
        throw IOException("Stream format of $mediaId changed to itag $itag, restarting the download")
    }
}

/** O DownloadManager só tenta de novo em [IOException]; qualquer outra encerra o download na primeira falha. */
internal fun asDownloadException(cause: Throwable): Exception =
    when (cause) {
        is YTPlayerUtils.LoginRequiredForPlaybackException,
        is YTPlayerUtils.InvalidPlaybackLoginContextException,
        -> cause as Exception
        is IOException -> cause
        else -> IOException(cause.message ?: cause.javaClass.simpleName, cause)
    }

internal fun isThrottled(cause: Throwable): Boolean =
    generateSequence(cause) { it.cause }.any {
        it is YTPlayerUtils.BotDetectionPlaybackException ||
            it is HttpDataSource.InvalidResponseCodeException && it.responseCode == HTTP_TOO_MANY_REQUESTS
    }

/** Motivo da falha para o log, sem a URL (ela leva tokens da sessão). */
internal fun describeDownloadFailure(error: Throwable?): String {
    val causes = generateSequence(error) { it.cause }.take(10).toList()
    causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.let {
        val client = StreamClientUtils.resolveRequestProfile(it.dataSpec.uri.toString()).variantLabel
        return "HTTP ${it.responseCode} client=$client position=${it.dataSpec.position}"
    }
    causes.filterIsInstance<YTPlayerUtils.BotDetectionPlaybackException>().firstOrNull()?.let {
        return "bot detection on ${it.clients.joinToString()}"
    }
    val root = causes.lastOrNull() ?: return "unknown"
    return "${root.javaClass.simpleName}: ${root.message.orEmpty().lineSequence().first().replace(ANY_URL, "<url>").take(200)}"
}
