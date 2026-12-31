/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.innertube.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.headers
import io.ktor.client.request.parameter
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.userAgent
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import re.muwmix.yuma.innertube.models.YouTubeClient
import re.muwmix.yuma.innertube.proxy.RotatingProxySelector
import re.muwmix.yuma.innertube.utils.sha1
import re.muwmix.yuma.innertube.utils.youtubeLoginCookieValue
import okhttp3.Dns
import java.io.IOException
import java.net.Proxy

internal class InnerTubeHttp {
    private companion object {
        const val HTTP_HEADER_ACCEPT_LANGUAGE = "Accept-Language"
        const val HTTP_HEADER_CACHE_CONTROL = "Cache-Control"
        const val PLAYBACK_TELEMETRY_ACCEPT_LANGUAGE = "en-US,en;q=0.9"
        const val PLAYBACK_TELEMETRY_CACHE_CONTROL = "no-cache"
    }

    object TimingHook {
        @Volatile
        var onRetry: ((attempt: Int, delayMs: Long) -> Unit)? = null
    }

    private var _proxy: Proxy? = null
    var proxy: Proxy?
        get() = _proxy
        set(value) {
            synchronized(this) {
                if (_proxy == value) return
                _proxy = value
                rebuildClient()
            }
        }

    private var _proxyUsername: String? = null
    var proxyUsername: String?
        get() = _proxyUsername
        set(value) {
            synchronized(this) {
                if (_proxyUsername == value) return
                _proxyUsername = value
                rebuildClient()
            }
        }

    private var _proxyPassword: String? = null
    var proxyPassword: String?
        get() = _proxyPassword
        set(value) {
            synchronized(this) {
                if (_proxyPassword == value) return
                _proxyPassword = value
                rebuildClient()
            }
        }

    private var _proxySelector: RotatingProxySelector? = null
    var proxySelector: RotatingProxySelector?
        get() = _proxySelector
        set(value) {
            synchronized(this) {
                if (_proxySelector == value) return
                _proxySelector = value
                rebuildClient()
            }
        }

    private var _dns: Dns = Dns.SYSTEM
    var dns: Dns
        get() = _dns
        set(value) {
            synchronized(this) {
                if (_dns == value) return
                _dns = value
                rebuildClient()
            }
        }

    @Volatile
    private var directClient: HttpClient = createClient(useRotatingSelector = false)

    @Volatile
    private var rotatingClient: HttpClient? = null

    /** Default client: never routes through public rotating proxies (safe for authenticated calls). */
    val client: HttpClient
        get() = directClient

    /**
     * Selects the rotating proxy client only for unauthenticated calls; authenticated Google/YouTube
     * sessions always stay on [directClient] (direct or user-configured proxy).
     */
    fun clientFor(authenticated: Boolean): HttpClient =
        if (authenticated) directClient else (rotatingClient ?: directClient)

    @Synchronized
    fun configureProxy(
        proxy: Proxy?,
        username: String?,
        password: String?,
    ) {
        if (_proxy == proxy && _proxyUsername == username && _proxyPassword == password) return
        _proxy = proxy
        _proxyUsername = username
        _proxyPassword = password
        rebuildClient()
    }

