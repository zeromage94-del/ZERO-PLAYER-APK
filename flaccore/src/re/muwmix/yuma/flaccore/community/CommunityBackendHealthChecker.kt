package re.muwmix.yuma.flaccore.community

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Testa sob demanda a disponibilidade e latência de cada backend comunitário (portado do MuSicX
 * e estendido para os backends do Echo Music lossless-extension + servidor customizado).
 */
class CommunityBackendHealthChecker(
    baseClient: OkHttpClient = OkHttpClient(),
) {
    enum class Status { ONLINE, REACHABLE, OFFLINE }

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

    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun buildTargets(customServerUrl: String? = null): List<Target> = buildList {
        CommunityLosslessSource.sanitizeBaseUrl(customServerUrl)?.let { custom ->
            add(Target(CommunityBackend.CUSTOM, "$custom/api/get-music?q=test&offset=0"))
        }
        add(Target(CommunityBackend.MONOKENNY, "${CommunityBackend.MONOKENNY.defaultBaseUrl}/api/get-music?q=test&offset=0"))
        add(Target(CommunityBackend.TRYPT, "${CommunityBackend.TRYPT.defaultBaseUrl}/api/get-music?q=test&offset=0", tokenCountry = "US"))
        add(Target(CommunityBackend.SQUID, "${CommunityBackend.SQUID.defaultBaseUrl}/api/get-music?q=test&offset=0", tokenCountry = "US"))
        add(Target(CommunityBackend.QOBUZ_DL, "${CommunityBackend.QOBUZ_DL.defaultBaseUrl}/api/get-music?q=test&offset=0"))
        add(Target(CommunityBackend.JUMO, "${CommunityBackend.JUMO.defaultBaseUrl}/"))
        add(Target(CommunityBackend.MONOCHROME, "${CommunityBackend.MONOCHROME.defaultBaseUrl}/search/tracks?q=test&limit=1"))
        add(Target(CommunityBackend.INSTABLE, "${CommunityBackend.INSTABLE.defaultBaseUrl}/api/search?q=test"))
    }

    suspend fun checkAll(customServerUrl: String? = null): List<Result> = coroutineScope {
        buildTargets(customServerUrl).map { target ->
            async(Dispatchers.IO) { check(target) }
        }.awaitAll()
    }

    suspend fun check(target: Target): Result = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        val request = Request.Builder()
            .url(target.endpoint)
            .get()
            .header("Accept", "application/json,text/html,*/*")
            .header("User-Agent", CommunityLosslessSource.BROWSER_USER_AGENT)
            .apply {
                target.tokenCountry?.let { header("Token-Country", it) }
            }
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                val elapsed = (System.nanoTime() - started) / 1_000_000L
                val status = when (response.code) {
                    in 200..299 -> Status.ONLINE
                    in 300..499 -> Status.REACHABLE
                    else -> Status.OFFLINE
                }
                val msg = when (response.code) {
                    in 200..299 -> "HTTP ${response.code}"
                    401, 403 -> "HTTP ${response.code} (bloqueado/captcha)"
                    429 -> "HTTP 429 (limite)"
                    else -> "HTTP ${response.code}"
                }
                Result(target = target, status = status, latencyMs = elapsed, message = msg)
            }
        }.getOrElse { error ->
            Result(
                target = target,
                status = Status.OFFLINE,
                latencyMs = null,
                message = error.message ?: error.javaClass.simpleName,
            )
        }
    }
}
