package re.muwmix.yuma.flaccore.qbdlx

import kotlinx.coroutines.CancellationException
import re.muwmix.yuma.flaccore.FlacConfig
import re.muwmix.yuma.flaccore.FlacLogger
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.qobuz.QobuzCandidateMatcher
import re.muwmix.yuma.flaccore.ratelimit.AggregatorRateLimiter
import re.muwmix.yuma.flaccore.streaming.FlacTrackInfo
import re.muwmix.yuma.flaccore.streaming.LosslessLookupException

data class QbdlxResolvedStream(
    val url: String,
    val codec: String,
    val bitDepth: Int,
    val sampleRateHz: Int,
    val confidence: Float,
    val coverArtUrl: String?,
    val sourceTrackId: String,
    val trackInfo: FlacTrackInfo? = null,
)

/**
 * Backed by the Qobuz catalog via the DIRECT Qobuz API
 * (MD5-signed requests + a rotating `X-User-Auth-Token` pool).
 * Searches, scores candidates with the shared [QobuzCandidateMatcher],
 * and resolves the best match to a signed Hi-Res FLAC URL.
 *
 * Token health is per-account (Qobuz bans accounts, not IPs), so this source
 * rotates across a pool ([QbdlxCredentialStore]) and persists dead tokens. The
 * [AggregatorRateLimiter] breaker is a per-source health signal — a dead token
 * (auth failure / `UserUnauthenticated` preview) must NOT trip it (it's a
 * credential problem, not a service-down problem), so those paths rotate
 * without reporting a failure.
 */
