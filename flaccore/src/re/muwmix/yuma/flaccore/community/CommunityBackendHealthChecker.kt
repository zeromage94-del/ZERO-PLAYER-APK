package re.muwmix.yuma.flaccore.community

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Testa sob demanda a disponibilidade real (JSON de busca válido + sessão ativa quando exigida)
 * de cada backend comunitário. Não marca páginas HTML de SPA nem respostas 400/401 como prontas.
 */
class CommunityBackendHealthChecker(
    baseClient: OkHttpClient = OkHttpClient(),
) {
    enum class Status { ONLINE, NEEDS_SESSION, OFFLINE }

    data class Target(
        val backend: CommunityBackend,
        val endpoint: String,
        val tokenCountry: String? = null,
        val apiKey: String? = null,
    )

    data class Result(
        val target: Target,
        val status: Status,
        val latencyMs: Long?,
        val message: String,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun buildTargets(
        customServerUrl: String? = null,
        monochromeSessionToken: String? = null,
        customServerApiKey: String? = null,
    ): List<Target> = buildList {
        CommunityLosslessSource.parseCustomServerSpecs(customServerUrl, customServerApiKey).forEach { custom ->
            add(Target(CommunityBackend.CUSTOM, custom.baseUrl, apiKey = custom.apiKey))
        }
        val monoUrl = monochromeHealthProbeUrl(CommunityBackend.MONOCHROME.defaultBaseUrl, monochromeSessionToken)
        add(Target(CommunityBackend.MONOCHROME, monoUrl))
    }

    private fun monochromeHealthProbeUrl(base: String, monochromeSessionToken: String? = null): String {
        val clean = base.trimEnd('/')
        val isV2 = clean.contains("jukebox.work", ignoreCase = true)
        val monoQuery = if (!monochromeSessionToken.isNullOrBlank()) "&s=$monochromeSessionToken" else ""
        return if (isV2) {
            "$clean/catalog/search?q=Creep"
        } else {
            "$clean/search/tracks?q=Creep&limit=1$monoQuery"
        }
    }

    suspend fun checkAll(
        customServerUrl: String? = null,
        monochromeSessionToken: String? = null,
        monochromeSessionExpiresSec: Long = 0L,
        customServerApiKey: String? = null,
    ): List<Result> = coroutineScope {
        val nowSec = System.currentTimeMillis() / 1000L
        val hasFreshMonoSession = !monochromeSessionToken.isNullOrBlank() &&
            (monochromeSessionExpiresSec == 0L || monochromeSessionExpiresSec > nowSec + 60L)
        buildTargets(
            customServerUrl = customServerUrl,
            monochromeSessionToken = monochromeSessionToken.takeIf { hasFreshMonoSession },
            customServerApiKey = customServerApiKey,
        ).map { target ->
            async(Dispatchers.IO) { check(target, hasFreshMonoSession) }
        }.awaitAll()
    }

    suspend fun check(target: Target, hasFreshMonoSession: Boolean = false): Result = withContext(Dispatchers.IO) {
        if (target.backend == CommunityBackend.CUSTOM) {
            return@withContext checkCustomServer(target)
        }
        if (target.backend == CommunityBackend.MONOCHROME) {
            return@withContext checkMonochromePrimary(target, hasFreshMonoSession)
        }
        checkEndpoint(target, target.endpoint, hasFreshMonoSession)
    }

    private suspend fun checkMonochromePrimary(
        target: Target,
        hasFreshMonoSession: Boolean,
    ): Result {
        val primary = checkEndpoint(
            target = target,
            endpoint = monochromeHealthProbeUrl(CommunityLosslessSource.MONOCHROME_API_ROOT),
            hasFreshMonoSession = hasFreshMonoSession,
        )
        if (primary.status == Status.ONLINE || primary.status == Status.NEEDS_SESSION) {
            val sourcesLabel = "api.jukebox.work · 3 fontes"
            return if (!hasFreshMonoSession) {
                Result(target, Status.NEEDS_SESSION, primary.latencyMs, "ative a sessão acima · $sourcesLabel")
            } else {
                Result(target, Status.ONLINE, primary.latencyMs, "${primary.latencyMs ?: 0}ms · $sourcesLabel")
            }
        }
        return primary
    }

    private suspend fun checkCustomServer(target: Target): Result {
        val base = target.endpoint.trimEnd('/')
        val keyHeader = target.apiKey?.takeIf(String::isNotBlank)?.let { mapOf("X-API-Key" to it) }.orEmpty()
        val probes = listOf(
            "$base/search?q=Creep&type=tracks&limit=1" to (keyHeader + ("X-Relay-Client" to "relay/2")),
            "$base/search?q=Creep&n=1" to (keyHeader + ("X-Relay-Client" to "relay/2")),
            "$base/api/get-music?q=Creep&offset=0" to keyHeader,
            "$base/search?q=Creep" to keyHeader,
        )
        var lastResult: Result? = null
        for ((url, extraHeaders) in probes) {
            val res = checkEndpoint(target, url, hasFreshMonoSession = true, extraHeaders = extraHeaders)
            if (res.status == Status.ONLINE) return res
            lastResult = res
        }
        return lastResult ?: Result(target, Status.OFFLINE, null, "inacessível")
    }

    private suspend fun checkEndpoint(
        target: Target,
        endpoint: String,
        hasFreshMonoSession: Boolean,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Result {
        val started = System.nanoTime()
        val request = Request.Builder()
            .url(endpoint)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", CommunityLosslessSource.DESKTOP_USER_AGENT)
            .apply {
                target.tokenCountry?.let { header("Token-Country", it) }
                extraHeaders.forEach { (k, v) -> header(k, v) }
            }
            .build()
        val call = client.newCall(request)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        return try {
            currentCoroutineContext().ensureActive()
            call.execute().use { response ->
                val elapsed = (System.nanoTime() - started) / 1_000_000L
                val body = response.peekBody(MAX_HEALTH_BODY_BYTES).string()
                val contentType = response.header("Content-Type").orEmpty()
                if (!response.isSuccessful) {
                    val msg = when (response.code) {
                        401, 403 -> "HTTP ${response.code} (auth/captcha)"
                        429 -> "HTTP 429 (limite)"
                        else -> "HTTP ${response.code}"
                    }
                    return@use Result(target, Status.OFFLINE, elapsed, msg)
                }
                val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                if (parsed == null || contentType.contains("text/html", ignoreCase = true)) {
                    return@use Result(target, Status.OFFLINE, elapsed, "retornou HTML/não-JSON")
                }
                val successFlag = (parsed["success"] as? JsonPrimitive)?.booleanOrNull
                if (successFlag == false) {
                    return@use Result(target, Status.OFFLINE, elapsed, "API recusou")
                }
                if (target.backend == CommunityBackend.MONOCHROME && !hasFreshMonoSession) {
                    return@use Result(target, Status.NEEDS_SESSION, elapsed, "ative a sessão acima")
                }
                Result(target, Status.ONLINE, elapsed, "${elapsed}ms")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Throwable) {
            Result(
                target = target,
                status = Status.OFFLINE,
                latencyMs = null,
                message = error.message?.take(60) ?: error.javaClass.simpleName,
            )
        } finally {
            cancelHandle?.dispose()
        }
    }

    private companion object {
        const val MAX_HEALTH_BODY_BYTES = 256L * 1024L
    }
}
