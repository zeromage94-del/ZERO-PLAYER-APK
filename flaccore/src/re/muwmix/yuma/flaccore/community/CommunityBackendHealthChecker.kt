package re.muwmix.yuma.flaccore.community

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    ): List<Target> = buildList {
        CommunityLosslessSource.parseCustomServerUrls(customServerUrl).forEach { custom ->
            add(Target(CommunityBackend.CUSTOM, custom))
        }
        val monoQuery = if (!monochromeSessionToken.isNullOrBlank()) "&s=$monochromeSessionToken" else ""
        add(Target(CommunityBackend.MONOCHROME, "${CommunityBackend.MONOCHROME.defaultBaseUrl}/search/tracks?q=Creep&limit=1$monoQuery"))
        add(Target(CommunityBackend.JUMO, "${CommunityBackend.JUMO.defaultBaseUrl}/search?query=Creep&limit=1&region=FR"))
        add(Target(CommunityBackend.QOBUZ_DL, "${CommunityBackend.QOBUZ_DL.defaultBaseUrl}/api/get-music?q=Creep&offset=0"))
        add(Target(CommunityBackend.INSTABLE, "${CommunityBackend.INSTABLE.defaultBaseUrl}/api/search?q=Creep"))
        add(Target(CommunityBackend.MONOKENNY, "${CommunityBackend.MONOKENNY.defaultBaseUrl}/api/get-music?q=Creep&offset=0"))
        add(Target(CommunityBackend.TRYPT, "${CommunityBackend.TRYPT.defaultBaseUrl}/api/get-music?q=Creep&offset=0", tokenCountry = "US"))
        add(Target(CommunityBackend.SQUID, "${CommunityBackend.SQUID.defaultBaseUrl}/api/get-music?q=Creep&offset=0", tokenCountry = "US"))
    }

    suspend fun checkAll(
        customServerUrl: String? = null,
        monochromeSessionToken: String? = null,
        monochromeSessionExpiresSec: Long = 0L,
    ): List<Result> = coroutineScope {
        val nowSec = System.currentTimeMillis() / 1000L
        val hasFreshMonoSession = !monochromeSessionToken.isNullOrBlank() &&
            (monochromeSessionExpiresSec == 0L || monochromeSessionExpiresSec > nowSec + 60L)
        buildTargets(customServerUrl, monochromeSessionToken.takeIf { hasFreshMonoSession }).map { target ->
            async(Dispatchers.IO) { check(target, hasFreshMonoSession) }
        }.awaitAll()
    }

    suspend fun check(target: Target, hasFreshMonoSession: Boolean = false): Result = withContext(Dispatchers.IO) {
        if (target.backend == CommunityBackend.CUSTOM) {
            return@withContext checkCustomServer(target)
        }
        if (target.backend == CommunityBackend.MONOCHROME) {
            return@withContext checkMonochromeMirrors(target, hasFreshMonoSession)
        }
        checkEndpoint(target, target.endpoint, hasFreshMonoSession)
    }

    private suspend fun checkMonochromeMirrors(
        target: Target,
        hasFreshMonoSession: Boolean,
    ): Result = coroutineScope {
        val results = CommunityLosslessSource.MONOCHROME_MIRROR_URLS.map { base ->
            async(Dispatchers.IO) {
                checkEndpoint(target, "$base/search/tracks?q=Creep&limit=1", hasFreshMonoSession)
            }
        }.awaitAll()
        val reachable = results.filter { it.status == Status.ONLINE || it.status == Status.NEEDS_SESSION }
        val total = results.size
        if (reachable.isEmpty()) {
            return@coroutineScope results.firstOrNull() ?: Result(target, Status.OFFLINE, null, "0/$total nós")
        }
        val fastest = reachable.minByOrNull { it.latencyMs ?: Long.MAX_VALUE } ?: reachable.first()
        val nodesLabel = "${reachable.size}/$total nós"
        if (!hasFreshMonoSession) {
            Result(target, Status.NEEDS_SESSION, fastest.latencyMs, "ative a sessão acima · $nodesLabel")
        } else {
            Result(target, Status.ONLINE, fastest.latencyMs, "${fastest.latencyMs ?: 0}ms · $nodesLabel")
        }
    }

    private fun checkCustomServer(target: Target): Result {
        val base = target.endpoint.trimEnd('/')
        val probes = listOf(
            "$base/search?q=Creep&n=1" to mapOf("X-Relay-Client" to "relay/2"),
            "$base/api/get-music?q=Creep&offset=0" to emptyMap(),
            "$base/search?q=Creep" to emptyMap(),
        )
        var lastResult: Result? = null
        for ((url, extraHeaders) in probes) {
            val res = checkEndpoint(target, url, hasFreshMonoSession = true, extraHeaders = extraHeaders)
            if (res.status == Status.ONLINE) return res
            lastResult = res
        }
        return lastResult ?: Result(target, Status.OFFLINE, null, "inacessível")
    }

    private fun checkEndpoint(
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
        return runCatching {
            client.newCall(request).execute().use { response ->
                val elapsed = (System.nanoTime() - started) / 1_000_000L
                val body = response.body.string()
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
        }.getOrElse { error ->
            Result(
                target = target,
                status = Status.OFFLINE,
                latencyMs = null,
                message = error.message?.take(60) ?: error.javaClass.simpleName,
            )
        }
    }
}
