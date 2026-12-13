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
import androidx.media3.exoplayer.offline.Download
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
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
internal const val HTTP_FORBIDDEN = 403
internal const val HTTP_TOO_MANY_REQUESTS = 429
private val URL_CONTENT_LENGTH = Regex("[?&/]clen[=/](\\d+)")
private val ANY_URL = Regex("https?://\\S+")

/**
 * Ritmo do lote do YouTube. Sem sinal de bloqueio os pedidos de faixa saem quase juntos (primeiro valor de
 * [spacingsMs]); cada recusa passa para o intervalo seguinte e [SUCCESSES_TO_SPEED_UP] acertos seguidos voltam um.
 * Quando o YouTube acusa robô ou excesso de pedidos, o lote inteiro também para por [backoffsMs], uma espera maior a
 * cada reincidência. Se nem a última espera resolver, as faixas falham na hora por [blockedMs], em vez de insistir e
 * prolongar o bloqueio.
 */
internal class DownloadPacer(
    private val spacingsMs: List<Long> = listOf(200L, 750L, 1_500L),
    private val backoffsMs: List<Long> = listOf(30_000L, 60_000L, 120_000L),
    private val blockedMs: Long = 180_000L,
) {
    private var nextSlotAt = 0L
    private var pausedUntil = 0L
    private var blockedUntil = 0L
    private var level = 0
    private var spacingLevel = 0
    private var slowedAt: Long? = null
    private var successes = 0

    @Synchronized
    fun pauseRemainingMs(nowMs: Long): Long = (pausedUntil - nowMs).coerceAtLeast(0L)

    @Synchronized
    fun isBlocked(nowMs: Long): Boolean = nowMs < blockedUntil

    /** Reserva a vez de um pedido ao YouTube e devolve quanto ele precisa esperar. */
    @Synchronized
    fun reserveSlot(nowMs: Long): Long {
        val slot = maxOf(nowMs, nextSlotAt)
        nextSlotAt = slot + spacingsMs[spacingLevel]
        return slot - nowMs
    }

    /** Os pedidos paralelos recusados no mesmo bloqueio contam uma vez só. */
    @Synchronized
    fun onThrottled(nowMs: Long) {
        if (nowMs < pausedUntil || nowMs < blockedUntil) return
        onRejected(nowMs)
        if (level >= backoffsMs.size) {
            blockedUntil = nowMs + blockedMs
        } else {
            pausedUntil = nowMs + backoffsMs[level]
            level++
        }
    }

    @Synchronized
    fun onSuccess(nowMs: Long) {
        if (nowMs < pausedUntil) return
        level = 0
        if (spacingLevel == 0 || ++successes < SUCCESSES_TO_SPEED_UP) return
        successes = 0
        spacingLevel--
    }

    /** Uma recusa que não para o lote (HTTP 403): só espaça mais. As recusas do mesmo instante contam uma vez. */
    @Synchronized
    fun onRejected(nowMs: Long) {
        successes = 0
        if (slowedAt?.let { nowMs - it < SAME_REJECTION_MS } == true) return
        slowedAt = nowMs
        spacingLevel = (spacingLevel + 1).coerceAtMost(spacingsMs.lastIndex)
    }

    companion object {
        const val SUCCESSES_TO_SPEED_UP = 5
        const val SAME_REJECTION_MS = 2_000L
    }
}

/**
 * Faixas que vale resolver agora: as próximas [lookahead] da fila, só quando todas as vagas de download já estão
 * ocupadas (senão elas mesmas começam a baixar).
 */
internal fun nextPreloadIds(
    states: List<Pair<String, Int>>,
    parallelDownloads: Int,
    lookahead: Int,
): List<String> {
    val active = states.count { (_, state) -> state == Download.STATE_DOWNLOADING || state == Download.STATE_RESTARTING }
    if (active < parallelDownloads) return emptyList()
    return states.asSequence().filter { it.second == Download.STATE_QUEUED }.map { it.first }.take(lookahead).toList()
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

/** Motivo de uma falha do YouTube Music, procurado em toda a cadeia de causas; null se nada o diz. */
internal fun downloadFailureReasonOf(error: Throwable): DownloadFailureReason? {
    if (isThrottled(error)) return DownloadFailureReason.RATE_LIMITED
    return generateSequence(error) { it.cause }.take(10).firstNotNullOfOrNull { cause ->
        val message = cause.message.orEmpty()
        when {
            message.contains("Unable to match Spotify track") -> DownloadFailureReason.MATCH_FAILED
            cause is YTPlayerUtils.LoginRequiredForPlaybackException ||
                cause is YTPlayerUtils.InvalidPlaybackLoginContextException -> DownloadFailureReason.LOGIN_REQUIRED
            cause is HttpDataSource.InvalidResponseCodeException && cause.responseCode == HTTP_FORBIDDEN ->
                DownloadFailureReason.ACCESS_DENIED
            cause is TimeoutException || cause is SocketTimeoutException ||
                message.contains("Timed out resolving download stream") -> DownloadFailureReason.TIMED_OUT
            cause is UnknownHostException || cause is ConnectException || cause is NoRouteToHostException ->
                DownloadFailureReason.NO_CONNECTION
            cause is Cache.CacheException || message.contains("ENOSPC") -> DownloadFailureReason.STORAGE_UNAVAILABLE
            else -> null
        }
    }
}

/** Motivos gravados em disco; um nome que esta versão não conhece fica de fora. */
internal fun savedFailureReasons(saved: Map<String, *>): Map<String, DownloadFailureReason> =
    buildMap {
        saved.forEach { (id, name) -> DownloadFailureReason.entries.firstOrNull { it.name == name }?.let { put(id, it) } }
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