class QbdlxQobuzSource(
    private val apiClient: QbdlxApiClient,
    private val credentialStore: QbdlxCredentialStore,
    private val rateLimiter: AggregatorRateLimiter,
    private val config: FlacConfig,
    private val pins: QobuzPins = QobuzPins { null },
) {

    private val logger = FlacLogger(TAG)

    // Cache LRU em memória de correspondências (ISRC ou artista|título|duração -> faixa Qobuz).
    // Evita repetir chamadas track/search em retentativas, re-downloads e reprodução.
    private val searchCacheLock = Any()
    private val searchCache = object : LinkedHashMap<String, Pair<QbdlxTrack, Float>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<QbdlxTrack, Float>>?): Boolean =
            size > SEARCH_CACHE_MAX_SIZE
    }
    // Cache negativo curto (10 min) só quando TODAS as buscas retornaram HTTP 200 sem match:
    // evita gastar 3-4 tokens do rate limiter de novo em faixas inexistentes no Qobuz.
    private val searchMissCache = object : LinkedHashMap<String, Long>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > SEARCH_MISS_CACHE_MAX_SIZE
    }
    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    val id: String = SOURCE_ID

    /**
     * Streaming-only gate: same toggle + pool check as [isEnabled] but
     * WITHOUT the breaker — a user stream tap bypasses the breaker (see
     * [resolveImmediate]), so gating enablement on it would be inconsistent.
     * A disabled toggle still blocks streaming.
     */
    suspend fun isEnabledForStreaming(): Boolean =
        config.qbdlxEnabled() && config.qobuzEnabled() && !credentialStore.allDead()

    /**
     * User-initiated immediate resolve for the streaming path. Skips the
     * token bucket AND the breaker.
     *
     * null = o Qobuz respondeu e a faixa não está no catálogo. Erro ou limite da API vira
     * [LosslessLookupException], para a falta de resposta não ficar guardada como "faixa inexistente".
     */
    suspend fun resolveImmediate(
        query: TrackQuery,
        requestedQuality: Int? = null,
    ): QbdlxResolvedStream? {
        if (!isEnabledForStreaming()) return null
        val trace = LookupTrace()
        val resolved = resolveInternal(query, bypassRateLimit = true, requestedQuality = requestedQuality, trace = trace)
        if (resolved == null && trace.apiTrouble) {
            throw LosslessLookupException(LosslessLookupException.Kind.RETRY_LATER, "Qobuz rate limited or failing")
        }
        return resolved
    }

    /**
     * Resolve para download (faixa avulsa ou playlist inteira): passa SEMPRE pelo
     * [AggregatorRateLimiter] (token bucket + Retry-After + breaker). Lotes de centenas de faixas
     * nunca podem disparar rajadas contra o Qobuz da conta do usuário. Pausas curtas de 429 são
     * aguardadas. null = o Qobuz respondeu e a faixa não está no catálogo; limite, erro da API,
     * breaker aberto ou sessão vencida viram [LosslessLookupException].
     */
    suspend fun resolveForDownload(
        query: TrackQuery,
        requestedQuality: Int? = null,
    ): QbdlxResolvedStream? {
        if (!isEnabledForStreaming()) {
            val sessionExpired = config.qbdlxEnabled() && config.qobuzEnabled() && credentialStore.hasOnlyDeadCredentials()
            throw if (sessionExpired) {
                LosslessLookupException(LosslessLookupException.Kind.UNANSWERED, "every Qobuz session is expired")
            } else {
                LosslessLookupException(LosslessLookupException.Kind.DISABLED, "Qobuz is off or has no account")
            }
        }
        val trace = LookupTrace()
        val resolved = resolveInternal(query, bypassRateLimit = false, requestedQuality = requestedQuality, trace = trace)
        if (resolved == null && trace.apiTrouble) {
            throw LosslessLookupException(LosslessLookupException.Kind.RETRY_LATER, "Qobuz rate limited or failing")
        }
        if (resolved == null && trace.sessionsExhausted) {
            throw LosslessLookupException(LosslessLookupException.Kind.UNANSWERED, "Qobuz refused every session")
        }
        return resolved
    }

    /** Por que uma consulta terminou vazia: sem isto, um 429 era igual a "a faixa não existe". */
    private class LookupTrace {
        var apiTrouble = false
        var sessionsExhausted = false
    }

    /**
     * Faixas do catálogo para o usuário escolher à mão, sem o filtro do matcher: quem procura aqui já
     * sabe que a escolha automática errou. null = sem conta ou o Qobuz não respondeu.
     */
    suspend fun candidates(terms: List<String>): List<QbdlxTrack>? {
        if (!isEnabledForStreaming()) return null
        var token = credentialStore.activeToken() ?: return null
        val found = LinkedHashMap<Long, QbdlxTrack>()
        var answered = false
        val tried = mutableSetOf<String>()
        for (term in terms.filter { it.isNotBlank() }.take(MAX_CANDIDATE_TERMS)) {
            val tracks =
                try {
                    callLimited(bypassRateLimit = true) { apiClient.search(term, token, CANDIDATES_PER_TERM) }
                } catch (e: QbdlxAuthException) {
                    credentialStore.markDead(token)
                    tried += token
                    token = credentialStore.activeToken()?.takeUnless { it in tried } ?: break
                    null
                } ?: continue
            answered = true
            tracks.filter { it.streamable }.forEach { found.putIfAbsent(it.id, it) }
        }
        return if (answered) found.values.toList() else null
    }

    // ── Internals ───────────────────────────────────────────────────────

    private suspend fun resolveInternal(
        query: TrackQuery,
        bypassRateLimit: Boolean,
        requestedQuality: Int?,
        trace: LookupTrace = LookupTrace(),
    ): QbdlxResolvedStream? {
        val (track, conf, token) = search(query, bypassRateLimit, trace) ?: return null
        val formatId = requestedQuality ?: 27 // Default to Hi-Res if not specified
        return resolveFile(track, conf, token, formatId, bypassRateLimit, trace)
    }

    /**
     * Search + match. Returns the best candidate, its confidence, and the live
     * token that found it. Rotates on auth failure (dead token), bounded by the
     * live pool (each tried token is recorded; a repeat or an exhausted pool
     * ends the loop). Null when no token is live or nothing crosses threshold.
     */
    private suspend fun search(
        query: TrackQuery,
        bypassRateLimit: Boolean,
        trace: LookupTrace,
    ): Triple<QbdlxTrack, Float, String>? {
        var token = credentialStore.activeToken() ?: run {
            trace.sessionsExhausted = true
            return null
        }
        pins.trackFor(query)?.let { pinned ->
            logger.i("pinned '${query.title}' -> '${pinned.title}' (${pinned.duration}s)")
            return Triple(pinned, PINNED_CONFIDENCE, token)
        }
        val cacheKey = buildSearchCacheKey(query)
        synchronized(searchCacheLock) {
            searchCache[cacheKey]?.let { (cachedTrack, cachedConf) ->
                return Triple(cachedTrack, cachedConf, token)
            }
            val missedAt = searchMissCache[cacheKey]
            if (missedAt != null) {
                if (clockMs() - missedAt < SEARCH_MISS_TTL_MS) return null
                searchMissCache.remove(cacheKey)
            }
        }
        val tried = mutableSetOf<String>()
        var guard = 0
        while (guard++ < MAX_TOKEN_ATTEMPTS) {
            tried += token
            try {
                var hadApiError = false
                for (term in query.searchTerms()) {
                    val candidates = callLimited(bypassRateLimit) {
                        apiClient.search(term, token)
                    }
                    if (candidates == null) {
                        hadApiError = true
                        trace.apiTrouble = true
                        continue // api error / 429 / acquire-denied (already reported)
                    }
                    val match = candidates
                        .map { it to confidence(query, it) }
                        .filter { it.second >= QobuzCandidateMatcher.MIN_CONFIDENCE }
                        .maxByOrNull { it.second }
                    if (match != null) {
                        val t = match.first
                        trace.apiTrouble = false // o erro num termo anterior não importa mais
                        synchronized(searchCacheLock) {
                            searchMissCache.remove(cacheKey)
                            searchCache[cacheKey] = t to match.second
                        }
                        // Prova de que o áudio é a música pedida: pedido × escolhido, sem dados de conta.
                        logger.i(
                            "match '${query.title}' (${query.durationMs?.div(1000) ?: "?"}s) -> " +
                                "'${t.title}${t.version?.let { " [$it]" }.orEmpty()}' by '${t.performer?.name.orEmpty()}' " +
                                "(${t.duration}s) conf=${"%.2f".format(match.second)}",
                        )
                        return Triple(t, match.second, token)
                    }
                }
                if (!hadApiError) {
                    synchronized(searchCacheLock) { searchMissCache[cacheKey] = clockMs() }
                }
                return null // searched all terms, no match (search itself succeeded)
            } catch (e: QbdlxAuthException) {
                // Dead token, not a health failure: mark + rotate, don't trip breaker.
                logger.w("search auth-failed (${e.status}); marking token dead + rotating")
                credentialStore.markDead(token)
                token = credentialStore.activeToken()?.takeUnless { it in tried } ?: run {
                    trace.sessionsExhausted = true
                    return null
                }
            }
        }
        trace.sessionsExhausted = true
        return null
    }

    private fun buildSearchCacheKey(query: TrackQuery): String {
        val isrc = query.isrc?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (isrc != null) return "isrc:$isrc"
        return "txt:${query.artist.trim().lowercase()}|${query.title.trim().lowercase()}|${query.durationMs?.div(1000) ?: 0}"
    }

    /**
     * Resolve [track] to a signed FLAC URL, rotating tokens on death/region
     * lock. TokenDead → markDead + next live token (sticky-advance); RegionLocked →
     * iterate [QbdlxCredentialStore.tokensForRegion] (bounded). Bounded by the
     * tried-set + [MAX_TOKEN_ATTEMPTS].
     */
    private suspend fun resolveFile(
        track: QbdlxTrack,
        conf: Float,
        startToken: String,
        formatId: Int,
        bypassRateLimit: Boolean,
        trace: LookupTrace,
    ): QbdlxResolvedStream? {
        val tried = mutableSetOf<String>()
        var token: String? = startToken
        var guard = 0
        while (token != null && guard++ < MAX_TOKEN_ATTEMPTS) {
            if (!tried.add(token)) {
                token = credentialStore.activeToken()?.takeUnless { it in tried }
                continue
            }
            val outcome = resolveOnce(track, token, formatId, bypassRateLimit)
            when (outcome) {
                is Outcome.Resolved -> {
                    credentialStore.recordAlive(token)
                    return build(track, conf, outcome.ok)
                }
                Outcome.Dead -> {
                    credentialStore.markDead(token)
                    token = credentialStore.activeToken()?.takeUnless { it in tried }
                }
                // RegionLocked: the token is fine, the track just isn't licensed
                // for it — try region-matched tokens, don't mark anything dead.
                Outcome.Region -> return resolveRegion(track, conf, tried, formatId, bypassRateLimit, trace)
                Outcome.Abort -> { // rate-limit/api error, already reported
                    trace.apiTrouble = true
                    return null
                }
            }
        }
        trace.sessionsExhausted = true
        return null
    }

    private suspend fun resolveRegion(
        track: QbdlxTrack,
        conf: Float,
        tried: MutableSet<String>,
        formatId: Int,
        bypassRateLimit: Boolean,
        trace: LookupTrace,
    ): QbdlxResolvedStream? {
        // TrackQuery has no country today → null just yields bounded live tokens.
        for (rt in credentialStore.tokensForRegion(null)) {
            if (!tried.add(rt)) continue
            when (val outcome = resolveOnce(track, rt, formatId, bypassRateLimit)) {
                is Outcome.Resolved -> {
                    credentialStore.recordAlive(rt)
                    return build(track, conf, outcome.ok)
                }
                Outcome.Dead -> credentialStore.markDead(rt)
                Outcome.Region -> Unit // still locked on this token, try the next
                Outcome.Abort -> {
                    trace.apiTrouble = true
                    return null
                }
            }
        }
        return null
    }

    /** One getFileUrl attempt, translating exceptions + classification into an [Outcome]. */
    private suspend fun resolveOnce(
        track: QbdlxTrack,
        token: String,
        formatId: Int,
        bypassRateLimit: Boolean,
    ): Outcome {
        val result = try {
            callLimited(bypassRateLimit) { apiClient.getFileUrl(track.id, formatId, token) }
        } catch (e: QbdlxAuthException) {
            // 401 on getFileUrl is the same signal as a UserUnauthenticated body.
            return Outcome.Dead
        } ?: return Outcome.Abort
        return when (result) {
            is QbdlxResolveResult.Ok -> Outcome.Resolved(result)
            QbdlxResolveResult.TokenDead -> Outcome.Dead
            QbdlxResolveResult.RegionLocked -> Outcome.Region
        }
    }

    private sealed interface Outcome {
        data class Resolved(val ok: QbdlxResolveResult.Ok) : Outcome
        object Dead : Outcome
        object Region : Outcome
        object Abort : Outcome
    }

    private fun build(track: QbdlxTrack, conf: Float, ok: QbdlxResolveResult.Ok): QbdlxResolvedStream {
        val img = track.album?.image
        val art = img?.large ?: img?.thumbnail ?: img?.small
        return QbdlxResolvedStream(
            url = ok.url,
            codec = ok.codec,
            bitDepth = ok.bitDepth,
            sampleRateHz = ok.sampleRateHz,
            confidence = conf,
            coverArtUrl = art,
            sourceTrackId = track.id.toString(),
            trackInfo =
                FlacTrackInfo(
                    album = track.album?.title,
                    trackNumber = track.trackNumber,
                    discNumber = track.mediaNumber,
                    releaseDate = track.album?.releaseDate,
                    genre = track.album?.genre?.name,
                    isrc = track.isrc,
                ),
        )
    }

    private fun confidence(query: TrackQuery, candidate: QbdlxTrack): Float =
        QobuzCandidateMatcher.confidence(
            query = query,
            candTitle = candidate.title,
            candVersion = candidate.version,
            candArtist = candidate.performer?.name.orEmpty(),
            candIsrc = candidate.isrc,
            candDurationSec = candidate.duration,
            candStreamable = candidate.streamable,
        )

    /**
     * Wraps an API call with rate-limiter bookkeeping. Returns null on rate-limit denial / api
     * error (already reported). [QbdlxAuthException] is RETHROWN — token
     * rotation is the caller's concern and a dead token must not trip the
     * breaker.
     */
    private suspend fun <T> callLimited(
        bypassRateLimit: Boolean,
        block: suspend () -> T,
    ): T? {
        if (!bypassRateLimit && !rateLimiter.acquireWaiting(id)) return null
        return try {
            block().also { rateLimiter.reportSuccess(id) }
        } catch (e: QbdlxAuthException) {
            throw e // rotation concern; do NOT report (not a health failure)
        } catch (e: CancellationException) {
            throw e // never swallow cancellation as a failure
        } catch (e: QbdlxApiException) {
            when {
                e.status == 429 -> rateLimiter.reportRateLimited(id, e.retryAfterMs)
                e.status == 503 && e.retryAfterMs > 0L -> rateLimiter.reportRateLimited(id, e.retryAfterMs)
                else -> rateLimiter.reportFailure(id)
            }
            logger.w("qbdlx api call failed status=${e.status}")
            null
        } catch (e: Exception) {
            rateLimiter.reportFailure(id)
            logger.w("qbdlx call threw ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    companion object {
        const val SOURCE_ID = "qbdlx_qobuz"
        private const val TAG = "QbdlxSource" // no "Qobuz" — keeps the source out of shared logcat diagnostics

        /**
         * Hard ceiling on token rotations per phase. The tried-set is the real
         * terminator (a finite pool exhausts); this just bounds a misbehaving
         * credential store from spinning the retry loop.
         * ponytail: fixed cap; tried-set already guarantees termination.
         */
        private const val MAX_TOKEN_ATTEMPTS = 6
        private const val PINNED_CONFIDENCE = 1f
        private const val MAX_CANDIDATE_TERMS = 3
        private const val CANDIDATES_PER_TERM = 25
        private const val SEARCH_CACHE_MAX_SIZE = 1024
        private const val SEARCH_MISS_CACHE_MAX_SIZE = 512
        private const val SEARCH_MISS_TTL_MS = 10L * 60L * 1000L
    }
}
