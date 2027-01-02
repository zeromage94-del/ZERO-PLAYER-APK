package re.muwmix.yuma.flaccore.community

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import re.muwmix.yuma.flaccore.FlacLogger
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.qobuz.QobuzCandidateMatcher
import re.muwmix.yuma.flaccore.ratelimit.AggregatorRateLimiter
import re.muwmix.yuma.flaccore.streaming.FlacTrackInfo
import re.muwmix.yuma.flaccore.streaming.LosslessLookupException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class CommunityResolvedStream(
    val backend: CommunityBackend,
    val url: String,
    val codec: String,
    val bitDepth: Int,
    val sampleRateHz: Int,
    val confidence: Float,
    val coverArtUrl: String?,
    val sourceTrackId: String,
    val trackInfo: FlacTrackInfo? = null,
    /** Até quando o servidor disse que o link vale; null quando ele não disse. */
    val expiresAtMs: Long? = null,
    /** Tamanho total confirmado via HTTP 206 Content-Range (pula HEAD no motor de download). */
    val contentLengthBytes: Long? = null,
    /** Bitrate real informado pelo servidor/cabeçalho para faixas lossy (ex.: 320 ou 256 kbps). */
    val bitrateKbps: Int? = null,
)

/**
 * Motor comunitário lossless sem conta própria, reunindo:
 * - Monochrome (API oficial v2 em api.jukebox.work com 3 fontes internas, fallback de faixas
 *   equivalentes, retry lossless, report `/v2/report`, cache de grants e suporte a `q=high`)
 * - Servidores customizados (qobuz-rest-api, Monochrome Relay v2, Echo lossless-extension ou Qobuz-DL próprio)
 *
 * Mantém circuit breaker / cooldown automático por backend após 403/captcha/429/5xx, usa o mesmo
 * [QobuzCandidateMatcher] rigoroso do Zero Player (ISRC + título + artista + duração) e funciona em
 * conjunto com a conta própria do usuário (Qobuz Direto) via [re.muwmix.yuma.flaccore.streaming.FlacStreamRegistry].
 */
