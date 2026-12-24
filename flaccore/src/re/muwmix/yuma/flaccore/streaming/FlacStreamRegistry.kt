package re.muwmix.yuma.flaccore.streaming

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.flaccore.FlacLogger
import re.muwmix.yuma.flaccore.model.TrackQuery
import java.util.Locale

/**
 * Walks the streaming-source roster in priority order and returns the first match.
 *
 * Ported from Stash core/media/streaming/StreamSourceRegistry.kt
 */
class FlacStreamRegistry(
    private val qbdlx: suspend (TrackQuery, Int) -> FlacStreamUrl?,
    /** Mesmo resolvedor, mas pelo caminho de download (com rate limit). Padrão: [qbdlx]. */
    private val qbdlxForDownload: suspend (TrackQuery, Int) -> FlacStreamUrl? = qbdlx,
    private val providerOrder: suspend () -> List<String> = { listOf("qbdlx") },
    private val dynamicResolvers: suspend () -> Map<String, suspend (TrackQuery, Int) -> FlacStreamUrl?> = { emptyMap() },
    /** Mesmos provedores dinâmicos, pelo caminho de download (com rate limit). Padrão: [dynamicResolvers]. */
    private val dynamicDownloadResolvers: suspend () -> Map<String, suspend (TrackQuery, Int) -> FlacStreamUrl?> = dynamicResolvers,
) {
    private val logger = FlacLogger(TAG)
    var timeoutMs = 15_000L
    /**
     * Teto de uma consulta de download. O app serializa as consultas antes de chegar aqui (a espera na
     * fila não conta), então 30 s bastam; os 180 s antigos escondiam a fila de dezenas de workers.
     */
    var downloadTimeoutMs = 30_000L

    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    private val missCacheLock = Any()
    private val missCache = object : LinkedHashMap<String, Long>(MISS_CACHE_MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MISS_CACHE_MAX
    }

    /** Limpa o cache negativo de streaming (ex.: quando o usuário troca de provedor ou ativa sessão). */
    fun clearMissCache() {
        synchronized(missCacheLock) { missCache.clear() }
    }

    suspend fun resolve(query: TrackQuery, requestedQuality: Int, forDownload: Boolean = false): FlacStreamUrl? {
        val dynamic = if (forDownload) dynamicDownloadResolvers() else dynamicResolvers()
        val available = buildMap<String, suspend (TrackQuery, Int) -> FlacStreamUrl?> {
            put("qbdlx", if (forDownload) qbdlxForDownload else qbdlx)
            putAll(dynamic)
        }

        val order = providerOrder()
        val orderedKeys = (order.filter { it in available } + available.keys).distinct()
        val resolvers = orderedKeys.mapNotNull { name -> available[name]?.let { fn -> name to fn } }
        val effectiveTimeoutMs = if (forDownload) downloadTimeoutMs else timeoutMs

        val missKey = if (!forDownload) buildMissKey(query, requestedQuality, orderedKeys) else null
        if (missKey != null && isRecentlyMissed(missKey)) {
            logger.d("negative-cache hit for '${query.title}': skipping repeat lookup")
            return null
        }

        logger.i("chain for '${query.title}': [${resolvers.joinToString(",") { it.first }}]")

        var hadTransientError = false
        for ((name, fn) in resolvers) {
            val result = runCatching {
                withTimeout(effectiveTimeoutMs) {
                    fn(query, requestedQuality)
                }
            }.onFailure { e ->
                if (e is TimeoutCancellationException) {
                    hadTransientError = true
                    logger.w("$name timed out after ${effectiveTimeoutMs}ms")
                    return@onFailure
                }
                if (e is CancellationException) throw e
                hadTransientError = true
                logger.w("$name threw on resolve for '${query.title}': ${e.message}")
            }.getOrNull()

            if (result != null) {
                if (missKey != null) {
                    synchronized(missCacheLock) { missCache.remove(missKey) }
                }
                logger.i("$name served '${query.title}'")
                return result
            }
        }
        // Sem exceção nem timeout: a faixa não foi encontrada no catálogo (ou o match foi recusado).
        if (missKey != null && !hadTransientError) {
            synchronized(missCacheLock) {
                missCache[missKey] = clockMs() + MISS_CACHE_TTL_MS
            }
        }
        logger.w(
            "no source served '${query.title}' (artist='${query.artist}', isrc=${query.isrc ?: "none"}, " +
                "durationMs=${query.durationMs ?: "unknown"}): not in catalog or no confident match",
        )
        return null
    }

    private fun isRecentlyMissed(key: String): Boolean {
        val now = clockMs()
        synchronized(missCacheLock) {
            val expiresAt = missCache[key] ?: return false
            if (expiresAt > now) return true
            missCache.remove(key)
            return false
        }
    }

    private fun buildMissKey(query: TrackQuery, requestedQuality: Int, orderedKeys: List<String>): String =
        "$requestedQuality|${orderedKeys.joinToString(",")}|${query.isrc?.trim()?.uppercase(Locale.US).orEmpty()}|" +
            "${query.artist.trim().lowercase(Locale.US)}|${query.title.trim().lowercase(Locale.US)}"

    private companion object {
        private const val TAG = "FlacStreamRegistry"
        private const val MISS_CACHE_MAX = 256
        private const val MISS_CACHE_TTL_MS = 3 * 60_000L
    }
}
