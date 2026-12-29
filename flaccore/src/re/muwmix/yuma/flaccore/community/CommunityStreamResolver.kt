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
        // No download a própria fonte diz por que não respondeu (LosslessLookupException).
        if (!forDownload && !source.isEnabled()) return null
        val resolved =
            if (forDownload) source.resolveForDownload(query, requestedQuality)
            else source.resolveImmediate(query, requestedQuality)
        if (resolved == null) {
            logger.d("community resolver found no stream for '${query.title}'")
            return null
        }
        val now = System.currentTimeMillis()
        val expiresAtMs = resolved.expiresAtMs ?: QbdlxStreamResolver.expiresAtMs(resolved.url, now)
        val isLossy320 = resolved.codec.lowercase(java.util.Locale.ROOT) in LOSSY_320_CODECS
        return FlacStreamUrl(
            url = resolved.url,
            expiresAtMs = expiresAtMs,
            codec = resolved.codec,
            bitsPerSample = if (isLossy320) null else resolved.bitDepth.takeIf { it > 0 },
            sampleRateHz = resolved.sampleRateHz.takeIf { it > 0 },
            bitrateKbps = if (isLossy320) (resolved.bitrateKbps ?: 320) else null,
            coverArtUrl = resolved.coverArtUrl?.takeIf(String::isNotBlank),
            origin = "$ORIGIN_PREFIX:${resolved.backend.id}",
            trackInfo = resolved.trackInfo,
            contentLengthBytes = resolved.contentLengthBytes,
        )
    }

    /** Invalida grant em cache do Monochrome (ex.: quando o CDN recusou um link com HTTP 401/403). */
    fun invalidateMonochromeGrant(sourceTrackId: String? = null) {
        source.invalidateMonochromeGrant(sourceTrackId)
    }

    companion object {
        const val PROVIDER_ID = "community"
        private const val ORIGIN_PREFIX = "community"
        private const val TAG = "CommunityStreamResolver"
        private val LOSSY_320_CODECS = setOf("mp3", "m4a", "aac", "ogg", "opus")
    }
}
