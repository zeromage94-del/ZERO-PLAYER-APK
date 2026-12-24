package re.muwmix.yuma.flaccore.streaming

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.flaccore.FlacLogger
import re.muwmix.yuma.flaccore.model.TrackQuery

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

        logger.i("chain for '${query.title}': [${resolvers.joinToString(",") { it.first }}]")

        for ((name, fn) in resolvers) {
            val result = runCatching {
                withTimeout(effectiveTimeoutMs) {
                    fn(query, requestedQuality)
                }
            }.onFailure { e ->
                if (e is TimeoutCancellationException) {
                    logger.w("$name timed out after ${effectiveTimeoutMs}ms")
                    return@onFailure
                }
                if (e is CancellationException) throw e
                logger.w("$name threw on resolve for '${query.title}': ${e.message}")
            }.getOrNull()

            if (result != null) {
                logger.i("$name served '${query.title}'")
                return result
            }
        }
        // Sem exceção nem timeout: a faixa não foi encontrada no catálogo (ou o match foi recusado).
        logger.w(
            "no source served '${query.title}' (artist='${query.artist}', isrc=${query.isrc ?: "none"}, " +
                "durationMs=${query.durationMs ?: "unknown"}): not in catalog or no confident match",
        )
        return null
    }

    private companion object {
        private const val TAG = "FlacStreamRegistry"
    }
}
