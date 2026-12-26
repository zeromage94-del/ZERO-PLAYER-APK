package re.muwmix.yuma.flaccore.streaming

import re.muwmix.yuma.flaccore.FlacLogger
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.qbdlx.QbdlxQobuzSource

/**
 * Stream-URL resolver backed by the DIRECT Qobuz API via [QbdlxQobuzSource]
 * (`qbdlx` — MD5-signed requests + a rotating `X-User-Auth-Token` pool).
 *
 * Ported from Stash core/media/streaming/QbdlxStreamResolver.kt
 */
class QbdlxStreamResolver(
    private val source: QbdlxQobuzSource,
) {
    private val logger = FlacLogger(TAG)

    /**
     * [forDownload] = true: downloads (faixa ou playlist) respeitam o rate limiter do Qobuz.
     * false: toque interativo do usuário para tocar agora (resolve imediato).
     */
    suspend fun resolve(query: TrackQuery, requestedQuality: Int, forDownload: Boolean = false): FlacStreamUrl? {
        logger.d("resolve attempt title='${query.title}'")
        // No download a própria fonte diz por que não respondeu (LosslessLookupException).
        if (!forDownload && !source.isEnabledForStreaming()) {
            logger.d("disabled (toggle off or pool dead)")
            return null
        }

        val resolved =
            if (forDownload) source.resolveForDownload(query, requestedQuality)
            else source.resolveImmediate(query, requestedQuality)
        val result = resolved ?: run {
            logger.d("no_result")
            return null
        }
        // URL sem "etsp=" ainda toca: usa validade padrão em vez de descartar o resultado.
        val etspMs = expiresAtMs(result.url, System.currentTimeMillis())
        logger.d("resolved origin=$ORIGIN expiresInSec=${(etspMs - System.currentTimeMillis()) / 1000}")
        return FlacStreamUrl(
            url = result.url,
            expiresAtMs = etspMs,
            codec = result.codec.takeIf { it.isNotBlank() },
            bitsPerSample = result.bitDepth.takeIf { it > 0 },
            sampleRateHz = result.sampleRateHz.takeIf { it > 0 },
            bitrateKbps = if (result.codec.equals("mp3", ignoreCase = true)) 320 else null,
            coverArtUrl = result.coverArtUrl?.takeIf { it.isNotBlank() },
            origin = ORIGIN,
            trackInfo = result.trackInfo,
        )
    }

    internal companion object {
        const val TAG = "QbdlxStreamResolver"
        const val ORIGIN = "qbdlx"
        const val DEFAULT_TTL_MS = 10 * 60_000L
        val ETSP_REGEX = Regex("""[?&]etsp=(\d+)""")

        fun parseEtspMs(url: String): Long? {
            val match = ETSP_REGEX.find(url) ?: return null
            val secs = match.groupValues[1].toLongOrNull() ?: return null
            return secs * 1000L
        }

        /** Expiração do "etsp" da URL ou, sem ele, [DEFAULT_TTL_MS] a partir de [nowMs]. */
        fun expiresAtMs(
            url: String,
            nowMs: Long,
        ): Long = parseEtspMs(url) ?: (nowMs + DEFAULT_TTL_MS)
    }
}