class CommunityLosslessSource(
    private val httpClient: OkHttpClient,
    private val config: CommunityLosslessConfig,
    private val rateLimiter: AggregatorRateLimiter,
    private val baseUrlOverrides: Map<CommunityBackend, String> = emptyMap(),
    private val monochromeWebCheck: MonochromeWebCheck? = null,
    private val monochromeSessionEndpoint: String = MONOCHROME_SESSION_ENDPOINT,
    private val monochromePlayUrl: String? =
        MONOCHROME_PLAY_URL.takeUnless { baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME) },
    private val useMonochromeV2: Boolean = !baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME),
) {
    private val logger = FlacLogger(TAG)
    private val json = sharedJson

    /** Cliente derivado (mesmo ConnectionPool/Dispatcher) com timeouts curtos para streaming interativo. */
    private val streamingHttpClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    internal var clockMs: () -> Long = { System.currentTimeMillis() }
    internal var monochromeLosslessRetryMs: Long = MONOCHROME_LOSSLESS_RETRY_MS
    internal var monochromeRetryDelayMs: Long = MONOCHROME_SEARCH_RETRY_BASE_MS
    internal var enableMonochromeReport: Boolean = !baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME)
    internal var enableMonochromeExplicitSourceRotation: Boolean = true

    private val cooldownUntilMs = ConcurrentHashMap<CommunityBackend, Long>()
    private val monochromeMirrorCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val monochromeMirrorCursor = java.util.concurrent.atomic.AtomicInteger(0)
    private val monochromeV2ConsecutiveErrors = java.util.concurrent.atomic.AtomicInteger(0)
    private val consecutiveFailures = ConcurrentHashMap<CommunityBackend, Int>()
    private val monochromeSessionMutex = Mutex()
    @Volatile
    private var monochromeFailedChecks = 0
    @Volatile
    private var monochromeLastFailedAtMs = 0L
    @Volatile
    private var monochromeRenewalRefusedAtMs = 0L

    /** Quanto a reprodução espera pela verificação do site antes de seguir sem FLAC. */
    internal var monochromeStreamingCheckWaitMs: Long = MONOCHROME_STREAMING_CHECK_WAIT_MS

    private class SessionCheck(val result: Deferred<String?>, val startedAtMs: Long)

    /**
     * A verificação depende de um toque da pessoa e pode demorar mais que a consulta que a abriu. Por isso
     * vive neste escopo: se a consulta desistir, a resposta ainda vira uma sessão para a próxima.
     */
    private val sessionCheckScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var runningSessionCheck: SessionCheck? = null
    internal val isCheckingSession: Boolean get() = runningSessionCheck?.result?.isActive == true

    /** Sessão que a rota nova não aceitou: não vale a pena perguntar de novo com ela. */
    @Volatile
    private var sessionRefusedByPlay: String? = null

    private val searchCacheLock = Any()
    private val searchCache = object : LinkedHashMap<String, List<CandidateTrack>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<CandidateTrack>>?): Boolean =
            size > SEARCH_CACHE_MAX
    }

    private data class CachedMonochromeGrant(
        val stream: CommunityResolvedStream,
        val cachedAtMs: Long,
    )

    private val monochromeGrantCacheLock = Any()
    private val monochromeGrantCache = object : LinkedHashMap<String, CachedMonochromeGrant>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedMonochromeGrant>?): Boolean =
            size > MONOCHROME_GRANT_CACHE_MAX
    }

    suspend fun isEnabled(): Boolean = config.losslessEnabled() && config.enabled()

    /** Como [resolveForDownload]: null só quando um servidor respondeu e a faixa não está lá. */
    suspend fun resolveImmediate(query: TrackQuery, requestedQuality: Int): CommunityResolvedStream? {
        if (!isEnabled()) return null
        return resolveInternal(query, requestedQuality, bypassRateLimit = true)
    }

    /** null = um servidor respondeu e a faixa não está lá; sem resposta confiável, [LosslessLookupException]. */
    suspend fun resolveForDownload(query: TrackQuery, requestedQuality: Int): CommunityResolvedStream? {
        if (!isEnabled()) throw LosslessLookupException(LosslessLookupException.Kind.DISABLED, "community source is off")
        return resolveInternal(query, requestedQuality, bypassRateLimit = false)
    }

    /** Limpa cooldowns manualmente (ex.: após usuário testar servidores). */
    fun resetCooldowns() {
        cooldownUntilMs.clear()
        monochromeMirrorCooldownUntilMs.clear()
        monochromeV2ConsecutiveErrors.set(0)
        consecutiveFailures.clear()
        monochromeFailedChecks = 0
        monochromeLastFailedAtMs = 0L
        monochromeRenewalRefusedAtMs = 0L
        invalidateMonochromeGrant(null)
    }

    /** Invalida grants do Monochrome em cache (por faixa ou todos). */
    fun invalidateMonochromeGrant(sourceTrackId: String? = null) {
        synchronized(monochromeGrantCacheLock) {
            if (sourceTrackId.isNullOrBlank()) {
                monochromeGrantCache.clear()
            } else {
                val it = monochromeGrantCache.entries.iterator()
                while (it.hasNext()) {
                    if (it.next().value.stream.sourceTrackId == sourceTrackId) it.remove()
                }
            }
        }
    }

    private suspend fun resolveInternal(
        query: TrackQuery,
        requestedQuality: Int,
        bypassRateLimit: Boolean,
    ): CommunityResolvedStream? {
        val selected = config.selectedBackend()
        val region = config.region().trim().uppercase(Locale.US).ifBlank { "US" }
        val customSpecs = parseCustomServerSpecs(config.customServerUrl(), config.customServerApiKey())

        val backendsToTry = buildBackendOrder(selected, customSpecs.firstOrNull()?.baseUrl, requestedQuality)
        if (backendsToTry.isEmpty()) return null

        var unanswered: String? = null
        val now = clockMs()
        for (backend in backendsToTry) {
            val blockedUntil = cooldownUntilMs[backend] ?: 0L
            if (blockedUntil > now) {
                unanswered = "${backend.id} in cooldown"
                logger.d("skipping ${backend.id} (cooldown ${(blockedUntil - now) / 1000}s)")
                continue
            }
            if (!bypassRateLimit && !rateLimiter.acquireWaiting(rateLimitKey(backend))) {
                unanswered = "${backend.id} rate limited"
                continue
            }
            val baseUrl = resolveBaseUrl(backend, customSpecs.firstOrNull()?.baseUrl) ?: continue
            val client = if (bypassRateLimit) streamingHttpClient else httpClient
            val resolved =
                try {
                    resolveWithBackend(
                        client = client,
                        backend = backend,
                        baseUrl = baseUrl,
                        customSpecs = customSpecs,
                        query = query,
                        requestedQuality = requestedQuality,
                        region = region,
                        bypassRateLimit = bypassRateLimit,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: BackendUnansweredException) {
                    unanswered = e.message ?: "${backend.id} unanswered"
                    null
                } catch (e: BackendTroubleException) {
                    unanswered = e.message ?: "${backend.id} error"
                    recordTrouble(backend, e.cooldownMs, e.message ?: "error", immediate = bypassRateLimit)
                    rateLimiter.reportFailure(rateLimitKey(backend))
                    null
                } catch (e: Exception) {
                    unanswered = e.message ?: e.javaClass.simpleName
                    recordTrouble(backend, DEFAULT_ERROR_COOLDOWN_MS, e.message ?: e.javaClass.simpleName, immediate = bypassRateLimit)
                    rateLimiter.reportFailure(rateLimitKey(backend))
                    null
                }

            if (resolved != null) {
                consecutiveFailures.remove(backend)
                cooldownUntilMs.remove(backend)
                rateLimiter.reportSuccess(rateLimitKey(backend))
                logger.i(
                    "${backend.id} served '${query.title}' (${resolved.codec} " +
                        "${resolved.bitrateKbps?.let { "${it}kbps" } ?: "${resolved.bitDepth}b/${resolved.sampleRateHz}Hz"})",
                )
                return resolved
            }
        }
        // Servidores comunitários caem com frequência: o app segue para a próxima fonte sem esperar por eles.
        if (unanswered != null) {
            throw LosslessLookupException(LosslessLookupException.Kind.UNANSWERED, unanswered)
        }
        return null
    }

    internal fun buildBackendOrder(
        selected: CommunityBackend,
        customUrl: String?,
        requestedQuality: Int = 27,
    ): List<CommunityBackend> {
        val wants320 = requestedQuality == MP3_320_QUALITY
        val monochromeSupports320 = useMonochromeV2 || monochromePlayUrl != null
        return when (selected) {
            CommunityBackend.AUTO -> buildList {
                if (!customUrl.isNullOrBlank()) add(CommunityBackend.CUSTOM)
                if (!wants320 || monochromeSupports320) addAll(CommunityBackend.AUTO_FAILOVER_ORDER)
            }
            CommunityBackend.MONOCHROME ->
                if (!wants320 || monochromeSupports320) listOf(CommunityBackend.MONOCHROME) else emptyList()
            CommunityBackend.CUSTOM -> if (!customUrl.isNullOrBlank()) listOf(CommunityBackend.CUSTOM) else emptyList()
        }
    }

    internal fun resolveBaseUrl(backend: CommunityBackend, customUrl: String?): String? {
        baseUrlOverrides[backend]?.let { raw ->
            return if (backend == CommunityBackend.MONOCHROME) raw.trim() else sanitizeBaseUrl(raw)
        }
        return if (backend == CommunityBackend.CUSTOM) customUrl else backend.defaultBaseUrl.takeIf(String::isNotBlank)
    }

    private suspend fun activeMonochromeSession(minMarginSec: Long = MONOCHROME_SESSION_MIN_MARGIN_SEC): String? {
        val token = config.monochromeSessionToken().trim()
        if (token.isEmpty()) return null
        val expiresSec = config.monochromeSessionExpiresSec()
        val nowSec = clockMs() / 1000L
        if (expiresSec > 0L && expiresSec <= nowSec + minMarginSec) return null
        return token
    }

    /**
     * Sessão para usar agora. Sem uma válida, abre a verificação do site e espera por ela: até o fim no
     * download, no máximo [monochromeStreamingCheckWaitMs] (contados da abertura) com [forStreaming].
     */
    internal suspend fun ensureMonochromeSession(forStreaming: Boolean): String? {
        // Sessão com folga > 30 min (mesma margem do cliente oficial monochrome-music/mobile): usa direto.
        activeMonochromeSession(MONOCHROME_SESSION_RENEW_MARGIN_SEC)?.let { return it }
        val stillValid = activeMonochromeSession(MONOCHROME_SESSION_MIN_MARGIN_SEC)
        // Sem webCheck disponível (ex.: teste/headless), usa enquanto ainda restar > 60s.
        val check = monochromeWebCheck ?: return stillValid
        val running = monochromeSessionMutex.withLock {
            activeMonochromeSession(MONOCHROME_SESSION_RENEW_MARGIN_SEC)?.let { return it }
            runningSessionCheck?.takeIf { it.result.isActive }
                ?: startSessionCheck(check, renewing = stillValid != null)
                ?: return stillValid
        }
        // A sessão atual ainda serve: a música não espera pela renovação.
        if (stillValid != null) return stillValid
        if (!forStreaming) return running.result.await()
        val elapsedMs = (clockMs() - running.startedAtMs).coerceAtLeast(0L)
        return withTimeoutOrNull((monochromeStreamingCheckWaitMs - elapsedMs).coerceAtLeast(0L)) { running.result.await() }
    }

    /** O servidor recusou [refused]: descarta só ela (outra consulta pode já ter salvo uma nova) e pede outra. */
    private suspend fun renewRefusedSession(refused: String?, forStreaming: Boolean): String? {
        if (config.monochromeSessionToken().trim() == refused.orEmpty().trim()) config.clearMonochromeSession()
        return ensureMonochromeSession(forStreaming)
    }

    private fun startSessionCheck(check: MonochromeWebCheck, renewing: Boolean): SessionCheck? {
        // Com o app em segundo plano não há a quem perguntar: não conta como recusa.
        if (!check.canAsk()) {
            logger.d("monochrome web check needs the app on screen")
            return null
        }
        val now = clockMs()
        val restMs =
            if (renewing) {
                MONOCHROME_RENEWAL_REST_MS
            } else {
                MONOCHROME_CHECK_REST_MS[monochromeFailedChecks.coerceAtMost(MONOCHROME_CHECK_REST_MS.lastIndex)]
            }
        if (now - (if (renewing) monochromeRenewalRefusedAtMs else monochromeLastFailedAtMs) < restMs) {
            logger.d("monochrome web check resting (${restMs / 1000}s after $monochromeFailedChecks failures)")
            return null
        }
        logger.i(if (renewing) "proactively renewing Monochrome session (<30m left)" else "starting Monochrome web check")
        return SessionCheck(sessionCheckScope.async { runSessionCheck(check, renewing) }, now)
            .also { runningSessionCheck = it }
    }

    private suspend fun runSessionCheck(check: MonochromeWebCheck, renewing: Boolean): String? {
        val exchanged =
            try {
                check.run(MONOCHROME_CHALLENGE_URL, TURNSTILE_FIELD)
                    ?.takeIf(String::isNotBlank)
                    ?.let { exchangeMonochromeSession(httpClient, it, monochromeSessionEndpoint) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w("monochrome web check failed: ${e.message}")
                null
            }
        if (exchanged == null) {
            if (renewing) {
                monochromeRenewalRefusedAtMs = clockMs()
            } else {
                monochromeFailedChecks++
                monochromeLastFailedAtMs = clockMs()
            }
            logger.w("monochrome web check cancelled, unanswered or not accepted")
            return null
        }
        monochromeFailedChecks = 0
        config.saveMonochromeSession(exchanged.session, exchanged.expiresSec)
        logger.i("monochrome session active (expires in ${(exchanged.expiresSec - clockMs() / 1000L).coerceAtLeast(0L)}s)")
        return exchanged.session
    }

    private suspend fun resolveWithBackend(
        client: OkHttpClient,
        backend: CommunityBackend,
        baseUrl: String,
        customSpecs: List<CustomServerSpec>,
        query: TrackQuery,
        requestedQuality: Int,
        region: String,
        bypassRateLimit: Boolean,
    ): CommunityResolvedStream? = withContext(Dispatchers.IO) {
        when (backend) {
            CommunityBackend.CUSTOM -> {
                val specs = customSpecs.ifEmpty { listOf(CustomServerSpec(baseUrl, config.customServerApiKey().takeIf(String::isNotBlank))) }
                var failure: Throwable? = null
                for (spec in specs) {
                    val resolved =
                        try {
                            resolveQobuzDlStyle(client, backend, spec.baseUrl, spec.apiKey, query, requestedQuality, region)
                                ?: resolveRelayQobuzRestOrEchoCustom(client, spec.baseUrl, spec.apiKey, query, requestedQuality)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            failure = t
                            null
                        }
                    if (resolved != null) return@withContext resolved
                }
                failure?.let { throw BackendUnansweredException("custom server failed: ${it.message}") }
                null
            }

            CommunityBackend.MONOCHROME ->
                resolveMonochrome(client, baseUrl, query, requestedQuality, bypassRateLimit)
            CommunityBackend.AUTO -> null
        }
    }

    /**
     * Compatível numa única chamada `/search` com:
     * - Monochrome Relay (`X-Relay-Client: relay/2`, `/search` -> `data` + `/s/{id}?q=flac|320`)
     * - `qobuz-rest-api` / SpotiFLAC self-hosted (`/search?q=...&type=tracks` -> `tracks.items` +
     *   `/download-url/{id}?quality=hi96|hi24|flac|mp3` com header opcional `X-API-Key`)
     * - Echo lossless-extension (`/search` -> `tracks[]` + `/stream/{id}`)
     */
    private suspend fun resolveRelayQobuzRestOrEchoCustom(
        client: OkHttpClient,
        baseUrl: String,
        apiKey: String?,
        query: TrackQuery,
        requestedQuality: Int,
    ): CommunityResolvedStream? {
        val origin = baseUrl.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}${if (it.port != 80 && it.port != 443) ":${it.port}" else ""}" }
            ?: return null
        val qualityParam = when (requestedQuality) {
            5 -> "320"
            6 -> "LOSSLESS"
            else -> "HI_RES_LOSSLESS"
        }
        var detectedKind = CustomSearchProtocol.ECHO
        val track = findCandidate(CommunityBackend.CUSTOM, query) { term ->
            val url = "$baseUrl/search".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("q", term)
                ?.addQueryParameter("type", "tracks")
                ?.addQueryParameter("n", "8")
                ?.addQueryParameter("limit", "10")
                ?.addQueryParameter("quality", qualityParam)
                ?.build()
                ?: return@findCandidate emptyList()
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("X-Relay-Client", "relay/2")
                .apply { if (!apiKey.isNullOrBlank()) header("X-API-Key", apiKey) }
                .build()
            val root = executeJson(client, req, CommunityBackend.CUSTOM) ?: return@findCandidate emptyList()
            val relayRows = root.optArray("data")
            if (relayRows != null) {
                detectedKind = CustomSearchProtocol.RELAY
                return@findCandidate relayRows.mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val id = obj.optString("id") ?: return@mapNotNull null
                    val title = obj.optString("title")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
                    val artist = obj.optString("artist").orEmpty()
                        .split(RELAY_ARTIST_JOIN)
                        .joinToString(", ") { it.trim() }
                    val durationRaw = obj.optInt("duration") ?: 0
                    val durationSec = if (durationRaw > 10_000) durationRaw / 1000 else durationRaw
                    ParsedCandidate(
                        id = id,
                        title = title,
                        version = null,
                        artist = artist,
                        isrc = obj.optString("isrc"),
                        durationSec = durationSec,
                        streamable = true,
                        bitDepth = 16,
                        samplingRateKhz = 44.1,
                        coverArtUrl = null,
                        trackInfo = FlacTrackInfo(album = obj.optString("album")?.takeIf(String::isNotBlank), isrc = obj.optString("isrc")),
                    )
                }
            }
            val qobuzRestItems = root.optObject("tracks")?.optArray("items")
            if (qobuzRestItems != null) {
                detectedKind = CustomSearchProtocol.QOBUZ_REST_API
                return@findCandidate parseQobuzItems(qobuzRestItems)
            }
            val echoItems = root.optArray("tracks") ?: return@findCandidate emptyList()
            detectedKind = CustomSearchProtocol.ECHO
            echoItems.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val id = obj.optString("id") ?: obj.optString("trackId") ?: return@mapNotNull null
                val title = obj.optString("title")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
                val artist = obj.optString("artist")
                    ?: obj.optObject("artist")?.optString("name")
                    ?: obj.optArray("artistNames")?.mapNotNull { (it as? JsonPrimitive)?.content }?.joinToString(", ")
                    ?: ""
                val durationRaw = obj.optInt("duration") ?: 0
                val durationSec = if (durationRaw > 3600) durationRaw / 1000 else durationRaw
                ParsedCandidate(
                    id = id,
                    title = title,
                    version = null,
                    artist = artist,
                    isrc = obj.optString("isrc"),
                    durationSec = durationSec,
                    streamable = true,
                    bitDepth = 16,
                    samplingRateKhz = 44.1,
                    coverArtUrl = obj.optString("artworkURL") ?: obj.optString("artwork"),
                    trackInfo = FlacTrackInfo(album = obj.optString("album"), isrc = obj.optString("isrc")),
                )
            }
        } ?: return null

        if (detectedKind == CustomSearchProtocol.QOBUZ_REST_API) {
            return resolveQobuzRestDownloadUrl(client, baseUrl, apiKey, track, requestedQuality)
        }

        if (detectedKind == CustomSearchProtocol.RELAY) {
            val wants320 = requestedQuality == MP3_320_QUALITY
            val probeUrl = "$baseUrl/s/${track.id}".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("q", if (wants320) "320" else "flac")
                ?.build()
                ?: return null
            val probeReq = Request.Builder()
                .url(probeUrl)
                .get()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("X-Relay-Client", "relay/2")
                .header("Range", "bytes=0-41")
                .apply { if (!apiKey.isNullOrBlank()) header("X-API-Key", apiKey) }
                .build()
            return try {
                executeCancellable(client, probeReq) { resp, call ->
                    if (!resp.isSuccessful) return@executeCancellable null
                    val streamLink = resp.header("X-Relay-Stream")?.takeIf { it.startsWith("$origin/") } ?: return@executeCancellable null
                    val totalBytes = parseContentLengthFromProbe(resp.code, resp.header("Content-Range"), resp.header("Content-Length"))
                    val head = readPrefixBytes(resp.body, 42)
                    if (resp.code == 200) call.cancel()
                    if (wants320) {
                        val lossyCodec = sniffLossyAudioCodec(head) ?: return@executeCancellable null
                        val durationSec = track.durationSec.takeIf { it > 0 }
                            ?: query.durationMs?.div(1000L)?.toInt()?.takeIf { it > 0 }
                        val acceptedBitrate = validateHighQualityLossy(
                            codec = lossyCodec,
                            contentLengthBytes = totalBytes,
                            durationSec = durationSec,
                        ) ?: return@executeCancellable null
                        CommunityResolvedStream(
                            backend = CommunityBackend.CUSTOM,
                            url = streamLink,
                            codec = lossyCodec,
                            bitDepth = 16,
                            sampleRateHz = 44_100,
                            confidence = track.confidence,
                            coverArtUrl = track.coverArtUrl,
                            sourceTrackId = track.id,
                            trackInfo = track.trackInfo,
                            contentLengthBytes = totalBytes,
                            bitrateKbps = acceptedBitrate,
                        )
                    } else {
                        val flacInfo = FlacStreamHeaderInfo.parse(head) ?: return@executeCancellable null
                        CommunityResolvedStream(
                            backend = CommunityBackend.CUSTOM,
                            url = streamLink,
                            codec = "flac",
                            bitDepth = flacInfo.bitsPerSample,
                            sampleRateHz = flacInfo.sampleRateHz,
                            confidence = track.confidence,
                            coverArtUrl = track.coverArtUrl,
                            sourceTrackId = track.id,
                            trackInfo = track.trackInfo,
                            contentLengthBytes = totalBytes,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        val streamReqUrl = "$baseUrl/stream/${track.id}".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("quality", qualityParam)
            ?.build()
            ?: return null
        val req = Request.Builder()
            .url(streamReqUrl)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", BROWSER_USER_AGENT)
            .apply { if (!apiKey.isNullOrBlank()) header("X-API-Key", apiKey) }
            .build()
        val body = executeJson(client, req, CommunityBackend.CUSTOM) ?: return null
        val streamUrl = body.optString("url") ?: return null
        if (!isAllowedStreamUrl(streamUrl)) return null
        val fmt = body.optString("format").orEmpty().lowercase(Locale.US)
        val codec = if (requestedQuality == 5 || fmt.contains("mp3")) "mp3" else "flac"
        return CommunityResolvedStream(
            backend = CommunityBackend.CUSTOM,
            url = streamUrl,
            codec = codec,
            bitDepth = if (codec == "mp3") 16 else (track.bitDepth ?: 16),
            sampleRateHz = 44_100,
            confidence = track.confidence,
            coverArtUrl = track.coverArtUrl,
            sourceTrackId = track.id,
            trackInfo = track.trackInfo,
            bitrateKbps = if (codec == "mp3") 320 else null,
        )
    }

    /**
     * Resolve stream via `qobuz-rest-api` (padrão self-hosted usado nas extensões do SpotiFLAC):
     * `GET {baseUrl}/download-url/{trackId}?quality=hi96|hi24|flac|mp3` com header opcional `X-API-Key`.
     */
    private suspend fun resolveQobuzRestDownloadUrl(
        client: OkHttpClient,
        baseUrl: String,
        apiKey: String?,
        track: CandidateTrack,
        requestedQuality: Int,
    ): CommunityResolvedStream? {
        for (qualityName in qobuzRestQualityFallbackOrder(requestedQuality)) {
            val url = "$baseUrl/download-url/".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addPathSegment(track.id)
                ?.addQueryParameter("quality", qualityName)
                ?.build()
                ?: continue
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .apply { if (!apiKey.isNullOrBlank()) header("X-API-Key", apiKey) }
                .build()
            val body = executeJson(client, req, CommunityBackend.CUSTOM) ?: continue
            val streamUrl = body.optString("url") ?: body.optObject("data")?.optString("url")
            if (streamUrl.isNullOrBlank() || !isAllowedStreamUrl(streamUrl)) continue
            val formatId = body.optInt("format_id")
            val mimeType = body.optString("mime_type").orEmpty().lowercase(Locale.US)
            val isMp3 = qualityName == "mp3" || formatId == MP3_320_QUALITY ||
                mimeType.contains("mpeg") || mimeType.contains("mp3")
            if (requestedQuality != MP3_320_QUALITY && isMp3) continue
            val bitDepth = body.optInt("bit_depth") ?: track.bitDepth ?: if (qualityName.startsWith("hi")) 24 else 16
            val samplingRateKhz = body.optDouble("sampling_rate") ?: track.samplingRateKhz
            val sampleRateHz = samplingRateKhz?.takeIf { it > 0.0 }?.let { (it * 1000.0).toInt() } ?: 44_100
            val fileSize = body.optLong("file_size")?.takeIf { it > 0L }
            return CommunityResolvedStream(
                backend = CommunityBackend.CUSTOM,
                url = streamUrl,
                codec = if (isMp3) "mp3" else "flac",
                bitDepth = if (isMp3) 16 else bitDepth,
                sampleRateHz = sampleRateHz,
                confidence = track.confidence,
                coverArtUrl = track.coverArtUrl,
                sourceTrackId = track.id,
                trackInfo = track.trackInfo,
                contentLengthBytes = fileSize,
                bitrateKbps = if (isMp3) 320 else null,
            )
        }
        return null
    }

    private suspend fun resolveQobuzDlStyle(
        client: OkHttpClient,
        backend: CommunityBackend,
        baseUrl: String,
        apiKey: String?,
        query: TrackQuery,
        requestedQuality: Int,
        region: String,
    ): CommunityResolvedStream? {
        val track = try {
            findCandidate(backend, query) { term ->
                val url = "$baseUrl/api/get-music".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("q", term)
                    ?.addQueryParameter("offset", "0")
                    ?.build()
                    ?: return@findCandidate emptyList()
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Accept", "application/json")
                    .header("User-Agent", BROWSER_USER_AGENT)
                    .header("Referer", "$baseUrl/")
                    .header("Token-Country", region)
                    .apply { if (!apiKey.isNullOrBlank()) header("X-API-Key", apiKey) }
                    .build()
                val root = executeJson(client, req, backend, failFastOnNotFound = true) ?: return@findCandidate emptyList()
                if (root.optBoolean("success") == false) {
                    val err = root.optString("error").orEmpty()
                    if (err.contains("captcha", ignoreCase = true)) {
                        throw BackendTroubleException("captcha required", CAPTCHA_COOLDOWN_MS)
                    }
                    return@findCandidate emptyList()
                }
                val items = root.optObject("data")?.optObject("tracks")?.optArray("items") ?: return@findCandidate emptyList()
                parseQobuzItems(items)
            }
        } catch (_: EndpointNotSupportedException) {
            return null
        } ?: return null

        for (quality in qualityFallbackOrder(requestedQuality)) {
            val url = "$baseUrl/api/download-music".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("track_id", track.id)
                ?.addQueryParameter("quality", quality.toString())
                ?.build()
                ?: continue
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Origin", baseUrl)
                .header("Referer", "$baseUrl/")
                .header("Token-Country", region)
                .apply { if (!apiKey.isNullOrBlank()) header("X-API-Key", apiKey) }
                .build()
            val root = executeJson(client, req, backend) ?: continue
            if (root.optBoolean("success") == false) {
                val err = root.optString("error").orEmpty()
                if (err.contains("captcha", ignoreCase = true)) {
                    throw BackendTroubleException("captcha required", CAPTCHA_COOLDOWN_MS)
                }
                continue
            }
            val data = root.optObject("data")
            val streamUrl = data?.optString("url") ?: root.optString("url")
            if (streamUrl.isNullOrBlank() || !isAllowedStreamUrl(streamUrl)) continue
            val bitDepth = data?.optInt("bit_depth") ?: root.optInt("bit_depth") ?: track.bitDepth ?: if (quality >= 7) 24 else 16
            val samplingRateKhz = data?.optDouble("sampling_rate") ?: root.optDouble("sampling_rate") ?: track.samplingRateKhz
            val sampleRateHz = samplingRateKhz?.takeIf { it > 0.0 }?.let { (it * 1000.0).toInt() } ?: 44_100
            val codec = if (quality == 5) "mp3" else "flac"
            return CommunityResolvedStream(
                backend = backend,
                url = streamUrl,
                codec = codec,
                bitDepth = if (codec == "mp3") 16 else bitDepth,
                sampleRateHz = sampleRateHz,
                confidence = track.confidence,
                coverArtUrl = track.coverArtUrl,
                sourceTrackId = track.id,
                trackInfo = track.trackInfo,
                bitrateKbps = if (codec == "mp3") 320 else null,
            )
        }
        return null
    }

    private suspend fun resolveMonochrome(
        client: OkHttpClient,
        baseUrl: String,
        query: TrackQuery,
        requestedQuality: Int,
        bypassRateLimit: Boolean,
    ): CommunityResolvedStream? {
        val wants320 = requestedQuality == MP3_320_QUALITY
        if (useMonochromeV2) {
            val v2Root = baseUrlOverrides[CommunityBackend.MONOCHROME]?.let(::sanitizeBaseUrl) ?: MONOCHROME_API_ROOT
            val now = clockMs()
            val v2Blocked = (monochromeMirrorCooldownUntilMs[v2Root] ?: 0L) > now
            if (!v2Blocked) {
                when (val v2 = resolveMonochromeV2(client, v2Root, query, requestedQuality, bypassRateLimit)) {
                    is MonochromeV2Result.Found -> return v2.stream
                    MonochromeV2Result.NotAvailable -> return null
                    is MonochromeV2Result.Unanswered -> {
                        if (wants320 || baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME) || !v2.shouldTryLegacy) {
                            throw BackendUnansweredException(v2.reason)
                        }
                        logger.w("monochrome v2 ($v2Root) unavailable (${v2.reason}); falling back to legacy mirrors")
                    }
                }
            } else if (wants320 || baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME)) {
                throw BackendUnansweredException("monochrome v2 in cooldown")
            }
        }
        if (wants320) return null

        val allMirrors =
            if (baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME)) {
                parseCustomServerUrls(baseUrl).ifEmpty { listOfNotNull(sanitizeBaseUrl(baseUrl)) }
            } else {
                MONOCHROME_LEGACY_MIRROR_URLS
            }
        if (allMirrors.isEmpty()) return null

        val now = clockMs()
        val healthyRaw = allMirrors.filter { (monochromeMirrorCooldownUntilMs[it] ?: 0L) <= now }
            .ifEmpty { allMirrors }
        val healthyMirrors =
            if (healthyRaw.size > 1) {
                val offset = Math.floorMod(monochromeMirrorCursor.getAndIncrement(), healthyRaw.size)
                healthyRaw.drop(offset) + healthyRaw.take(offset)
            } else {
                healthyRaw
            }

        var matchedTrack: CandidateTrack? = null
        var searchMirror: String? = null
        for (mirror in healthyMirrors) {
            var mirrorRespondedOk = false
            val found =
                try {
                    findCandidate(CommunityBackend.MONOCHROME, query) { term ->
                        val urlBuilder = "$mirror/search/tracks".toHttpUrlOrNull()
                            ?.newBuilder()
                            ?.addQueryParameter("q", term)
                            ?.addQueryParameter("limit", "15")
                            ?: return@findCandidate emptyList()
                        val req = Request.Builder()
                            .url(urlBuilder.build())
                            .get()
                            .header("Accept", "application/json")
                            .header("User-Agent", DESKTOP_USER_AGENT)
                            .build()
                        val root = executeMonochromeSearchJson(client, req)
                        mirrorRespondedOk = true
                        val items = root.optArray("tracks") ?: return@findCandidate emptyList()
                        parseMonochromeTrackItems(items)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    monochromeMirrorCooldownUntilMs[mirror] = clockMs() + MONOCHROME_MIRROR_COOLDOWN_MS
                    logger.w("monochrome search mirror $mirror failed (${e.message}); trying next mirror")
                    continue
                }
            if (found != null) {
                monochromeMirrorCooldownUntilMs.remove(mirror)
                matchedTrack = found
                searchMirror = mirror
                break
            }
            if (mirrorRespondedOk) {
                return null
            }
        }
        val track = matchedTrack ?: throw BackendUnansweredException("no monochrome mirror answered the search")

        val orderedStreamMirrors = buildList {
            if (searchMirror != null) add(searchMirror)
            for (m in healthyMirrors) {
                if (m != searchMirror) add(m)
            }
        }
        val isProtectedMonochromeHost = orderedStreamMirrors.any(::isProtectedMonochromeHost)
        var sessionToken = if (isProtectedMonochromeHost) {
            ensureMonochromeSession(forStreaming = bypassRateLimit) ?: throw BackendUnansweredException("no monochrome session")
        } else {
            activeMonochromeSession()
        }
        var refreshedSessionOnce = false
        var askedOtherSources = false

        for (mirror in orderedStreamMirrors) {
            var attempt = 0
            while (attempt < 2) {
                val streamUrl = "$mirror/track/".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addPathSegment(track.id)
                    ?.apply { if (!sessionToken.isNullOrBlank()) addQueryParameter("s", sessionToken) }
                    ?.build()
                    ?.toString()
                    ?: break
                if (!isAllowedStreamUrl(streamUrl)) break

                val headReq = Request.Builder()
                    .url(streamUrl)
                    .get()
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .header("Range", "bytes=0-41")
                    .build()
                val probe =
                    try {
                        executeCancellable(client, headReq) { resp, call ->
                            val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                            val contentType = resp.header("Content-Type").orEmpty()
                            val totalBytes = parseContentLengthFromProbe(resp.code, resp.header("Content-Range"))
                            val head =
                                if (resp.isSuccessful) {
                                    readPrefixBytes(resp.body, 42).also { if (resp.code == 200) call.cancel() }
                                } else {
                                    null
                                }
                            MonochromeProbeResponse(resp.code, retryAfter, contentType, head, totalBytes)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                if (probe == null) {
                    monochromeMirrorCooldownUntilMs[mirror] = clockMs() + MONOCHROME_MIRROR_COOLDOWN_MS
                    logger.w("monochrome stream mirror $mirror unreachable; trying next mirror")
                    break
                }

                val code = probe.code
                val retryAfter = probe.retryAfterSec
                val headBytes = probe.headBytes
                if (code in 200..299 && headBytes != null) {
                    val flacInfo = FlacStreamHeaderInfo.parse(headBytes)
                    if (flacInfo == null) {
                        val isTextualChallenge =
                            probe.contentType.contains("html", ignoreCase = true) ||
                                probe.contentType.contains("json", ignoreCase = true)
                        if (isTextualChallenge && attempt == 0 && !refreshedSessionOnce && isProtectedMonochromeHost) {
                            refreshedSessionOnce = true
                            logger.w(
                                "monochrome ($mirror) returned HTTP $code (${probe.contentType}) instead of FLAC for '${query.title}'; refreshing session",
                            )
                            sessionToken = renewRefusedSession(sessionToken, forStreaming = bypassRateLimit) ?: throw BackendUnansweredException("no monochrome session")
                            attempt++
                            continue
                        }
                        val magic = headBytes.take(4).joinToString("") { "%02x".format(it) }
                        logger.w(
                            "monochrome stream from $mirror for '${query.title}' is not valid FLAC header " +
                                "(ct=${probe.contentType.ifBlank { "?" }}, len=${headBytes.size}, magic=$magic)",
                        )
                        if (probe.contentType.startsWith("audio/", ignoreCase = true)) {
                            if (!askedOtherSources) {
                                askedOtherSources = true
                                playFromOtherSources(client, track, query, sessionToken)?.let { return it }
                            }
                        } else {
                            monochromeMirrorCooldownUntilMs[mirror] = clockMs() + MONOCHROME_MIRROR_COOLDOWN_MS
                        }
                        break
                    }
                    monochromeMirrorCooldownUntilMs.remove(mirror)
                    return CommunityResolvedStream(
                        backend = CommunityBackend.MONOCHROME,
                        url = streamUrl,
                        codec = "flac",
                        bitDepth = flacInfo.bitsPerSample,
                        sampleRateHz = flacInfo.sampleRateHz,
                        confidence = track.confidence,
                        coverArtUrl = track.coverArtUrl,
                        sourceTrackId = track.id,
                        trackInfo = track.trackInfo,
                        contentLengthBytes = probe.contentLengthBytes,
                    )
                }
                if (code == 401 && attempt == 0 && !refreshedSessionOnce) {
                    refreshedSessionOnce = true
                    logger.w("monochrome ($mirror) returned 401; clearing session and requesting fresh check")
                    sessionToken = renewRefusedSession(sessionToken, forStreaming = bypassRateLimit) ?: throw BackendUnansweredException("no monochrome session")
                    attempt++
                    continue
                }
                if (code == 429 || code >= 500 || code == 403) {
                    val cooldown = if (code == 429 && retryAfter != null) {
                        (retryAfter.coerceIn(5L, 180L) * 1000L)
                    } else {
                        MONOCHROME_MIRROR_COOLDOWN_MS
                    }
                    monochromeMirrorCooldownUntilMs[mirror] = clockMs() + cooldown
                    logger.w("monochrome stream mirror $mirror returned HTTP $code; rotating to next mirror")
                    break
                }
                logger.w("monochrome stream probe failed HTTP $code on $mirror for '${query.title}'")
                return null
            }
        }
        throw BackendUnansweredException("no monochrome mirror delivered the stream")
    }

    /**
     * Protocolo oficial atual do Monochrome (`api.jukebox.work` — paridade com `monochrome-music/mobile`):
     * 1. `GET /catalog/search?q=...` com retry curto em 429/502-504 (sem cooldown punitivo) e captura
     *    de até 3 faixas equivalentes (mesmo ISRC ou mesma duração ±3s);
     * 2. Cache de grants válidos (`exp` com margem de 10 min / TTL 20 min);
     * 3. `GET /v2/play/{trackId}?q=lossless|high&s={session}` com retry `&failed={rid}`, refresh
     *    automático em 401/`SESSION_REQUIRED`, rotação explícita `only=newapi|fallback|fallback2`,
     *    `LOSSLESS_RETRY` (3s) quando vier lossy transitório e telemetria assíncrona `/v2/report/{rid}`.
     */
    private suspend fun resolveMonochromeV2(
        client: OkHttpClient,
        v2Root: String,
        query: TrackQuery,
        requestedQuality: Int,
        bypassRateLimit: Boolean,
    ): MonochromeV2Result {
        val wants320 = requestedQuality == MP3_320_QUALITY
        val qualityParam = if (wants320) "high" else "lossless"
        var searchRespondedOk = false
        val matchedTracks =
            try {
                findCandidates(
                    backend = CommunityBackend.MONOCHROME,
                    query = query,
                    maxCount = MONOCHROME_MAX_CANDIDATE_TRACKS,
                ) { term ->
                    val url = "$v2Root/catalog/search".toHttpUrlOrNull()
                        ?.newBuilder()
                        ?.addQueryParameter("q", term)
                        ?.build()
                        ?: return@findCandidates emptyList()
                    val req = Request.Builder()
                        .url(url)
                        .get()
                        .header("Accept", "application/json")
                        .header("User-Agent", DESKTOP_USER_AGENT)
                        .build()
                    val root = executeMonochromeCatalogSearch(client, req, bypassRateLimit)
                    searchRespondedOk = true
                    val items = root.optArray("tracks") ?: return@findCandidates emptyList()
                    parseMonochromeTrackItems(items)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recordMonochromeV2TransportError(v2Root)
                logger.w("monochrome v2 search failed on $v2Root (${e.message})")
                return MonochromeV2Result.Unanswered("monochrome v2 search failed: ${e.message}", shouldTryLegacy = true)
            }

        val candidates = filterEquivalentCandidates(matchedTracks)
        if (candidates.isEmpty()) {
            return if (searchRespondedOk) {
                MonochromeV2Result.NotAvailable
            } else {
                MonochromeV2Result.Unanswered("monochrome v2 search produced no response", shouldTryLegacy = true)
            }
        }

        monochromeV2ConsecutiveErrors.set(0)
        monochromeMirrorCooldownUntilMs.remove(v2Root)

        // Cache hit imediato para qualquer faixa equivalente já resolvida nesta janela.
        for (candidate in candidates) {
            getCachedMonochromeGrant(v2Root, candidate.id, qualityParam)?.let { cached ->
                logger.d("monochrome v2 grant cache hit for '${query.title}' (${candidate.id}, q=$qualityParam)")
                return MonochromeV2Result.Found(cached)
            }
        }

        val isProtected = isProtectedMonochromeHost(v2Root)
        var sessionToken = if (isProtected) {
            ensureMonochromeSession(forStreaming = bypassRateLimit) ?: return MonochromeV2Result.Unanswered("no monochrome session", shouldTryLegacy = false)
        } else {
            activeMonochromeSession()
        }

        for ((candidateIdx, track) in candidates.withIndex()) {
            val outcome = resolveMonochromeV2Track(
                client = client,
                v2Root = v2Root,
                track = track,
                query = query,
                wants320 = wants320,
                qualityParam = qualityParam,
                bypassRateLimit = bypassRateLimit,
                initialSession = sessionToken,
                onSessionUpdated = { updated -> sessionToken = updated },
            )
            when (outcome) {
                is MonochromeV2Result.Found -> {
                    putCachedMonochromeGrant(v2Root, track.id, qualityParam, outcome.stream)
                    return outcome
                }
                is MonochromeV2Result.Unanswered -> return outcome
                MonochromeV2Result.NotAvailable -> {
                    if (candidateIdx + 1 < candidates.size) {
                        logger.i(
                            "monochrome v2 retrying equivalent track #${candidateIdx + 2}/${candidates.size} " +
                                "for '${query.title}' (${candidates[candidateIdx + 1].id})",
                        )
                    }
                }
            }
        }
        return MonochromeV2Result.NotAvailable
    }

    private suspend fun resolveMonochromeV2Track(
        client: OkHttpClient,
        v2Root: String,
        track: CandidateTrack,
        query: TrackQuery,
        wants320: Boolean,
        qualityParam: String,
        bypassRateLimit: Boolean,
        initialSession: String?,
        onSessionUpdated: (String?) -> Unit,
    ): MonochromeV2Result {
        var sessionToken = initialSession
        var refreshedSessionOnce = false
        var failedGrant: String? = null
        var sourceIndex = 0
        var sawLossyGrant = false
        var sawRejectedLowQuality = false
        val triedSources = linkedSetOf<String>()

        suspend fun evaluateGrant(
            grant: JsonObject,
            sourceLabel: String,
            startedAtMs: Long,
        ): CommunityResolvedStream? {
            val streamUrl = grant.optString("url")?.takeIf(::isAllowedStreamUrl) ?: return null
            val rid = grant.optString("rid")?.takeIf(String::isNotBlank)
            val format = grant.optString("format").orEmpty()
            val expMs = grant.optLong("exp")?.takeIf { it > 0L }?.times(1000L)
            val grantBitrateKbps = grant.optInt("bitrate")?.takeIf { it > 0 }?.let { b -> if (b >= 10_000) b / 1000 else b }
            if (!wants320) {
                val saysLossy = grant.optBoolean("lossless") == false ||
                    (format.isNotBlank() && !format.contains("flac", ignoreCase = true))
                if (saysLossy) {
                    sawLossyGrant = true
                    return null
                }
                val probe = probeAudioHeader(client, streamUrl, expectFlac = true)
                val elapsed = (clockMs() - startedAtMs).coerceAtLeast(0L)
                if (probe?.flacHeader != null) {
                    if (rid != null) sendMonochromeReport(client, v2Root, rid, ok = true, elapsedMs = elapsed, lossless = true)
                    monochromeV2ConsecutiveErrors.set(0)
                    monochromeMirrorCooldownUntilMs.remove(v2Root)
                    logger.i("monochrome v2 served '${query.title}' in FLAC ($sourceLabel)")
                    return CommunityResolvedStream(
                        backend = CommunityBackend.MONOCHROME,
                        url = streamUrl,
                        codec = "flac",
                        bitDepth = probe.flacHeader.bitsPerSample,
                        sampleRateHz = probe.flacHeader.sampleRateHz,
                        confidence = track.confidence,
                        coverArtUrl = track.coverArtUrl,
                        sourceTrackId = track.id,
                        trackInfo = track.trackInfo,
                        expiresAtMs = expMs,
                        contentLengthBytes = probe.contentLengthBytes,
                    )
                }
                if (probe?.lossyCodec != null) sawLossyGrant = true
                if (rid != null) sendMonochromeReport(client, v2Root, rid, ok = false, elapsedMs = elapsed, lossless = false)
                return null
            } else {
                val fmtLower = format.lowercase(Locale.US)
                val grantIsRejectedLossy =
                    fmtLower.contains("ogg") || fmtLower.contains("opus") ||
                        fmtLower.contains("vorbis") || fmtLower.contains("webm") ||
                        (grantBitrateKbps != null && grantBitrateKbps < MIN_DECLARED_HIGH_BITRATE_KBPS)
                if (grantIsRejectedLossy) {
                    sawRejectedLowQuality = true
                    logger.i(
                        "monochrome v2 rejected low-quality grant for '${query.title}' ($sourceLabel: " +
                            "format=${format.ifBlank { "?" }}, bitrate=${grantBitrateKbps ?: "?"}k)",
                    )
                    return null
                }
                val probe = probeAudioHeader(client, streamUrl, expectFlac = false)
                val elapsed = (clockMs() - startedAtMs).coerceAtLeast(0L)
                if (probe == null) {
                    if (rid != null) sendMonochromeReport(client, v2Root, rid, ok = false, elapsedMs = elapsed, lossless = false)
                    return null
                }
                val isFlac = probe.flacHeader != null
                val codec: String
                val detectedBitrate: Int?
                if (isFlac) {
                    codec = "flac"
                    detectedBitrate = null
                } else {
                    val durationSec = track.durationSec.takeIf { it > 0 }
                        ?: query.durationMs?.div(1000L)?.toInt()?.takeIf { it > 0 }
                    val acceptedBitrate = validateHighQualityLossy(
                        codec = probe.lossyCodec,
                        declaredFormat = format,
                        declaredBitrateKbps = grantBitrateKbps,
                        headerBitrateKbps = probe.headerBitrateKbps,
                        contentLengthBytes = probe.contentLengthBytes,
                        durationSec = durationSec,
                    )
                    if (acceptedBitrate == null) {
                        sawRejectedLowQuality = true
                        val estKbps =
                            if (probe.contentLengthBytes != null && durationSec != null && durationSec > 0) {
                                ((probe.contentLengthBytes * 8L) / (durationSec * 1000L)).toInt()
                            } else {
                                null
                            }
                        logger.i(
                            "monochrome v2 rejected non-HQ stream for '${query.title}' ($sourceLabel: " +
                                "codec=${probe.lossyCodec ?: "?"}, declared=${grantBitrateKbps ?: probe.headerBitrateKbps ?: "?"}k, " +
                                "measured=${estKbps ?: "?"}k)",
                        )
                        return null
                    }
                    codec = probe.lossyCodec!!
                    detectedBitrate = acceptedBitrate
                }
                if (rid != null) sendMonochromeReport(client, v2Root, rid, ok = true, elapsedMs = elapsed, lossless = isFlac)
                monochromeV2ConsecutiveErrors.set(0)
                monochromeMirrorCooldownUntilMs.remove(v2Root)
                logger.i("monochrome v2 served '${query.title}' in ${codec.uppercase(Locale.US)} ${detectedBitrate ?: ""} ($sourceLabel)")
                return CommunityResolvedStream(
                    backend = CommunityBackend.MONOCHROME,
                    url = streamUrl,
                    codec = codec,
                    bitDepth = probe.flacHeader?.bitsPerSample ?: 16,
                    sampleRateHz = probe.flacHeader?.sampleRateHz ?: 44_100,
                    confidence = track.confidence,
                    coverArtUrl = track.coverArtUrl,
                    sourceTrackId = track.id,
                    trackInfo = track.trackInfo,
                    expiresAtMs = expMs,
                    contentLengthBytes = probe.contentLengthBytes,
                    bitrateKbps = detectedBitrate,
                )
            }
        }

        // Fase A: modo automático com failover encadeado (?failed={rid}) em até 3 fontes.
        while (sourceIndex < MONOCHROME_PLAY_SOURCES) {
            val startedAt = clockMs()
            val reply = requestMonochromePlayGrant(
                client = client,
                v2Root = v2Root,
                trackId = track.id,
                qualityParam = qualityParam,
                onlySource = null,
                failedGrant = failedGrant,
                sessionToken = sessionToken,
                bypassRateLimit = bypassRateLimit,
                titleForLog = query.title,
            )
            when (reply) {
                is MonochromePlayReply.SessionRequired -> {
                    if (!refreshedSessionOnce) {
                        refreshedSessionOnce = true
                        logger.w("monochrome v2 returned 401/SESSION_REQUIRED for '${query.title}'; refreshing session")
                        val renewed = renewRefusedSession(sessionToken, forStreaming = bypassRateLimit)
                            ?: return MonochromeV2Result.Unanswered("no monochrome session", shouldTryLegacy = false)
                        sessionToken = renewed
                        onSessionUpdated(renewed)
                        continue
                    }
                    return MonochromeV2Result.Unanswered("monochrome session rejected (401)", shouldTryLegacy = false)
                }
                is MonochromePlayReply.NotAvailable -> {
                    if (sawLossyGrant || sawRejectedLowQuality) {
                        logger.i(
                            "monochrome v2 auto chain exhausted for '${query.title}' (${track.id}); " +
                                "checking remaining explicit sources",
                        )
                        break
                    }
                    logger.i("monochrome v2 has no $qualityParam stream for '${query.title}' (${track.id})")
                    return MonochromeV2Result.NotAvailable
                }
                is MonochromePlayReply.RateLimited -> {
                    rateLimiter.reportRateLimited(rateLimitKey(CommunityBackend.MONOCHROME), reply.backoffSec * 1000L)
                    logger.w("monochrome v2 rate limited for '${query.title}' (retryAfter=${reply.backoffSec}s)")
                    return MonochromeV2Result.Unanswered("monochrome v2 rate limited", shouldTryLegacy = false)
                }
                is MonochromePlayReply.TransportError -> {
                    recordMonochromeV2TransportError(v2Root)
                    return MonochromeV2Result.Unanswered(reply.reason, shouldTryLegacy = true)
                }
                is MonochromePlayReply.Ok -> {
                    val grant = reply.grant
                    grant.optString("source")?.lowercase(Locale.US)?.takeIf(String::isNotBlank)?.let(triedSources::add)
                    evaluateGrant(grant, "source ${sourceIndex + 1}", startedAt)?.let { return MonochromeV2Result.Found(it) }
                    val format = grant.optString("format").orEmpty()
                    logger.w(
                        "monochrome v2 has no ${if (wants320) "audio" else "FLAC"} for '${query.title}' " +
                            "in source ${sourceIndex + 1} (format=${format.ifBlank { "?" }})",
                    )
                    val grantId = grant.optString("rid")?.takeIf(String::isNotBlank)
                    if (grantId == null || grantId == failedGrant) break
                    failedGrant = grantId
                    sourceIndex++
                }
            }
        }

        // Fase B:
        // - Em FLAC quando o modo automático devolveu lossy: tenta fontes explícitas não testadas
        //   (&only=newapi/fallback/fallback2) e, em downloads, aguarda LOSSLESS_RETRY (3s);
        // - Em 320 kbps (q=high) quando o modo automático devolveu OGG/Opus ou bitrate baixo:
        //   tenta fontes explícitas não testadas buscando MP3 320 ou AAC ≥ 256 kbps.
        val shouldRotateExplicit = (!wants320 && sawLossyGrant) || (wants320 && sawRejectedLowQuality)
        if (shouldRotateExplicit && enableMonochromeExplicitSourceRotation) {
            for (explicitSource in MONOCHROME_V2_SOURCES) {
                if (explicitSource in triedSources) continue
                val startedAt = clockMs()
                val reply = requestMonochromePlayGrant(
                    client = client,
                    v2Root = v2Root,
                    trackId = track.id,
                    qualityParam = qualityParam,
                    onlySource = explicitSource,
                    failedGrant = null,
                    sessionToken = sessionToken,
                    bypassRateLimit = bypassRateLimit,
                    titleForLog = query.title,
                )
                when (reply) {
                    is MonochromePlayReply.Ok -> {
                        evaluateGrant(reply.grant, "only=$explicitSource", startedAt)?.let { return MonochromeV2Result.Found(it) }
                    }
                    is MonochromePlayReply.RateLimited -> {
                        rateLimiter.reportRateLimited(rateLimitKey(CommunityBackend.MONOCHROME), reply.backoffSec * 1000L)
                        return MonochromeV2Result.Unanswered("monochrome v2 rate limited", shouldTryLegacy = false)
                    }
                    is MonochromePlayReply.SessionRequired,
                    is MonochromePlayReply.NotAvailable,
                    is MonochromePlayReply.TransportError,
                    -> Unit
                }
            }
        }
        if (!wants320 && sawLossyGrant && !bypassRateLimit && monochromeLosslessRetryMs > 0L) {
            logger.i("monochrome v2 waiting ${monochromeLosslessRetryMs}ms (LOSSLESS_RETRY) for '${query.title}'")
            delay(monochromeLosslessRetryMs)
            val startedAt = clockMs()
            val reply = requestMonochromePlayGrant(
                client = client,
                v2Root = v2Root,
                trackId = track.id,
                qualityParam = "lossless",
                onlySource = null,
                failedGrant = null,
                sessionToken = sessionToken,
                bypassRateLimit = false,
                titleForLog = query.title,
            )
            if (reply is MonochromePlayReply.Ok) {
                evaluateGrant(reply.grant, "lossless-retry", startedAt)?.let { return MonochromeV2Result.Found(it) }
            }
        }
        return MonochromeV2Result.NotAvailable
    }

    private sealed interface MonochromePlayReply {
        data class Ok(val grant: JsonObject) : MonochromePlayReply
        data object SessionRequired : MonochromePlayReply
        data object NotAvailable : MonochromePlayReply
        data class RateLimited(val backoffSec: Long) : MonochromePlayReply
        data class TransportError(val reason: String) : MonochromePlayReply
    }

    private suspend fun requestMonochromePlayGrant(
        client: OkHttpClient,
        v2Root: String,
        trackId: String,
        qualityParam: String,
        onlySource: String?,
        failedGrant: String?,
        sessionToken: String?,
        bypassRateLimit: Boolean,
        titleForLog: String,
    ): MonochromePlayReply {
        val url = "$v2Root/v2/play/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(trackId)
            ?.addQueryParameter("q", qualityParam)
            ?.apply {
                onlySource?.let { addQueryParameter("only", it) }
                failedGrant?.let { addQueryParameter("failed", it) }
                if (!sessionToken.isNullOrBlank()) addQueryParameter("s", sessionToken)
            }
            ?.build()
            ?: return MonochromePlayReply.TransportError("invalid monochrome v2 play url")

        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", DESKTOP_USER_AGENT)
            .build()

        var rateWaits = 0
        var transientRetries = 0
        val maxRateWaits = if (bypassRateLimit) 0 else MONOCHROME_PLAY_RATE_RETRIES
        val maxTransientRetries = if (bypassRateLimit) 1 else MONOCHROME_PLAY_TRANSIENT_RETRIES

        while (true) {
            val response =
                try {
                    executeCancellable(client, request) { resp, _ ->
                        val retryAfterSec = resp.header("Retry-After")?.trim()?.toLongOrNull()
                        val bodyText = resp.body.string()
                        val obj = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
                        Triple(resp.code, retryAfterSec, obj)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (transientRetries < maxTransientRetries) {
                        transientRetries++
                        delay((monochromeRetryDelayMs * 3L * transientRetries).coerceAtLeast(0L))
                        continue
                    }
                    logger.w("monochrome v2 play unreachable for '$titleForLog' (${e.javaClass.simpleName})")
                    return MonochromePlayReply.TransportError("monochrome v2 play unreachable")
                }

            val (code, retryAfterSec, grant) = response
            val errorCode = grant?.optString("error").orEmpty()
            if (code == 401 || errorCode.equals("SESSION_REQUIRED", ignoreCase = true)) {
                return MonochromePlayReply.SessionRequired
            }
            if (code == 404 || errorCode.equals("NOT_AVAILABLE", ignoreCase = true)) {
                return MonochromePlayReply.NotAvailable
            }
            if (code == 429 || errorCode.equals("RATE_LIMITED", ignoreCase = true)) {
                val waitSec = (retryAfterSec ?: grant?.optInt("retryAfter")?.toLong() ?: 5L).coerceIn(1L, 60L)
                if (rateWaits < maxRateWaits && waitSec <= MONOCHROME_PLAY_INLINE_WAIT_MAX_SEC) {
                    rateWaits++
                    logger.w("monochrome v2 play 429 for '$titleForLog'; waiting ${waitSec}s (retry $rateWaits/$maxRateWaits)")
                    delay(waitSec * 1000L)
                    continue
                }
                return MonochromePlayReply.RateLimited(waitSec.coerceIn(5L, 180L))
            }
            if (code in 500..504 && transientRetries < maxTransientRetries) {
                transientRetries++
                delay((monochromeRetryDelayMs * 3L * transientRetries).coerceAtLeast(0L))
                continue
            }
            if (code !in 200..299 || grant == null) {
                logger.w("monochrome v2 play returned HTTP $code (${errorCode.ifBlank { "?" }}) for '$titleForLog'")
                return MonochromePlayReply.TransportError("monochrome v2 HTTP $code")
            }
            return MonochromePlayReply.Ok(grant)
        }
    }

    private suspend fun executeMonochromeCatalogSearch(
        client: OkHttpClient,
        req: Request,
        bypassRateLimit: Boolean,
    ): JsonObject {
        val maxAttempts = if (bypassRateLimit) 2 else MONOCHROME_SEARCH_MAX_ATTEMPTS
        var lastError: Exception? = null
        for (attempt in 0 until maxAttempts) {
            try {
                val outcome = executeCancellable(client, req) { resp, _ ->
                    val code = resp.code
                    val retryAfterSec = resp.header("Retry-After")?.trim()?.toLongOrNull()
                    val body = resp.body.string()
                    Triple(code, retryAfterSec, body)
                }
                val (code, retryAfterSec, body) = outcome
                if (code in 200..299) {
                    val parsed = runCatching { sharedJson.parseToJsonElement(body).jsonObject }.getOrNull()
                    if (parsed != null) return parsed
                    lastError = BackendTroubleException("invalid JSON", MONOCHROME_V2_SHORT_COOLDOWN_MS)
                } else if ((code == 429 || code in 502..504) && attempt + 1 < maxAttempts) {
                    val waitMs = if (code == 429) {
                        val capSec = if (bypassRateLimit) 2L else 10L
                        retryAfterSec?.coerceIn(1L, capSec)?.times(1000L)
                            ?: (monochromeRetryDelayMs * 6L * (attempt + 1))
                    } else {
                        monochromeRetryDelayMs * (attempt + 1)
                    }
                    logger.w("monochrome v2 search HTTP $code; retrying in ${waitMs}ms (${attempt + 1}/$maxAttempts)")
                    if (waitMs > 0L) delay(waitMs)
                    continue
                } else {
                    if (code == 429) {
                        val backoffSec = (retryAfterSec ?: 15L).coerceIn(5L, 60L)
                        rateLimiter.reportRateLimited(rateLimitKey(CommunityBackend.MONOCHROME), backoffSec * 1000L)
                    }
                    throw BackendTroubleException("HTTP $code", MONOCHROME_V2_SHORT_COOLDOWN_MS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackendTroubleException) {
                throw e
            } catch (e: IOException) {
                lastError = e
                if (attempt + 1 < maxAttempts) {
                    val waitMs = monochromeRetryDelayMs * (attempt + 1)
                    if (waitMs > 0L) delay(waitMs)
                    continue
                }
                throw e
            }
        }
        throw lastError ?: BackendTroubleException("monochrome v2 search failed", MONOCHROME_V2_SHORT_COOLDOWN_MS)
    }

    private fun recordMonochromeV2TransportError(v2Root: String) {
        val count = monochromeV2ConsecutiveErrors.incrementAndGet()
        if (count >= MONOCHROME_V2_FAILURE_THRESHOLD) {
            monochromeMirrorCooldownUntilMs[v2Root] = clockMs() + MONOCHROME_V2_SHORT_COOLDOWN_MS
            monochromeV2ConsecutiveErrors.set(0)
        }
    }

    private fun getCachedMonochromeGrant(v2Root: String, trackId: String, qualityParam: String): CommunityResolvedStream? {
        val key = "$v2Root|$trackId|$qualityParam"
        val now = clockMs()
        synchronized(monochromeGrantCacheLock) {
            val entry = monochromeGrantCache[key] ?: return null
            val exp = entry.stream.expiresAtMs
            val fresh = if (exp != null && exp > 0L) {
                now < exp - MONOCHROME_GRANT_EXPIRY_MARGIN_MS
            } else {
                now - entry.cachedAtMs < MONOCHROME_GRANT_TTL_MS
            }
            if (!fresh) {
                monochromeGrantCache.remove(key)
                return null
            }
            return entry.stream
        }
    }

    private fun putCachedMonochromeGrant(
        v2Root: String,
        trackId: String,
        qualityParam: String,
        stream: CommunityResolvedStream,
    ) {
        val key = "$v2Root|$trackId|$qualityParam"
        synchronized(monochromeGrantCacheLock) {
            monochromeGrantCache[key] = CachedMonochromeGrant(stream, clockMs())
        }
    }

    private fun sendMonochromeReport(
        client: OkHttpClient,
        v2Root: String,
        rid: String,
        ok: Boolean,
        elapsedMs: Long,
        lossless: Boolean,
    ) {
        if (!enableMonochromeReport) return
        val url = "$v2Root/v2/report/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(rid)
            ?.build()
            ?: return
        val body = """{"ok":$ok,"ms":$elapsedMs,"lossless":$lossless}"""
        val req = Request.Builder()
            .url(url)
            .post(body.toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .header("User-Agent", DESKTOP_USER_AGENT)
            .build()
        runCatching {
            client.newCall(req).enqueue(
                object : okhttp3.Callback {
                    override fun onFailure(call: okhttp3.Call, e: IOException) = Unit
                    override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                        response.close()
                    }
                },
            )
        }
    }

    private fun filterEquivalentCandidates(matches: List<CandidateTrack>): List<CandidateTrack> {
        if (matches.size <= 1) return matches
        val primary = matches.first()
        val primaryIsrc = primary.trackInfo?.isrc?.trim()?.takeIf(String::isNotEmpty)
        val primaryDuration = primary.durationSec.takeIf { it > 0 }
        return buildList {
            add(primary)
            for (cand in matches.drop(1)) {
                val candIsrc = cand.trackInfo?.isrc?.trim()?.takeIf(String::isNotEmpty)
                val sameIsrc = primaryIsrc != null && candIsrc != null && primaryIsrc.equals(candIsrc, ignoreCase = true)
                val durationClose = primaryDuration == null || cand.durationSec <= 0 ||
                    kotlin.math.abs(primaryDuration - cand.durationSec) <= MONOCHROME_EQUIVALENT_DURATION_TOLERANCE_SEC
                if (sameIsrc || durationClose) add(cand)
                if (size >= MONOCHROME_MAX_CANDIDATE_TRACKS) break
            }
        }
    }

    private fun parseMonochromeTrackItems(items: JsonArray): List<ParsedCandidate> =
        items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            if (obj.optBoolean("playable") == false) return@mapNotNull null
            val id = obj.optString("trackId") ?: obj.optString("id") ?: return@mapNotNull null
            if (!SAFE_TRACK_ID_REGEX.matches(id)) return@mapNotNull null
            val title = obj.optString("title")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val artists =
                obj.optArray("artistNames")
                    ?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
                    ?.takeIf { it.isNotEmpty() }
                    ?.joinToString(", ")
                    ?: obj.optArray("artists")
                        ?.mapNotNull { a ->
                            val ao = a as? JsonObject ?: return@mapNotNull null
                            (ao.optString("displayName") ?: ao.optString("name"))?.takeIf(String::isNotBlank)
                        }
                        ?.takeIf { it.isNotEmpty() }
                        ?.joinToString(", ")
                    ?: obj.optString("artist")
                    ?: ""
            val durationSec = obj.optInt("duration")?.let { raw -> if (raw > 3600) raw / 1000 else raw } ?: 0
            val cover = obj.optString("artwork") ?: obj.optString("cover")
            ParsedCandidate(
                id = id,
                title = title,
                version = null,
                artist = artists,
                isrc = obj.optString("isrc"),
                durationSec = durationSec,
                streamable = true,
                bitDepth = 16,
                samplingRateKhz = 44.1,
                coverArtUrl = cover,
                trackInfo = FlacTrackInfo(
                    album = obj.optString("albumTitle") ?: obj.optString("releaseTitle") ?: obj.optString("album"),
                    trackNumber = obj.optInt("trackNumber"),
                    discNumber = obj.optInt("discNumber"),
                    releaseDate = obj.optString("releaseDate")?.take(10),
                    isrc = obj.optString("isrc"),
                ),
            )
        }

    private fun isProtectedMonochromeHost(url: String): Boolean =
        url.contains("monochrome.st", ignoreCase = true) ||
            url.contains("jukebox.work", ignoreCase = true)

    /**
     * Pede a faixa pela rota do cliente oficial (monochrome-music/mobile, Apache-2.0), que escolhe entre várias fontes.
     * Quando a escolhida só tem áudio com perda, ou o arquivo não é FLAC de verdade, repete dizendo qual falhou
     * (`failed`) e recebe outra. null = nenhuma entregou FLAC; o chamador segue nos espelhos.
     */
    private suspend fun playFromOtherSources(
        client: OkHttpClient,
        track: CandidateTrack,
        query: TrackQuery,
        sessionToken: String?,
    ): CommunityResolvedStream? {
        val root = monochromePlayUrl ?: return null
        if (sessionToken != null && sessionToken == sessionRefusedByPlay) return null
        var failedGrant: String? = null
        repeat(MONOCHROME_PLAY_SOURCES) {
            val url = "$root/v2/play/".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addPathSegment(track.id)
                ?.addQueryParameter("q", "lossless")
                ?.apply {
                    failedGrant?.let { addQueryParameter("failed", it) }
                    if (!sessionToken.isNullOrBlank()) addQueryParameter("s", sessionToken)
                }?.build()
                ?: return null
            val request = Request.Builder().url(url).get()
                .header("Accept", "application/json")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            val (code, grant) =
                try {
                    executeCancellable(client, request) { resp, _ ->
                        resp.code to runCatching { json.parseToJsonElement(resp.body.string()).jsonObject }.getOrNull()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    logger.w("monochrome play route unreachable for '${query.title}' (${e.javaClass.simpleName})")
                    return null
                }
            if (code !in 200..299 || grant == null) {
                if (code == 401) sessionRefusedByPlay = sessionToken
                logger.w("monochrome play route returned HTTP $code (${grant?.optString("error") ?: "?"}) for '${query.title}'")
                return null
            }
            val streamUrl = grant.optString("url")?.takeIf(::isAllowedStreamUrl)
            val format = grant.optString("format").orEmpty()
            val saysLossy = grant.optBoolean("lossless") == false || (format.isNotBlank() && !format.contains("flac", ignoreCase = true))
            val probe = streamUrl?.takeUnless { saysLossy }?.let { probeAudioHeader(client, it, expectFlac = true) }
            if (streamUrl != null && probe?.flacHeader != null) {
                logger.i("monochrome play route served '${query.title}' in FLAC (source ${it + 1})")
                return CommunityResolvedStream(
                    backend = CommunityBackend.MONOCHROME,
                    url = streamUrl,
                    codec = "flac",
                    bitDepth = probe.flacHeader.bitsPerSample,
                    sampleRateHz = probe.flacHeader.sampleRateHz,
                    confidence = track.confidence,
                    coverArtUrl = track.coverArtUrl,
                    sourceTrackId = track.id,
                    trackInfo = track.trackInfo,
                    expiresAtMs = grant.optLong("exp")?.takeIf { sec -> sec > 0L }?.times(1000L),
                    contentLengthBytes = probe.contentLengthBytes,
                )
            }
            logger.w("monochrome play route has no FLAC for '${query.title}' in source ${it + 1} (format=${format.ifBlank { "?" }})")
            val grantId = grant.optString("rid")?.takeIf(String::isNotBlank)
            if (grantId == null || grantId == failedGrant) return null
            failedGrant = grantId
        }
        return null
    }

    private data class AudioProbeResult(
        val flacHeader: FlacStreamHeaderInfo?,
        val lossyCodec: String?,
        val contentLengthBytes: Long?,
        val headerBitrateKbps: Int?,
    )

    private suspend fun probeAudioHeader(
        client: OkHttpClient,
        url: String,
        expectFlac: Boolean,
    ): AudioProbeResult? {
        val request = Request.Builder().url(url).get()
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Range", "bytes=0-41")
            .build()
        return try {
            executeCancellable(client, request) { resp, call ->
                if (!resp.isSuccessful) return@executeCancellable null
                val totalBytes = parseContentLengthFromProbe(resp.code, resp.header("Content-Range"), resp.header("Content-Length"))
                val headerBitrate = resp.header("X-Bitrate")?.trim()?.toIntOrNull()?.takeIf { it > 0 }
                    ?.let { if (it >= 10_000) it / 1000 else it }
                val head = readPrefixBytes(resp.body, 42).also { if (resp.code == 200) call.cancel() }
                val flac = FlacStreamHeaderInfo.parse(head)
                val lossy = if (flac == null) sniffLossyAudioCodec(head) else null
                if (expectFlac && flac == null && lossy == null) return@executeCancellable null
                if (!expectFlac && flac == null && lossy == null) return@executeCancellable null
                AudioProbeResult(flac, lossy, totalBytes, headerBitrate)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun executeMonochromeSearchJson(client: OkHttpClient, req: Request): JsonObject =
        executeCancellable(client, req) { resp, _ ->
            val code = resp.code
            if (code == 429 || code >= 500 || code == 403 || !resp.isSuccessful) {
                throw BackendTroubleException("HTTP $code", MONOCHROME_MIRROR_COOLDOWN_MS)
            }
            val body = resp.body.string()
            runCatching { sharedJson.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: throw BackendTroubleException("invalid JSON", MONOCHROME_MIRROR_COOLDOWN_MS)
        }

    private fun parseQobuzItems(items: JsonArray): List<ParsedCandidate> =
        items.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.optString("id") ?: return@mapNotNull null
            val title = obj.optString("title")?.trim()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val version = obj.optString("version")?.takeIf(String::isNotBlank)
            val artist = obj.optObject("performer")?.optString("name")
                ?: obj.optObject("artist")?.optString("name")
                ?: obj.optObject("album")?.optObject("artist")?.optString("name")
                ?: ""
            val albumObj = obj.optObject("album")
            val imageObj = albumObj?.optObject("image")
            val cover = imageObj?.optString("large") ?: imageObj?.optString("thumbnail") ?: imageObj?.optString("small")
            val streamable = obj.optBoolean("streamable") ?: obj.optBoolean("downloadable") ?: true
            val duration = obj.optInt("duration") ?: 0
            ParsedCandidate(
                id = id,
                title = title,
                version = version,
                artist = artist,
                isrc = obj.optString("isrc"),
                durationSec = duration,
                streamable = streamable,
                bitDepth = obj.optInt("maximum_bit_depth"),
                samplingRateKhz = obj.optDouble("maximum_sampling_rate"),
                coverArtUrl = cover,
                trackInfo = FlacTrackInfo(
                    album = albumObj?.optString("title"),
                    trackNumber = obj.optInt("track_number"),
                    discNumber = obj.optInt("media_number"),
                    releaseDate = albumObj?.optString("release_date_original"),
                    genre = albumObj?.optObject("genre")?.optString("name"),
                    isrc = obj.optString("isrc"),
                ),
            )
        }

    private suspend fun findCandidate(
        backend: CommunityBackend,
        query: TrackQuery,
        searchFn: suspend (String) -> List<ParsedCandidate>,
    ): CandidateTrack? = findCandidates(backend, query, maxCount = 1, searchFn = searchFn).firstOrNull()

    private suspend fun findCandidates(
        backend: CommunityBackend,
        query: TrackQuery,
        maxCount: Int,
        searchFn: suspend (String) -> List<ParsedCandidate>,
    ): List<CandidateTrack> {
        val cacheKey = "${backend.id}|${query.isrc?.uppercase(Locale.US).orEmpty()}|${query.artist.lowercase(Locale.US)}|${query.title.lowercase(Locale.US)}|${query.durationMs?.div(1000) ?: 0}"
        synchronized(searchCacheLock) {
            searchCache[cacheKey]?.takeIf { it.isNotEmpty() }?.let { cached ->
                return cached.take(maxCount)
            }
        }
        // O /search/tracks e /catalog/search do Monochrome não indexam ISRC: gastar a primeira tentativa nele
        // devolve faixas aleatórias e impede tentar artista/título. Mantemos o ISRC no scorer (QobuzCandidateMatcher).
        val searchTerms =
            if (backend == CommunityBackend.MONOCHROME) {
                query.searchTerms().filterNot { term ->
                    !query.isrc.isNullOrBlank() && term.equals(query.isrc.trim(), ignoreCase = true)
                }.take(3)
            } else {
                query.searchTerms().take(3)
            }
        for (term in searchTerms) {
            val candidates = searchFn(term)
            val ranked = candidates
                .map { cand ->
                    val score = QobuzCandidateMatcher.confidence(
                        query = query,
                        candTitle = cand.title,
                        candVersion = cand.version,
                        candArtist = cand.artist,
                        candIsrc = cand.isrc,
                        candDurationSec = cand.durationSec,
                        candStreamable = cand.streamable,
                    )
                    cand to score
                }
                .filter { it.second >= QobuzCandidateMatcher.MIN_CONFIDENCE }
                .sortedByDescending { it.second }
                .distinctBy { it.first.id }
                .take(maxOf(maxCount, 1))
            if (ranked.isNotEmpty()) {
                val matched = ranked.map { (cand, score) ->
                    CandidateTrack(
                        id = cand.id,
                        confidence = score,
                        bitDepth = cand.bitDepth,
                        samplingRateKhz = cand.samplingRateKhz,
                        coverArtUrl = cand.coverArtUrl,
                        trackInfo = cand.trackInfo,
                        durationSec = cand.durationSec,
                    )
                }
                synchronized(searchCacheLock) { searchCache[cacheKey] = matched }
                return matched
            }
        }
        return emptyList()
    }

    private suspend fun executeJson(
        client: OkHttpClient,
        request: Request,
        backend: CommunityBackend,
        failFastOnNotFound: Boolean = false,
    ): JsonObject? =
        executeCancellable(client, request) { response, _ ->
            val code = response.code
            val contentType = response.header("Content-Type").orEmpty()
            val body = response.body.string()
            if (code == 403 || code == 429) {
                throw BackendTroubleException("${backend.id} HTTP $code", CAPTCHA_COOLDOWN_MS)
            }
            if (code >= 500) {
                throw BackendTroubleException("${backend.id} HTTP $code", DEFAULT_ERROR_COOLDOWN_MS)
            }
            if (failFastOnNotFound && (code == 404 || code == 405 || code == 410)) {
                throw EndpointNotSupportedException()
            }
            if (backend != CommunityBackend.CUSTOM && (code == 404 || code == 410 || contentType.contains("text/html", ignoreCase = true))) {
                throw BackendTroubleException("${backend.id} HTTP $code / HTML", DEFAULT_ERROR_COOLDOWN_MS)
            }
            if (!response.isSuccessful || body.isBlank()) return@executeCancellable null
            val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            if (parsed == null && backend != CommunityBackend.CUSTOM) {
                throw BackendTroubleException("${backend.id} invalid JSON", DEFAULT_ERROR_COOLDOWN_MS)
            }
            parsed
        }

    private fun recordTrouble(
        backend: CommunityBackend,
        cooldownMs: Long,
        reason: String,
        immediate: Boolean = false,
    ) {
        val count = consecutiveFailures.merge(backend, 1) { a, b -> a + b } ?: 1
        if (immediate || cooldownMs >= CAPTCHA_COOLDOWN_MS || count >= FAILURE_THRESHOLD) {
            val until = clockMs() + cooldownMs
            cooldownUntilMs[backend] = until
            consecutiveFailures.remove(backend)
            logger.w("${backend.id} entered cooldown (${cooldownMs / 1000}s): $reason")
        } else {
            logger.w("${backend.id} failure #$count: $reason")
        }
    }

    private fun rateLimitKey(backend: CommunityBackend): String = "community_${backend.id}"

    private enum class CustomSearchProtocol { RELAY, QOBUZ_REST_API, ECHO }

    internal data class CustomServerSpec(
        val baseUrl: String,
        val apiKey: String? = null,
    )

    /** O servidor não chegou a dizer se tem a faixa (sem sessão, todos os espelhos fora): não conta como falha dele. */
    private class BackendUnansweredException(message: String) : RuntimeException(message)

    private class BackendTroubleException(message: String, val cooldownMs: Long) : RuntimeException(message)

    /** Rota opcional (ex.: `/api/get-music`) não existe neste servidor custom: pula direto para o próximo protocolo. */
    private class EndpointNotSupportedException : RuntimeException()

    private sealed interface MonochromeV2Result {
        data class Found(val stream: CommunityResolvedStream) : MonochromeV2Result
        data object NotAvailable : MonochromeV2Result
        data class Unanswered(val reason: String, val shouldTryLegacy: Boolean) : MonochromeV2Result
    }

    private class MonochromeProbeResponse(
        val code: Int,
        val retryAfterSec: Long?,
        val contentType: String,
        val headBytes: ByteArray?,
        val contentLengthBytes: Long? = null,
    )

    private data class ParsedCandidate(
        val id: String,
        val title: String,
        val version: String?,
        val artist: String,
        val isrc: String?,
        val durationSec: Int,
        val streamable: Boolean,
        val bitDepth: Int?,
        val samplingRateKhz: Double?,
        val coverArtUrl: String?,
        val trackInfo: FlacTrackInfo?,
    )

    private data class CandidateTrack(
        val id: String,
        val confidence: Float,
        val bitDepth: Int?,
        val samplingRateKhz: Double?,
        val coverArtUrl: String?,
        val trackInfo: FlacTrackInfo?,
        val durationSec: Int = 0,
    )

    companion object {
        private const val TAG = "CommunityLossless"
        private val sharedJson = Json { ignoreUnknownKeys = true; isLenient = true }
        const val MONOCHROME_API_ROOT = "https://api.jukebox.work"
        const val MONOCHROME_SESSION_ENDPOINT = "$MONOCHROME_API_ROOT/session"
        private const val MONOCHROME_LEGACY_SESSION_ENDPOINT = "https://apiv2.monochrome.st/session"
        const val MONOCHROME_CHALLENGE_URL = "https://monochrome.st/challenge"
        const val TURNSTILE_FIELD = "cf-turnstile-response"
        private val MONOCHROME_CHECK_REST_MS = longArrayOf(0L, 60_000L, 300_000L, 900_000L)
        /** Recusar a renovação antecipada não pode reabrir a verificação a cada faixa. */
        private const val MONOCHROME_RENEWAL_REST_MS = 5 * 60_000L
        private const val MONOCHROME_STREAMING_CHECK_WAIT_MS = 6_000L
        private const val MONOCHROME_SESSION_MIN_MARGIN_SEC = 60L
        const val MONOCHROME_SESSION_RENEW_MARGIN_SEC = 30L * 60L
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36"

        data class MonochromeSession(val session: String, val expiresSec: Long)

        /** Troca o token obtido pelo próprio usuário na verificação oficial do Monochrome por uma sessão `?s=`. */
        suspend fun exchangeMonochromeSession(
            httpClient: OkHttpClient,
            challengeToken: String,
            endpoint: String = MONOCHROME_SESSION_ENDPOINT,
        ): MonochromeSession? = withContext(Dispatchers.IO) {
            val clean = challengeToken.trim()
            if (clean.isEmpty()) return@withContext null
            val endpoints =
                if (endpoint == MONOCHROME_SESSION_ENDPOINT) {
                    listOf(MONOCHROME_SESSION_ENDPOINT, MONOCHROME_LEGACY_SESSION_ENDPOINT)
                } else {
                    listOf(endpoint)
                }
            val payload = """{"token":"${clean.replace("\\", "\\\\").replace("\"", "\\\"")}"}"""
            for (target in endpoints) {
                val req = Request.Builder()
                    .url(target)
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("Accept", "application/json")
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .build()
                val session =
                    try {
                        executeCancellable(httpClient, req) { resp, _ ->
                            if (!resp.isSuccessful) return@executeCancellable null
                            val body = resp.body.string()
                            val obj = sharedJson.parseToJsonElement(body).jsonObject
                            val token = obj.optString("session")?.takeIf(String::isNotBlank) ?: return@executeCancellable null
                            val rawExpires = (obj["expires"] as? JsonPrimitive)?.content.orEmpty()
                            val nowSec = System.currentTimeMillis() / 1000L
                            val expires = MonochromeSessionParser.normalizeExpirySec(token, rawExpires)
                                .takeIf { it > nowSec }
                                ?: (nowSec + 6 * 3600L)
                            MonochromeSession(session = token, expiresSec = expires)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                if (session != null) return@withContext session
            }
            null
        }

        /** Host oficial ativo do Monochrome (os antigos `apiv2*.monochrome.st` foram aposentados no cliente oficial). */
        val MONOCHROME_MIRROR_URLS: List<String> = listOf(
            MONOCHROME_API_ROOT,
        )
        private val MONOCHROME_LEGACY_MIRROR_URLS: List<String> = listOf(
            "https://apiv2n2.monochrome.st",
            "https://apiv2.monochrome.st/default",
        )
        private val MONOCHROME_V2_SOURCES: List<String> = listOf("newapi", "fallback", "fallback2")
        private const val MONOCHROME_MIRROR_COOLDOWN_MS = 3 * 60_000L
        private const val MONOCHROME_V2_SHORT_COOLDOWN_MS = 45_000L
        private const val MONOCHROME_V2_FAILURE_THRESHOLD = 2
        private const val MONOCHROME_SEARCH_MAX_ATTEMPTS = 3
        private const val MONOCHROME_SEARCH_RETRY_BASE_MS = 250L
        private const val MONOCHROME_PLAY_RATE_RETRIES = 2
        private const val MONOCHROME_PLAY_TRANSIENT_RETRIES = 2
        private const val MONOCHROME_PLAY_INLINE_WAIT_MAX_SEC = 15L
        private const val MONOCHROME_LOSSLESS_RETRY_MS = 3_000L
        private const val MONOCHROME_MAX_CANDIDATE_TRACKS = 3
        private const val MONOCHROME_EQUIVALENT_DURATION_TOLERANCE_SEC = 3
        private const val MONOCHROME_GRANT_CACHE_MAX = 128
        private const val MONOCHROME_GRANT_TTL_MS = 20L * 60L * 1000L
        private const val MONOCHROME_GRANT_EXPIRY_MARGIN_MS = 10L * 60L * 1000L

        /** Rota oficial de play multi-fonte do Monochrome (`api.jukebox.work`). */
        const val MONOCHROME_PLAY_URL = MONOCHROME_API_ROOT
        private const val MONOCHROME_PLAY_SOURCES = 3
        private val SAFE_TRACK_ID_REGEX = Regex("^[A-Za-z0-9_:-]+$")

        private suspend fun <T> executeCancellable(
            client: OkHttpClient,
            request: Request,
            block: (okhttp3.Response, okhttp3.Call) -> T,
        ): T {
            val call = client.newCall(request)
            val handle =
                currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                    if (cause is CancellationException) {
                        call.cancel()
                    }
                }
            return try {
                currentCoroutineContext().ensureActive()
                call.execute().use { response ->
                    currentCoroutineContext().ensureActive()
                    block(response, call)
                }
            } catch (e: IOException) {
                if (call.isCanceled() && !currentCoroutineContext().isActive) {
                    throw CancellationException("HTTP call cancelled", e)
                }
                throw e
            } finally {
                handle?.dispose()
            }
        }

        internal fun parseContentLengthFromProbe(
            code: Int,
            contentRange: String?,
            contentLength: String? = null,
        ): Long? {
            if (code == 206) {
                val fromRange = contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull()
                return fromRange?.takeIf { it > 0L }
            }
            if (code == 200) {
                val fromLength = contentLength?.trim()?.toLongOrNull()
                return fromLength?.takeIf { it > 42L }
            }
            return null
        }
        private val RELAY_ARTIST_JOIN = Regex("""(?<! )&(?! )""")
        private val CUSTOM_URL_SPLIT = Regex("""[,;\n]+""")
        private const val SEARCH_CACHE_MAX = 256
        private const val FAILURE_THRESHOLD = 2
        private const val DEFAULT_ERROR_COOLDOWN_MS = 2 * 60_000L
        private const val CAPTCHA_COOLDOWN_MS = 5 * 60_000L
        const val MP3_320_QUALITY = 5
        const val MIN_DECLARED_HIGH_BITRATE_KBPS = 256
        const val MIN_MEASURED_HIGH_BITRATE_KBPS = 240
        private const val MIN_DURATION_FOR_BITRATE_CHECK_SEC = 15
        internal val HIGH_QUALITY_LOSSY_CODECS = setOf("mp3", "m4a")

        /**
         * Valida se um stream lossy atende à faixa de Alta Qualidade (MP3 320 kbps ou AAC/M4A ≥ 256 kbps).
         * Rejeita OGG/Opus (exclusivo do fallback final do YouTube Music), bitrate declarado < 256 kbps
         * e bitrate real estimado (`tamanho / duração`) < 240 kbps.
         * Retorna o bitrate efetivo em kbps se aprovado, ou `null` se rejeitado.
         */
        internal fun validateHighQualityLossy(
            codec: String?,
            declaredFormat: String? = null,
            declaredBitrateKbps: Int? = null,
            headerBitrateKbps: Int? = null,
            contentLengthBytes: Long? = null,
            durationSec: Int? = null,
        ): Int? {
            val normalizedCodec = codec?.lowercase(Locale.US) ?: return null
            if (normalizedCodec !in HIGH_QUALITY_LOSSY_CODECS) return null
            val fmt = declaredFormat.orEmpty().lowercase(Locale.US)
            if (fmt.contains("ogg") || fmt.contains("opus") || fmt.contains("vorbis") || fmt.contains("webm")) {
                return null
            }
            if (declaredBitrateKbps != null && declaredBitrateKbps < MIN_DECLARED_HIGH_BITRATE_KBPS) return null
            if (headerBitrateKbps != null && headerBitrateKbps < MIN_DECLARED_HIGH_BITRATE_KBPS) return null
            val measuredKbps =
                if (contentLengthBytes != null && contentLengthBytes > 0L &&
                    durationSec != null && durationSec >= MIN_DURATION_FOR_BITRATE_CHECK_SEC
                ) {
                    ((contentLengthBytes * 8L) / (durationSec * 1000L)).toInt()
                } else {
                    null
                }
            if (measuredKbps != null && measuredKbps < MIN_MEASURED_HIGH_BITRATE_KBPS) return null
            return headerBitrateKbps ?: declaredBitrateKbps ?: measuredKbps ?: if (normalizedCodec == "mp3") 320 else 256
        }

        /** Valida cabeçalho real de áudio lossy (MP3/M4A/OGG) para evitar aceitar HTML ou FLAC em pedidos 320 kbps. */
        internal fun sniffLossyAudioCodec(head: ByteArray): String? =
            when {
                head.size >= 3 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() -> "mp3"
                head.size >= 2 && head[0] == 0xFF.toByte() && (head[1].toInt() and 0xE0) == 0xE0 -> "mp3"
                head.size >= 8 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                    head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() -> "m4a"
                head.size >= 4 && head[0] == 'O'.code.toByte() && head[1] == 'g'.code.toByte() &&
                    head[2] == 'g'.code.toByte() && head[3] == 'S'.code.toByte() -> "ogg"
                else -> null
            }

        /**
         * Aceita múltiplos servidores separados por vírgula/ponto-e-vírgula/nova linha, com chave opcional
         * inline no formato `https://meu-servidor:8000|minha_api_key` ou herdada de [defaultApiKey].
         */
        internal fun parseCustomServerSpecs(
            raw: String?,
            defaultApiKey: String? = null,
        ): List<CustomServerSpec> {
            val fallbackKey = defaultApiKey?.trim()?.takeIf(String::isNotEmpty)
            return raw.orEmpty()
                .split(CUSTOM_URL_SPLIT)
                .mapNotNull { token ->
                    val trimmed = token.trim()
                    if (trimmed.isEmpty()) return@mapNotNull null
                    val pipe = trimmed.indexOf('|')
                    val rawUrl = if (pipe >= 0) trimmed.substring(0, pipe) else trimmed
                    val inlineKey = if (pipe >= 0) trimmed.substring(pipe + 1).trim().takeIf(String::isNotEmpty) else null
                    val cleanUrl = sanitizeBaseUrl(rawUrl) ?: return@mapNotNull null
                    CustomServerSpec(baseUrl = cleanUrl, apiKey = inlineKey ?: fallbackKey)
                }
                .distinctBy { it.baseUrl }
        }

        internal fun parseCustomServerUrls(raw: String?): List<String> =
            parseCustomServerSpecs(raw).map { it.baseUrl }

        internal fun qobuzRestQualityFallbackOrder(requestedQuality: Int): List<String> =
            when (requestedQuality) {
                MP3_320_QUALITY -> listOf("mp3")
                6 -> listOf("flac")
                7 -> listOf("hi24", "flac")
                else -> listOf("hi96", "hi24", "flac")
            }

        internal fun qualityFallbackOrder(requestedQuality: Int): List<Int> =
            when (requestedQuality) {
                5 -> listOf(5)
                6 -> listOf(6)
                7 -> listOf(7, 6)
                else -> listOf(27, 7, 6)
            }

        internal fun sanitizeBaseUrl(raw: String?): String? {
            val trimmed = raw?.trim()?.trimEnd('/')?.takeIf(String::isNotEmpty) ?: return null
            val parsed = trimmed.toHttpUrlOrNull() ?: return null
            if (parsed.scheme != "https" && parsed.scheme != "http") return null
            return trimmed
        }

        internal fun readPrefixBytes(body: okhttp3.ResponseBody, maxBytes: Int): ByteArray {
            val out = ByteArray(maxBytes)
            var offset = 0
            body.byteStream().use { stream ->
                while (offset < maxBytes) {
                    val n = stream.read(out, offset, maxBytes - offset)
                    if (n <= 0) break
                    offset += n
                }
            }
            return if (offset == maxBytes) out else out.copyOf(offset)
        }

        internal fun isAllowedStreamUrl(url: String): Boolean {
            val parsed = url.toHttpUrlOrNull() ?: return false
            return parsed.scheme == "https" || parsed.scheme == "http"
        }
    }
}

private fun JsonObject.optObject(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.optArray(key: String): JsonArray? = this[key] as? JsonArray
private fun JsonObject.optString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content?.takeIf { it != "null" }
private fun JsonObject.optInt(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.optLong(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
private fun JsonObject.optDouble(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.optBoolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