    @Synchronized
    private fun rebuildClient() {
        // Swap atomically without closing the old client mid-flight: all OkHttp engines share
        // SharedHttpClient's connection pool and dispatcher, so in-flight requests drain cleanly.
        directClient = createClient(useRotatingSelector = false)
        rotatingClient = if (proxySelector != null) createClient(useRotatingSelector = true) else null
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun createClient(useRotatingSelector: Boolean) =
        HttpClient(OkHttp) {
            expectSuccess = true

            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        explicitNulls = false
                        encodeDefaults = true
                    },
                )
            }

            install(ContentEncoding) {
                gzip(0.9F)
                deflate(0.8F)
            }

            install(HttpTimeout) {
                requestTimeoutMillis = 15000
                connectTimeoutMillis = 10000
                socketTimeoutMillis = 15000
            }

            engine {
                val okHttpBuilder =
                    SharedHttpClient
                        .newBuilder()
                        .dns(this@InnerTubeHttp.dns)
                val sel = if (useRotatingSelector) this@InnerTubeHttp.proxySelector else null
                if (sel != null) {
                    okHttpBuilder.proxySelector(sel)
                } else if (this@InnerTubeHttp.proxy == null) {
                    okHttpBuilder.proxy(Proxy.NO_PROXY)
                } else {
                    okHttpBuilder.proxy(this@InnerTubeHttp.proxy)
                    if (!proxyUsername.isNullOrBlank() && !proxyPassword.isNullOrBlank()) {
                        val authUsername = proxyUsername.orEmpty()
                        val authPassword = proxyPassword.orEmpty()
                        okHttpBuilder.proxyAuthenticator { _, response ->
                            if (response.request.header("Proxy-Authorization") != null) {
                                return@proxyAuthenticator null
                            }
                            val credential = okhttp3.Credentials.basic(authUsername, authPassword)
                            response.request
                                .newBuilder()
                                .header("Proxy-Authorization", credential)
                                .build()
                        }
                    }
                }
                preconfigured = okHttpBuilder.build()
            }

            defaultRequest {
                url(YouTubeClient.API_URL_YOUTUBE_MUSIC)
            }
        }

    fun HttpRequestBuilder.ytClient(
        client: YouTubeClient,
        setLogin: Boolean = false,
        authState: PlaybackAuthState,
        includeVisitorData: Boolean = true,
    ) {
        val requestOrigin = client.requestOrigin()
        val requestReferer = client.requestReferer()
        contentType(ContentType.Application.Json)
        headers {
            append("X-Goog-Api-Format-Version", "1")
            append("X-YouTube-Client-Name", client.clientId)
            append("X-YouTube-Client-Version", client.clientVersion)
            append("X-Origin", requestOrigin)
            append("Referer", requestReferer)
            if (includeVisitorData) {
                authState.visitorData?.let { append("X-Goog-Visitor-Id", it) }
            }
            if (setLogin && client.loginSupported) {
                authState.cookie?.let { cookie ->
                    append("cookie", cookie)
                    val loginCookieValue = youtubeLoginCookieValue(cookie) ?: return@let
                    val currentTime = System.currentTimeMillis() / 1000
                    val sapisidHash = sha1("$currentTime $loginCookieValue $requestOrigin")
                    append("Authorization", "SAPISIDHASH ${currentTime}_$sapisidHash")
                }
            }
        }
        userAgent(client.userAgent)
        parameter("prettyPrint", false)
    }

    fun HttpRequestBuilder.ytPlaybackTrackingClient(
        client: YouTubeClient,
        authState: PlaybackAuthState,
    ) {
        val requestOrigin = client.requestOrigin()
        contentType(ContentType.Application.Json)
        headers {
            append(HttpHeaders.Accept, ContentType.Application.Json.toString())
            append(HTTP_HEADER_ACCEPT_LANGUAGE, PLAYBACK_TELEMETRY_ACCEPT_LANGUAGE)
            append(HTTP_HEADER_CACHE_CONTROL, PLAYBACK_TELEMETRY_CACHE_CONTROL)
            append("X-Goog-Api-Format-Version", "1")
            append("X-YouTube-Client-Name", client.clientId)
            append("X-YouTube-Client-Version", client.clientVersion)
            append("X-Origin", requestOrigin)
            append("Referer", client.requestReferer())
            authState.visitorData?.let { append("X-Goog-Visitor-Id", it) }
            if (client.loginSupported) {
                authState.cookie?.let { cookie ->
                    append("cookie", cookie)
                    val loginCookieValue = youtubeLoginCookieValue(cookie) ?: return@let
                    val currentTime = System.currentTimeMillis() / 1000
                    val sapisidHash = sha1("$currentTime $loginCookieValue $requestOrigin")
                    append("Authorization", "SAPISIDHASH ${currentTime}_$sapisidHash")
                }
            }
        }
        userAgent(client.userAgent)
    }

    suspend fun <T> withRetry(
        maxAttempts: Int = 3,
        initialDelay: Long = 500L,
        factor: Double = 2.0,
        block: suspend () -> T,
    ): T {
        val resolvedMaxAttempts = proxySelector?.activeCount()?.coerceIn(maxAttempts, 6) ?: maxAttempts
        var currentDelay = initialDelay
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: Throwable) {
                if (e is CancellationException || !e.isTransientNetworkFailure()) throw e
                attempt++
                proxySelector?.markLastSelectedFailed()
                proxySelector?.rotate()
                if (attempt >= resolvedMaxAttempts) throw e
                runCatching { TimingHook.onRetry?.invoke(attempt, currentDelay) }
                delay(currentDelay)
                currentDelay = (currentDelay * factor).toLong()
            }
        }
    }

    private fun Throwable.isTransientNetworkFailure(): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (current is IOException || current is HttpRequestTimeoutException) return true
            if (current.message?.contains("Request timeout has expired", ignoreCase = true) == true) return true
            current = current.cause
        }
        return false
    }

    suspend fun HttpResponse.ensureNoInnertubeError(action: String): HttpResponse {
        val rawBody = bodyAsText()
        val parsed = runCatching { Json.parseToJsonElement(rawBody) as? JsonObject }.getOrNull()
        if (parsed?.containsKey("error") == true) {
            throw IOException("InnerTube $action refused by server: ${rawBody.take(300)}")
        }
        return this
    }
}
