package re.muwmix.yuma.flaccore.community

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
)

/**
 * Motor comunitário lossless sem conta própria, reunindo:
 * - Monochrome (API oficial v2 em api.jukebox.work + failover legado com sessão via verificação web)
 * - Servidores customizados (Monochrome Relay v2, Echo lossless-extension ou Qobuz-DL próprio)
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

    private val cooldownUntilMs = ConcurrentHashMap<CommunityBackend, Long>()
    private val monochromeMirrorCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val monochromeMirrorCursor = java.util.concurrent.atomic.AtomicInteger(0)
    private val consecutiveFailures = ConcurrentHashMap<CommunityBackend, Int>()
    private val monochromeSessionMutex = Mutex()
    @Volatile
    private var monochromeFailedChecks = 0
    @Volatile
    private var monochromeLastFailedAtMs = 0L

    /** Sessão que a rota nova não aceitou: não vale a pena perguntar de novo com ela. */
    @Volatile
    private var sessionRefusedByPlay: String? = null

    private val searchCacheLock = Any()
    private val searchCache = object : LinkedHashMap<String, CandidateTrack>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CandidateTrack>?): Boolean =
            size > SEARCH_CACHE_MAX
    }

    suspend fun isEnabled(): Boolean = config.losslessEnabled() && config.enabled()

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
        consecutiveFailures.clear()
        monochromeFailedChecks = 0
        monochromeLastFailedAtMs = 0L
    }

    private suspend fun resolveInternal(
        query: TrackQuery,
        requestedQuality: Int,
        bypassRateLimit: Boolean,
    ): CommunityResolvedStream? {
        val selected = config.selectedBackend()
        val region = config.region().trim().uppercase(Locale.US).ifBlank { "US" }
        val customUrls = parseCustomServerUrls(config.customServerUrl())

        val backendsToTry = buildBackendOrder(selected, customUrls.firstOrNull(), requestedQuality)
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
            val baseUrl = resolveBaseUrl(backend, customUrls.firstOrNull()) ?: continue
            val client = if (bypassRateLimit) streamingHttpClient else httpClient
            val resolved =
                try {
                    resolveWithBackend(client, backend, baseUrl, customUrls, query, requestedQuality, region)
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
                logger.i("${backend.id} served '${query.title}' (${resolved.codec} ${resolved.bitDepth}b/${resolved.sampleRateHz}Hz)")
                return resolved
            }
        }
        // Servidores comunitários caem com frequência: o app segue para a próxima fonte sem esperar por eles.
        if (!bypassRateLimit && unanswered != null) {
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
        return when (selected) {
            CommunityBackend.AUTO -> buildList {
                if (!customUrl.isNullOrBlank()) add(CommunityBackend.CUSTOM)
                if (!wants320) addAll(CommunityBackend.AUTO_FAILOVER_ORDER)
            }
            CommunityBackend.MONOCHROME -> if (wants320) emptyList() else listOf(CommunityBackend.MONOCHROME)
            CommunityBackend.CUSTOM -> if (!customUrl.isNullOrBlank()) listOf(CommunityBackend.CUSTOM) else emptyList()
        }
    }

    internal fun resolveBaseUrl(backend: CommunityBackend, customUrl: String?): String? {
        baseUrlOverrides[backend]?.let { raw ->
            return if (backend == CommunityBackend.MONOCHROME) raw.trim() else sanitizeBaseUrl(raw)
        }
        return if (backend == CommunityBackend.CUSTOM) customUrl else backend.defaultBaseUrl.takeIf(String::isNotBlank)
    }

    private suspend fun activeMonochromeSession(): String? {
        val token = config.monochromeSessionToken().trim()
        if (token.isEmpty()) return null
        val expiresSec = config.monochromeSessionExpiresSec()
        val nowSec = clockMs() / 1000L
        if (expiresSec > 0L && expiresSec <= nowSec + 60L) return null
        return token
    }

    private suspend fun ensureMonochromeSession(forceRefresh: Boolean = false): String? {
        if (!forceRefresh) {
            activeMonochromeSession()?.let { return it }
        }
        val check = monochromeWebCheck ?: return null
        return monochromeSessionMutex.withLock {
            if (!forceRefresh) {
                activeMonochromeSession()?.let { return@withLock it }
            }
            val restMs = MONOCHROME_CHECK_REST_MS[monochromeFailedChecks.coerceAtMost(MONOCHROME_CHECK_REST_MS.lastIndex)]
            if (clockMs() - monochromeLastFailedAtMs < restMs) {
                logger.d("monochrome web check resting (${restMs / 1000}s after $monochromeFailedChecks failures)")
                return@withLock null
            }
            logger.i("starting Monochrome web check")
            val challengeToken = check.run(MONOCHROME_CHALLENGE_URL, TURNSTILE_FIELD)
            if (challengeToken.isNullOrBlank()) {
                monochromeFailedChecks++
                monochromeLastFailedAtMs = clockMs()
                logger.w("monochrome web check cancelled or returned no token")
                return@withLock null
            }
            val exchanged = exchangeMonochromeSession(httpClient, challengeToken, monochromeSessionEndpoint)
            if (exchanged == null) {
                monochromeFailedChecks++
                monochromeLastFailedAtMs = clockMs()
                logger.w("monochrome session exchange failed")
                return@withLock null
            }
            monochromeFailedChecks = 0
            config.saveMonochromeSession(exchanged.session, exchanged.expiresSec)
            logger.i("monochrome session active (expires in ${(exchanged.expiresSec - clockMs() / 1000L).coerceAtLeast(0L)}s)")
            exchanged.session
        }
    }

    private suspend fun resolveWithBackend(
        client: OkHttpClient,
        backend: CommunityBackend,
        baseUrl: String,
        customUrls: List<String>,
        query: TrackQuery,
        requestedQuality: Int,
        region: String,
    ): CommunityResolvedStream? = withContext(Dispatchers.IO) {
        when (backend) {
            CommunityBackend.CUSTOM -> {
                val urls = customUrls.ifEmpty { listOf(baseUrl) }
                var failure: Throwable? = null
                for (url in urls) {
                    runCatching {
                        resolveQobuzDlStyle(client, backend, url, query, requestedQuality, region)
                            ?: resolveRelayOrEchoCustom(client, url, query, requestedQuality)
                    }.onFailure { failure = it }.getOrNull()?.let { return@withContext it }
                }
                failure?.let { throw BackendUnansweredException("custom server failed: ${it.message}") }
                null
            }

            CommunityBackend.MONOCHROME -> if (requestedQuality == MP3_320_QUALITY) null else resolveMonochrome(client, baseUrl, query)
            CommunityBackend.AUTO -> null
        }
    }

    /**
     * Compatível com servidores customizados Monochrome Relay (`X-Relay-Client: relay/2`,
     * `/search` -> `data` + `/s/{id}?q=flac`) e Echo lossless-extension (`/search` -> `tracks` + `/stream/{id}`)
     * numa única chamada `/search` por URL.
     */
    private suspend fun resolveRelayOrEchoCustom(
        client: OkHttpClient,
        baseUrl: String,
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
        var detectedRelay = false
        val track = findCandidate(CommunityBackend.CUSTOM, query) { term ->
            val url = "$baseUrl/search".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("q", term)
                ?.addQueryParameter("n", "8")
                ?.addQueryParameter("quality", qualityParam)
                ?.build()
                ?: return@findCandidate emptyList()
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("X-Relay-Client", "relay/2")
                .build()
            val root = executeJson(client, req, CommunityBackend.CUSTOM) ?: return@findCandidate emptyList()
            val relayRows = root.optArray("data")
            if (relayRows != null) {
                detectedRelay = true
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
            val echoItems = root.optArray("tracks") ?: return@findCandidate emptyList()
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

        if (detectedRelay) {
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
                .build()
            return try {
                executeCancellable(client, probeReq) { resp, call ->
                    if (!resp.isSuccessful) return@executeCancellable null
                    val streamLink = resp.header("X-Relay-Stream")?.takeIf { it.startsWith("$origin/") } ?: return@executeCancellable null
                    val totalBytes = parseContentLengthFromProbe(resp.code, resp.header("Content-Range"))
                    val head = readPrefixBytes(resp.body, 42)
                    if (resp.code == 200) call.cancel()
                    if (wants320) {
                        val lossyCodec = sniffLossyAudioCodec(head) ?: return@executeCancellable null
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
        )
    }

    private suspend fun resolveQobuzDlStyle(
        client: OkHttpClient,
        backend: CommunityBackend,
        baseUrl: String,
        query: TrackQuery,
        requestedQuality: Int,
        region: String,
    ): CommunityResolvedStream? {
        val track = findCandidate(backend, query) { term ->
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
                .build()
            val root = executeJson(client, req, backend) ?: return@findCandidate emptyList()
            if (root.optBoolean("success") == false) {
                val err = root.optString("error").orEmpty()
                if (err.contains("captcha", ignoreCase = true)) {
                    throw BackendTroubleException("captcha required", CAPTCHA_COOLDOWN_MS)
                }
                return@findCandidate emptyList()
            }
            val items = root.optObject("data")?.optObject("tracks")?.optArray("items") ?: return@findCandidate emptyList()
            parseQobuzItems(items)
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
            )
        }
        return null
    }

    private suspend fun resolveMonochrome(
        client: OkHttpClient,
        baseUrl: String,
        query: TrackQuery,
    ): CommunityResolvedStream? {
        if (useMonochromeV2) {
            val v2Root = baseUrlOverrides[CommunityBackend.MONOCHROME]?.let(::sanitizeBaseUrl) ?: MONOCHROME_API_ROOT
            val now = clockMs()
            val v2Blocked = (monochromeMirrorCooldownUntilMs[v2Root] ?: 0L) > now
            if (!v2Blocked) {
                when (val v2 = resolveMonochromeV2(client, v2Root, query)) {
                    is MonochromeV2Result.Found -> return v2.stream
                    MonochromeV2Result.NotAvailable -> return null
                    is MonochromeV2Result.Unanswered -> {
                        if (baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME) || !v2.shouldTryLegacy) {
                            throw BackendUnansweredException(v2.reason)
                        }
                        logger.w("monochrome v2 ($v2Root) unavailable (${v2.reason}); falling back to legacy mirrors")
                    }
                }
            } else if (baseUrlOverrides.containsKey(CommunityBackend.MONOCHROME)) {
                throw BackendUnansweredException("monochrome v2 in cooldown")
            }
        }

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
            ensureMonochromeSession() ?: throw BackendUnansweredException("no monochrome session")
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
                            config.clearMonochromeSession()
                            sessionToken = ensureMonochromeSession(forceRefresh = true) ?: throw BackendUnansweredException("no monochrome session")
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
                    config.clearMonochromeSession()
                    sessionToken = ensureMonochromeSession(forceRefresh = true) ?: throw BackendUnansweredException("no monochrome session")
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
     * Protocolo oficial atual do Monochrome (`api.jukebox.work`):
     * 1. `GET /catalog/search?q=...` (retorna IDs `x:...`, ISRC, duração e metadados completos);
     * 2. `GET /v2/play/{trackId}?q=lossless&s={session}` com retry `&failed={rid}` em até 3 fontes
     *    e refresh automático de sessão em HTTP 401 / `SESSION_REQUIRED`.
     */
    private suspend fun resolveMonochromeV2(
        client: OkHttpClient,
        v2Root: String,
        query: TrackQuery,
    ): MonochromeV2Result {
        var searchRespondedOk = false
        val matchedTrack =
            try {
                findCandidate(CommunityBackend.MONOCHROME, query) { term ->
                    val url = "$v2Root/catalog/search".toHttpUrlOrNull()
                        ?.newBuilder()
                        ?.addQueryParameter("q", term)
                        ?.build()
                        ?: return@findCandidate emptyList()
                    val req = Request.Builder()
                        .url(url)
                        .get()
                        .header("Accept", "application/json")
                        .header("User-Agent", DESKTOP_USER_AGENT)
                        .build()
                    val root = executeMonochromeSearchJson(client, req)
                    searchRespondedOk = true
                    val items = root.optArray("tracks") ?: return@findCandidate emptyList()
                    parseMonochromeTrackItems(items)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                monochromeMirrorCooldownUntilMs[v2Root] = clockMs() + MONOCHROME_MIRROR_COOLDOWN_MS
                logger.w("monochrome v2 search failed on $v2Root (${e.message})")
                return MonochromeV2Result.Unanswered("monochrome v2 search failed: ${e.message}", shouldTryLegacy = true)
            }

        val track = matchedTrack ?: return if (searchRespondedOk) {
            MonochromeV2Result.NotAvailable
        } else {
            MonochromeV2Result.Unanswered("monochrome v2 search produced no response", shouldTryLegacy = true)
        }

        monochromeMirrorCooldownUntilMs.remove(v2Root)
        val isProtected = isProtectedMonochromeHost(v2Root)
        var sessionToken = if (isProtected) {
            ensureMonochromeSession() ?: return MonochromeV2Result.Unanswered("no monochrome session", shouldTryLegacy = false)
        } else {
            activeMonochromeSession()
        }

        var failedGrant: String? = null
        var refreshedSessionOnce = false
        var sourceIndex = 0
        while (sourceIndex < MONOCHROME_PLAY_SOURCES) {
            val url = "$v2Root/v2/play/".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addPathSegment(track.id)
                ?.addQueryParameter("q", "lossless")
                ?.apply {
                    failedGrant?.let { addQueryParameter("failed", it) }
                    if (!sessionToken.isNullOrBlank()) addQueryParameter("s", sessionToken)
                }
                ?.build()
                ?: return MonochromeV2Result.Unanswered("invalid monochrome v2 play url", shouldTryLegacy = false)
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()

            val playResponse =
                try {
                    executeCancellable(client, request) { resp, _ ->
                        val retryAfterSec = resp.header("Retry-After")?.toLongOrNull()
                        val bodyText = resp.body.string()
                        val obj = runCatching { json.parseToJsonElement(bodyText).jsonObject }.getOrNull()
                        Triple(resp.code, retryAfterSec, obj)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    monochromeMirrorCooldownUntilMs[v2Root] = clockMs() + MONOCHROME_MIRROR_COOLDOWN_MS
                    logger.w("monochrome v2 play unreachable for '${query.title}' (${e.javaClass.simpleName})")
                    return MonochromeV2Result.Unanswered("monochrome v2 play unreachable", shouldTryLegacy = true)
                }

            val (code, retryAfterSec, grant) = playResponse
            val errorCode = grant?.optString("error").orEmpty()
            if (code == 401 || errorCode.equals("SESSION_REQUIRED", ignoreCase = true)) {
                if (!refreshedSessionOnce) {
                    refreshedSessionOnce = true
                    logger.w("monochrome v2 returned 401/SESSION_REQUIRED for '${query.title}'; refreshing session")
                    config.clearMonochromeSession()
                    sessionToken = ensureMonochromeSession(forceRefresh = true)
                        ?: return MonochromeV2Result.Unanswered("no monochrome session", shouldTryLegacy = false)
                    continue
                }
                return MonochromeV2Result.Unanswered("monochrome session rejected (401)", shouldTryLegacy = false)
            }
            if (code == 404 || errorCode.equals("NOT_AVAILABLE", ignoreCase = true)) {
                logger.i("monochrome v2 has no lossless stream for '${query.title}' (HTTP $code ${errorCode.ifBlank { "NOT_AVAILABLE" }})")
                return MonochromeV2Result.NotAvailable
            }
            if (code == 429 || errorCode.equals("RATE_LIMITED", ignoreCase = true)) {
                val backoffSec = (retryAfterSec ?: grant?.optInt("retryAfter")?.toLong() ?: 15L).coerceIn(5L, 180L)
                rateLimiter.reportRateLimited(rateLimitKey(CommunityBackend.MONOCHROME), backoffSec * 1000L)
                logger.w("monochrome v2 rate limited for '${query.title}' (retryAfter=${backoffSec}s)")
                return MonochromeV2Result.Unanswered("monochrome v2 rate limited", shouldTryLegacy = false)
            }
            if (code !in 200..299 || grant == null) {
                monochromeMirrorCooldownUntilMs[v2Root] = clockMs() + MONOCHROME_MIRROR_COOLDOWN_MS
                logger.w("monochrome v2 play returned HTTP $code (${errorCode.ifBlank { "?" }}) for '${query.title}'")
                return MonochromeV2Result.Unanswered("monochrome v2 HTTP $code", shouldTryLegacy = true)
            }

            val streamUrl = grant.optString("url")?.takeIf(::isAllowedStreamUrl)
            val format = grant.optString("format").orEmpty()
            val saysLossy = grant.optBoolean("lossless") == false ||
                (format.isNotBlank() && !format.contains("flac", ignoreCase = true))
            val probe = streamUrl?.takeUnless { saysLossy }?.let { probeFlacHeader(client, it) }
            if (streamUrl != null && probe != null) {
                monochromeMirrorCooldownUntilMs.remove(v2Root)
                logger.i("monochrome v2 served '${query.title}' in FLAC (source ${sourceIndex + 1})")
                return MonochromeV2Result.Found(
                    CommunityResolvedStream(
                        backend = CommunityBackend.MONOCHROME,
                        url = streamUrl,
                        codec = "flac",
                        bitDepth = probe.header.bitsPerSample,
                        sampleRateHz = probe.header.sampleRateHz,
                        confidence = track.confidence,
                        coverArtUrl = track.coverArtUrl,
                        sourceTrackId = track.id,
                        trackInfo = track.trackInfo,
                        expiresAtMs = (grant["exp"] as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { sec -> sec > 0L }?.times(1000L),
                        contentLengthBytes = probe.contentLengthBytes,
                    ),
                )
            }

            logger.w(
                "monochrome v2 has no FLAC for '${query.title}' in source ${sourceIndex + 1} (format=${format.ifBlank { "?" }})",
            )
            val grantId = grant.optString("rid")?.takeIf(String::isNotBlank)
            if (grantId == null || grantId == failedGrant) break
            failedGrant = grantId
            sourceIndex++
        }
        return MonochromeV2Result.NotAvailable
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
            val probe = streamUrl?.takeUnless { saysLossy }?.let { probeFlacHeader(client, it) }
            if (streamUrl != null && probe != null) {
                logger.i("monochrome play route served '${query.title}' in FLAC (source ${it + 1})")
                return CommunityResolvedStream(
                    backend = CommunityBackend.MONOCHROME,
                    url = streamUrl,
                    codec = "flac",
                    bitDepth = probe.header.bitsPerSample,
                    sampleRateHz = probe.header.sampleRateHz,
                    confidence = track.confidence,
                    coverArtUrl = track.coverArtUrl,
                    sourceTrackId = track.id,
                    trackInfo = track.trackInfo,
                    expiresAtMs = (grant["exp"] as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { sec -> sec > 0L }?.times(1000L),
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

    private data class FlacProbeResult(
        val header: FlacStreamHeaderInfo,
        val contentLengthBytes: Long?,
    )

    private suspend fun probeFlacHeader(
        client: OkHttpClient,
        url: String,
    ): FlacProbeResult? {
        val request = Request.Builder().url(url).get()
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Range", "bytes=0-41")
            .build()
        return try {
            executeCancellable(client, request) { resp, call ->
                if (!resp.isSuccessful) return@executeCancellable null
                val totalBytes = parseContentLengthFromProbe(resp.code, resp.header("Content-Range"))
                val head = readPrefixBytes(resp.body, 42).also { if (resp.code == 200) call.cancel() }
                val header = FlacStreamHeaderInfo.parse(head) ?: return@executeCancellable null
                FlacProbeResult(header, totalBytes)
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
    ): CandidateTrack? {
        val cacheKey = "${backend.id}|${query.isrc?.uppercase(Locale.US).orEmpty()}|${query.artist.lowercase(Locale.US)}|${query.title.lowercase(Locale.US)}|${query.durationMs?.div(1000) ?: 0}"
        synchronized(searchCacheLock) {
            searchCache[cacheKey]?.let { return it }
        }
        // O /search/tracks do Monochrome não indexa ISRC: gastar a primeira tentativa nele devolve faixas aleatórias
        // e impede tentar o artista principal / título limpo. Mantemos o ISRC no scorer (QobuzCandidateMatcher).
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
            val best = candidates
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
                .maxByOrNull { it.second }
            if (best != null) {
                val matched = CandidateTrack(
                    id = best.first.id,
                    confidence = best.second,
                    bitDepth = best.first.bitDepth,
                    samplingRateKhz = best.first.samplingRateKhz,
                    coverArtUrl = best.first.coverArtUrl,
                    trackInfo = best.first.trackInfo,
                )
                synchronized(searchCacheLock) { searchCache[cacheKey] = matched }
                return matched
            }
        }
        return null
    }

    private suspend fun executeJson(client: OkHttpClient, request: Request, backend: CommunityBackend): JsonObject? =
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

    /** O servidor não chegou a dizer se tem a faixa (sem sessão, todos os espelhos fora): não conta como falha dele. */
    private class BackendUnansweredException(message: String) : RuntimeException(message)

    private class BackendTroubleException(message: String, val cooldownMs: Long) : RuntimeException(message)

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

        /** Nós ativos do Monochrome: API oficial v2 primeiro, com failover para espelhos legados saudáveis. */
        val MONOCHROME_MIRROR_URLS: List<String> = listOf(
            MONOCHROME_API_ROOT,
            "https://apiv2n2.monochrome.st",
            "https://apiv2.monochrome.st/default",
        )
        private val MONOCHROME_LEGACY_MIRROR_URLS: List<String> = listOf(
            "https://apiv2n2.monochrome.st",
            "https://apiv2.monochrome.st/default",
        )
        private const val MONOCHROME_MIRROR_COOLDOWN_MS = 3 * 60_000L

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

        internal fun parseContentLengthFromProbe(code: Int, contentRange: String?): Long? {
            if (code != 206) return null
            val fromRange = contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull()
            return fromRange?.takeIf { it > 0L }
        }
        private val RELAY_ARTIST_JOIN = Regex("""(?<! )&(?! )""")
        private val CUSTOM_URL_SPLIT = Regex("""[,;\n]+""")
        private const val SEARCH_CACHE_MAX = 256
        private const val FAILURE_THRESHOLD = 2
        private const val DEFAULT_ERROR_COOLDOWN_MS = 2 * 60_000L
        private const val CAPTCHA_COOLDOWN_MS = 5 * 60_000L
        const val MP3_320_QUALITY = 5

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

        internal fun parseCustomServerUrls(raw: String?): List<String> =
            raw.orEmpty()
                .split(CUSTOM_URL_SPLIT)
                .mapNotNull(::sanitizeBaseUrl)
                .distinct()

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
private fun JsonObject.optDouble(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
private fun JsonObject.optBoolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
