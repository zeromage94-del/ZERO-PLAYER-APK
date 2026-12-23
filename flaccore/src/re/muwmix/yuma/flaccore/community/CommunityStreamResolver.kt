package re.muwmix.yuma.flaccore.community

import re.muwmix.yuma.flaccore.FlacLogger
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.streaming.FlacStreamUrl
import re.muwmix.yuma.flaccore.streaming.QbdlxStreamResolver

/**
 * Resolve faixas via provedores comunitários (MuSicX + Echo Music lossless-extension)
 * para o [re.muwmix.yuma.flaccore.streaming.FlacStreamRegistry].
 */
class CommunityStreamResolver(
    private val source: CommunityLosslessSource,
) {
    private val logger = FlacLogger(TAG)

    suspend fun resolve(
        query: TrackQuery,
        requestedQuality: Int,
        forDownload: Boolean = false,
    ): FlacStreamUrl? {
        if (!source.isEnabled()) return null
        val resolved =
            if (forDownload) source.resolveForDownload(query, requestedQuality)
            else source.resolveImmediate(query, requestedQuality)
        if (resolved == null) {
            logger.d("community resolver found no stream for '${query.title}'")
            return null
        }
        val now = System.currentTimeMillis()
        val expiresAtMs = QbdlxStreamResolver.expiresAtMs(resolved.url, now)
        return FlacStreamUrl(
            url = resolved.url,
            expiresAtMs = expiresAtMs,
            codec = resolved.codec,
            bitsPerSample = resolved.bitDepth.takeIf { it > 0 },
            sampleRateHz = resolved.sampleRateHz.takeIf { it > 0 },
            bitrateKbps = if (resolved.codec == "mp3") 320 else null,
            coverArtUrl = resolved.coverArtUrl?.takeIf(String::isNotBlank),
            origin = "$ORIGIN_PREFIX:${resolved.backend.id}",
            trackInfo = resolved.trackInfo,
        )
    }

    companion object {
        const val PROVIDER_ID = "community"
        private const val ORIGIN_PREFIX = "community"
        private const val TAG = "CommunityStreamResolver"
    }
}
