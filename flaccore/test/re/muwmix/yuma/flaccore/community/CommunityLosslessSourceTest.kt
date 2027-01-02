package re.muwmix.yuma.flaccore.community

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.ratelimit.AggregatorRateLimiter
import re.muwmix.yuma.flaccore.streaming.LosslessLookupException

class CommunityLosslessSourceTest {
    private lateinit var server: MockWebServer
    private val client = OkHttpClient()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun config(
        enabled: Boolean = true,
        backend: CommunityBackend = CommunityBackend.CUSTOM,
        region: String = "US",
        customUrl: String = "",
        customApiKey: String = "",
        monochromeSessionToken: String = "",
        monochromeSessionExpiresSec: Long = 0L,
    ) = object : CommunityLosslessConfig {
        override suspend fun losslessEnabled(): Boolean = true
        override suspend fun enabled(): Boolean = enabled
        override suspend fun selectedBackend(): CommunityBackend = backend
        override suspend fun region(): String = region
        override suspend fun customServerUrl(): String = customUrl
        override suspend fun customServerApiKey(): String = customApiKey
        override suspend fun monochromeSessionToken(): String = monochromeSessionToken
        override suspend fun monochromeSessionExpiresSec(): Long = monochromeSessionExpiresSec
    }

    @Test
    fun `resolves track via custom Qobuz-DL style backend`() = runTest {
        val searchBody = """
            {
              "success": true,
              "data": {
                "tracks": {
                  "items": [
                    {
                      "id": 12345678,
                      "title": "Afterglow",
                      "duration": 269,
                      "streamable": true,
                      "isrc": "US1234567890",
                      "maximum_bit_depth": 24,
                      "maximum_sampling_rate": 96.0,
                      "performer": { "name": "Bob Moses" },
                      "album": { "title": "The Silence in Between" }
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val streamBody = """
            {
              "success": true,
              "data": {
                "url": "https://cdn.example.com/afterglow.flac",
                "bit_depth": 24,
                "sampling_rate": 96.0
              }
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        server.enqueue(MockResponse().setResponseCode(200).setBody(streamBody))

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(backend = CommunityBackend.CUSTOM, customUrl = baseUrl),
            rateLimiter = AggregatorRateLimiter(),
        )
        val result = source.resolveForDownload(
            TrackQuery(
                artist = "Bob Moses",
                title = "Afterglow",
                isrc = "US1234567890",
                durationMs = 269_000L,
            ),
            requestedQuality = 27,
        )

        assertNotNull(result)
        assertEquals(CommunityBackend.CUSTOM, result!!.backend)
        assertEquals("https://cdn.example.com/afterglow.flac", result.url)
        assertEquals("flac", result.codec)
        assertEquals(24, result.bitDepth)
        assertEquals(96_000, result.sampleRateHz)
    }

    private fun flacHeaderResponse(sampleRateHz: Int = 44_100, bitsPerSample: Int = 16): MockResponse {
        val bytes = ByteArray(42)
        bytes[0] = 'f'.code.toByte()
        bytes[1] = 'L'.code.toByte()
        bytes[2] = 'a'.code.toByte()
        bytes[3] = 'C'.code.toByte()
        // STREAMINFO block at offset 8..25: sampleRate (20 bits) in b[10..12], bits-1 (5 bits) in b[12..13]
        val bps = bitsPerSample - 1
        bytes[8 + 10] = ((sampleRateHz shr 12) and 0xFF).toByte()
        bytes[8 + 11] = ((sampleRateHz shr 4) and 0xFF).toByte()
        bytes[8 + 12] = (((sampleRateHz and 0x0F) shl 4) or ((bps shr 4) and 0x01)).toByte()
        bytes[8 + 13] = ((bps and 0x0F) shl 4).toByte()
        return MockResponse().setResponseCode(206).setBody(Buffer().write(bytes))
    }

    @Test
    fun `resolves track via Monochrome backend (Echo lossless-extension)`() = runTest {
        val searchBody = """
            {
              "tracks": [
                {
                  "id": "track_abc_99",
                  "title": "Afterglow",
                  "artistNames": ["Bob Moses"],
                  "duration": 269000,
                  "artwork": "https://img.example.com/cover.jpg"
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        server.enqueue(flacHeaderResponse(sampleRateHz = 96_000, bitsPerSample = 24))

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(backend = CommunityBackend.MONOCHROME),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = 27,
        )

        assertNotNull(result)
        assertEquals(CommunityBackend.MONOCHROME, result!!.backend)
        assertEquals("$baseUrl/track/track_abc_99", result.url)
        assertEquals("flac", result.codec)
        assertEquals(24, result.bitDepth)
        assertEquals(96_000, result.sampleRateHz)
    }

    @Test
    fun `falls over from custom server error to Monochrome in AUTO mode`() = runTest {
        val monochromeServer = MockWebServer()
        monochromeServer.start()
        try {
            // Backend 1 na ordem AUTO (CUSTOM) retorna 503 em ambos os formatos
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(503))
            // Backend 2 (Monochrome) responde OK (search + stream FLAC)
            monochromeServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"tracks":[{"id":"mono_failover_1","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}""",
                ),
            )
            monochromeServer.enqueue(flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16))

            val customBase = server.url("").toString().trimEnd('/')
            val monoBase = monochromeServer.url("").toString().trimEnd('/')
            val source = CommunityLosslessSource(
                httpClient = client,
                config = config(backend = CommunityBackend.AUTO, customUrl = customBase),
                rateLimiter = AggregatorRateLimiter(),
                baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to monoBase),
            )
            val result = source.resolveImmediate(
                TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
                requestedQuality = 27,
            )

            assertNotNull(result)
            assertEquals(CommunityBackend.MONOCHROME, result!!.backend)
            assertEquals("$monoBase/track/mono_failover_1", result.url)
        } finally {
            monochromeServer.shutdown()
        }
    }

    @Test
    fun `legacy dead backend ids migrate safely to AUTO`() {
        listOf("jumo", "qobuzdl", "instable", "monokenny", "trypt", "squid", "", null).forEach { raw ->
            assertEquals(CommunityBackend.AUTO, CommunityBackend.fromId(raw))
        }
    }

    @Test
    fun `monochrome appends session query parameter when fresh session token is configured`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"track_sess_1","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        server.enqueue(flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16))

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "tok_live_123",
                monochromeSessionExpiresSec = (System.currentTimeMillis() / 1000L) + 3600L,
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = 6,
        )

        assertNotNull(result)
        assertEquals("$baseUrl/track/track_sess_1?s=tok_live_123", result!!.url)
        server.takeRequest() // search
        val recordedStream = server.takeRequest()
        assertEquals("tok_live_123", recordedStream.requestUrl?.queryParameter("s"))
        assertEquals("bytes=0-41", recordedStream.getHeader("Range"))
    }

    @Test
    fun `monochrome refreshes session automatically on 401 via web check`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"track_retry_1","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        // 1st probe returns 401 (expired session)
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"SESSION_REQUIRED"}"""))
        // Session exchange endpoint returns fresh session
        val futureExp = (System.currentTimeMillis() / 1000L) + 7200L
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"session":"fresh_sess_777","expires":$futureExp}"""))
        // 2nd probe succeeds with valid FLAC header
        server.enqueue(flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16))

        var savedSession = "old_expired_token"
        var savedExpires = futureExp
        val mutableConfig = object : CommunityLosslessConfig {
            override suspend fun losslessEnabled(): Boolean = true
            override suspend fun enabled(): Boolean = true
            override suspend fun selectedBackend(): CommunityBackend = CommunityBackend.MONOCHROME
            override suspend fun region(): String = "US"
            override suspend fun customServerUrl(): String = ""
            override suspend fun monochromeSessionToken(): String = savedSession
            override suspend fun monochromeSessionExpiresSec(): Long = savedExpires
            override suspend fun saveMonochromeSession(session: String, expiresSec: Long) {
                savedSession = session
                savedExpires = expiresSec
            }
            override suspend fun clearMonochromeSession() {
                savedSession = ""
                savedExpires = 0L
            }
        }

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = mutableConfig,
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            monochromeWebCheck = MonochromeWebCheck { _, _ -> "cf_token_fresh" },
            monochromeSessionEndpoint = "$baseUrl/session",
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = 6,
        )

        assertNotNull(result)
        assertEquals("fresh_sess_777", savedSession)
        assertEquals("$baseUrl/track/track_retry_1?s=fresh_sess_777", result!!.url)
    }

    @Test
    fun `monochrome skips monochrome st host cleanly without session token or webCheck`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"track_no_sess","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"SESSION_REQUIRED"}"""))
        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "",
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            monochromeWebCheck = null,
        )
        val failure = runCatching {
            source.resolveImmediate(
                TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
                requestedQuality = 6,
            )
        }.exceptionOrNull()
        assertEquals(LosslessLookupException.Kind.UNANSWERED, (failure as? LosslessLookupException)?.kind)
    }

    /** Sessão guardada em memória, como o app guarda a dele. */
    private class SessionConfig(
        var session: String = "",
        var expiresSec: Long = 0L,
        private val base: CommunityLosslessConfig,
    ) : CommunityLosslessConfig by base {
        override suspend fun monochromeSessionToken() = session
        override suspend fun monochromeSessionExpiresSec() = expiresSec
        override suspend fun saveMonochromeSession(session: String, expiresSec: Long) {
            this.session = session
            this.expiresSec = expiresSec
        }
        override suspend fun clearMonochromeSession() {
            session = ""
            expiresSec = 0L
        }
    }

    /** Responde à busca e à troca da verificação por sessão; a faixa só toca com [accepted]. */
    private fun serveMonochrome(accepted: String) {
        server.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.startsWith("/session") ->
                            MockResponse().setBody("""{"session":"$accepted","expires":1999999999}""")
                        path.startsWith("/search") ->
                            MockResponse().setBody(
                                """{"tracks":[{"id":"t1","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}""",
                            )
                        path.contains("s=$accepted") ->
                            flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16)
                        else -> MockResponse().setResponseCode(401).setBody("""{"error":"SESSION_REQUIRED"}""")
                    }
                }
            }
    }

    private fun sessionSource(config: CommunityLosslessConfig, check: MonochromeWebCheck): CommunityLosslessSource {
        val baseUrl = server.url("").toString().trimEnd('/')
        return CommunityLosslessSource(
            httpClient = client,
            config = config,
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            monochromeWebCheck = check,
            monochromeSessionEndpoint = "$baseUrl/session",
        )
    }

    private val afterglow = TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L)

    private suspend fun unansweredKind(block: suspend () -> Any?): LosslessLookupException.Kind? =
        (runCatching { block() }.exceptionOrNull() as? LosslessLookupException)?.kind

    @Test
    fun `an answer that comes after the music gave up waiting still becomes a session`() = runBlocking {
        serveMonochrome(accepted = "late_session")
        val config = SessionConfig(base = config(backend = CommunityBackend.MONOCHROME))
        val answer = CompletableDeferred<String?>()
        var asked = 0
        val source = sessionSource(config) { _, _ -> asked++; answer.await() }.apply { monochromeStreamingCheckWaitMs = 150L }

        assertEquals(LosslessLookupException.Kind.UNANSWERED, unansweredKind { source.resolveImmediate(afterglow, 6) })
        // A mesma verificação continua aberta: a segunda consulta não abre outra nem espera de novo.
        assertEquals(LosslessLookupException.Kind.UNANSWERED, unansweredKind { source.resolveImmediate(afterglow, 6) })
        assertEquals(1, asked)

        answer.complete("cf_token")
        withTimeout(5_000L) { while (config.session.isEmpty()) delay(10) }

        assertEquals("late_session", config.session)
        assertNotNull(source.resolveImmediate(afterglow, 6))
        assertEquals(1, asked)
    }

    @Test
    fun `app off screen does not count as a refused check`() = runBlocking {
        serveMonochrome(accepted = "fresh")
        val config = SessionConfig(base = config(backend = CommunityBackend.MONOCHROME))
        var onScreen = false
        val check =
            object : MonochromeWebCheck {
                override suspend fun run(url: String, tokenField: String): String? = "cf_token"
                override fun canAsk() = onScreen
            }
        val source = sessionSource(config, check)

        repeat(4) {
            assertEquals(LosslessLookupException.Kind.UNANSWERED, unansweredKind { source.resolveImmediate(afterglow, 6) })
        }
        onScreen = true
        assertNotNull("must ask right away once the app is back", source.resolveImmediate(afterglow, 6))
    }

    @Test
    fun `a session about to expire plays now and renews in the background`() = runBlocking {
        val nowSec = System.currentTimeMillis() / 1000L
        val config =
            SessionConfig("about_to_expire", nowSec + 10 * 60L, config(backend = CommunityBackend.MONOCHROME))
        var asked = 0
        val answer = CompletableDeferred<String?>()
        val source = sessionSource(config) { _, _ -> asked++; answer.await() }

        assertEquals("about_to_expire", source.ensureMonochromeSession(forStreaming = true))
        assertEquals("about_to_expire", source.ensureMonochromeSession(forStreaming = false))
        answer.complete(null)
        withTimeout(5_000L) { while (source.isCheckingSession) delay(10) }
        assertEquals("about_to_expire", source.ensureMonochromeSession(forStreaming = true))
        assertEquals("a refused renewal must rest", 1, asked)
    }

    @Test
    fun `a refused session does not discard the new one another lookup saved`() = runBlocking {
        serveMonochrome(accepted = "new_session")
        val nowSec = System.currentTimeMillis() / 1000L
        val config = SessionConfig("old_session", nowSec + 3 * 3600L, config(backend = CommunityBackend.MONOCHROME))
        var asked = 0
        val source = sessionSource(config) { _, _ -> asked++; "cf_token" }
        val serve = server.dispatcher
        server.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                    // Outra consulta renova a sessão enquanto o servidor recusa a antiga.
                    if (request.path.orEmpty().contains("s=old_session")) config.session = "new_session"
                    return serve.dispatch(request)
                }
            }

        assertNotNull(source.resolveImmediate(afterglow, 6))
        assertEquals("new_session", config.session)
        assertEquals(0, asked)
    }

    @Test
    fun `exchanges Monochrome challenge token for session and expiry`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"session":"sess_abc_999","expires":1999999999}"""),
        )
        val res = CommunityLosslessSource.exchangeMonochromeSession(
            httpClient = client,
            challengeToken = "cf_turnstile_token_123",
            endpoint = server.url("/session").toString(),
        )
        assertNotNull(res)
        assertEquals("sess_abc_999", res!!.session)
        assertEquals(1999999999L, res.expiresSec)
    }

    @Test
    fun `custom server falls back to Echo lossless addon endpoints`() = runTest {
        // /api/get-music returns 404 (not Qobuz-DL style) -> falls back to /search + /stream/{id}
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"tracks":[{"id":"echo_77","title":"Afterglow","artist":"Bob Moses","duration":269}]}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"https://cdn.example.com/echo-afterglow.flac","format":"flac"}""",
            ),
        )
        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(backend = CommunityBackend.CUSTOM, customUrl = baseUrl),
            rateLimiter = AggregatorRateLimiter(),
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = 6,
        )
        assertNotNull(result)
        assertEquals(CommunityBackend.CUSTOM, result!!.backend)
        assertEquals("https://cdn.example.com/echo-afterglow.flac", result.url)
        assertEquals("flac", result.codec)
    }

    @Test
    fun `custom server supports Monochrome Relay protocol and multi-URL failover`() = runTest {
        val relayServer = MockWebServer()
        relayServer.start()
        try {
            // 1st custom URL fails both probes (503 for Qobuz-DL + 503 for Relay/Echo)
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(503))
            // 2nd custom URL returns 404 for Qobuz-DL, then answers Monochrome Relay (/search?q=&n=8 + /s/{id}?q=flac)
            val relayBase = relayServer.url("").toString().trimEnd('/')
            relayServer.enqueue(MockResponse().setResponseCode(404))
            relayServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"data":[{"id":"rel_99","title":"Afterglow","artist":"Bob Moses","album":"The Silence in Between","duration":269}]}""",
                ),
            )
            relayServer.enqueue(
                flacHeaderResponse(sampleRateHz = 96_000, bitsPerSample = 24)
                    .addHeader("X-Relay-Stream", "$relayBase/stream/rel_99.flac"),
            )
            val multiUrl = "${server.url("").toString().trimEnd('/')}, $relayBase"
            val source = CommunityLosslessSource(
                httpClient = client,
                config = config(backend = CommunityBackend.CUSTOM, customUrl = multiUrl),
                rateLimiter = AggregatorRateLimiter(),
            )
            val result = source.resolveImmediate(
                TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
                requestedQuality = 27,
            )
            assertNotNull(result)
            assertEquals(CommunityBackend.CUSTOM, result!!.backend)
            assertEquals("$relayBase/stream/rel_99.flac", result.url)
            assertEquals(24, result.bitDepth)
            assertEquals(96_000, result.sampleRateHz)
            relayServer.takeRequest() // /api/get-music (404)
            val searchReq = relayServer.takeRequest()
            assertEquals("relay/2", searchReq.getHeader("X-Relay-Client"))
        } finally {
            relayServer.shutdown()
        }
    }

    private val afterglowSearch =
        """{"tracks":[{"id":"mono_1","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}"""

    private fun aacResponse() =
        MockResponse().setResponseCode(206).setHeader("Content-Type", "audio/mp4")
            .setBody(Buffer().write(byteArrayOf(0, 0, 0, 0x1c) + "ftypmp42".toByteArray() + ByteArray(30)))

    private fun playGrant(rid: String, format: String, path: String) =
        MockResponse().setResponseCode(200).setBody(
            """{"url":"${server.url(path)}","rid":"$rid","exp":1900000000,"quality":"lossless","lossless":${format == "flac"},"format":"$format"}""",
        )

    private suspend fun resolveAfterglowForDownload(session: String = "sess_1"): CommunityResolvedStream? {
        val baseUrl = server.url("").toString().trimEnd('/')
        return CommunityLosslessSource(
            httpClient = client,
            config = config(backend = CommunityBackend.MONOCHROME, monochromeSessionToken = session),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            monochromePlayUrl = baseUrl,
        ).resolveForDownload(TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L), requestedQuality = 27)
    }

    @Test
    fun `asks the play route for another source when the mirror only has AAC`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(afterglowSearch))
        server.enqueue(aacResponse())
        server.enqueue(playGrant("r1", "aac", "/a/lossy"))
        server.enqueue(playGrant("r2", "flac", "/a/fake"))
        server.enqueue(aacResponse()) // says FLAC and delivers AAC
        server.enqueue(playGrant("r3", "flac", "/a/real"))
        server.enqueue(flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16))

        val result = resolveAfterglowForDownload()

        assertEquals(server.url("/a/real").toString(), result!!.url)
        assertEquals("flac", result.codec)
        assertEquals(1_900_000_000_000L, result.expiresAtMs)
        val paths = List(server.requestCount) { server.takeRequest().path }
        assertEquals("/track/mono_1?s=sess_1", paths[1])
        assertEquals("/v2/play/mono_1?q=lossless&s=sess_1", paths[2])
        assertEquals("/v2/play/mono_1?q=lossless&failed=r1&s=sess_1", paths[3])
        assertEquals("/v2/play/mono_1?q=lossless&failed=r2&s=sess_1", paths[5])
    }

    @Test
    fun `never delivers AAC as FLAC when no source has it`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(afterglowSearch))
        server.enqueue(aacResponse())
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"NOT_AVAILABLE"}"""))

        val error = runCatching { resolveAfterglowForDownload() }.exceptionOrNull()

        assertTrue(error is re.muwmix.yuma.flaccore.streaming.LosslessLookupException)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `monochrome rotates across mirror nodes on 429 or 503 reusing session`() = runTest {
        val mirror2 = MockWebServer()
        mirror2.start()
        try {
            // 1st mirror returns 429 on search -> rotates automatically to 2nd mirror
            server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "60"))
            // 2nd mirror answers search + stream probe reusing the same session token
            val searchBody = """
                {"tracks":[{"id":"mono_rot_1","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}
            """.trimIndent()
            mirror2.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
            mirror2.enqueue(flacHeaderResponse(sampleRateHz = 96_000, bitsPerSample = 24))

            val mirrorsOverride = "${server.url("").toString().trimEnd('/')}, ${mirror2.url("").toString().trimEnd('/')}"
            val source = CommunityLosslessSource(
                httpClient = client,
                config = config(
                    backend = CommunityBackend.MONOCHROME,
                    monochromeSessionToken = "shared_sess_42",
                ),
                rateLimiter = AggregatorRateLimiter(),
                baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to mirrorsOverride),
            )
            val result = source.resolveImmediate(
                TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
                requestedQuality = 27,
            )
            assertNotNull(result)
            assertEquals(CommunityBackend.MONOCHROME, result!!.backend)
            assertTrue(result.url.contains("s=shared_sess_42"))
            assertEquals(24, result.bitDepth)
            assertEquals(96_000, result.sampleRateHz)
        } finally {
            mirror2.shutdown()
        }
    }

    @Test
    fun `auto mode skips FLAC-only Monochrome when 320 kbps is requested and uses custom server if configured`() = runTest {
        val customServer = MockWebServer()
        customServer.start()
        try {
            // Monochrome server should NEVER be hit for requestedQuality = 5
            server.enqueue(MockResponse().setResponseCode(500))
            customServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "success": true,
                      "data": {
                        "tracks": {
                          "items": [
                            {
                              "id": 445566,
                              "title": "Afterglow",
                              "duration": 269,
                              "streamable": true,
                              "performer": { "name": "Bob Moses" }
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent(),
                ),
            )
            customServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "success": true,
                      "data": {
                        "url": "https://cdn.example.com/afterglow-320.mp3",
                        "sampling_rate": 44.1
                      }
                    }
                    """.trimIndent(),
                ),
            )
            val source = CommunityLosslessSource(
                httpClient = client,
                config = config(
                    backend = CommunityBackend.AUTO,
                    customUrl = customServer.url("").toString().trimEnd('/'),
                ),
                rateLimiter = AggregatorRateLimiter(),
                baseUrlOverrides = mapOf(
                    CommunityBackend.MONOCHROME to server.url("").toString().trimEnd('/'),
                ),
            )
            val result = source.resolveImmediate(
                TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
                requestedQuality = CommunityLosslessSource.MP3_320_QUALITY,
            )
            assertNotNull(result)
            assertEquals(CommunityBackend.CUSTOM, result!!.backend)
            assertEquals("mp3", result.codec)
            assertEquals("https://cdn.example.com/afterglow-320.mp3", result.url)
            assertEquals("Monochrome must not be contacted for 320 kbps", 0, server.requestCount)
        } finally {
            customServer.shutdown()
        }
    }

    @Test
    fun `custom relay server serves 320 kbps lossy audio when requestedQuality is 5`() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        server.enqueue(MockResponse().setResponseCode(404)) // Qobuz-DL probe miss
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":[{"id":"rel_320","title":"Afterglow","artist":"Bob Moses","duration":269}]}""",
            ),
        )
        val mp3Head = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x03, 0x00) + ByteArray(37)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("X-Relay-Stream", "$baseUrl/stream/rel_320.mp3")
                .setBody(Buffer().write(mp3Head)),
        )
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(backend = CommunityBackend.CUSTOM, customUrl = baseUrl),
            rateLimiter = AggregatorRateLimiter(),
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = CommunityLosslessSource.MP3_320_QUALITY,
        )
        assertNotNull(result)
        assertEquals("mp3", result!!.codec)
        assertEquals("$baseUrl/stream/rel_320.mp3", result.url)
        server.takeRequest() // /api/get-music
        server.takeRequest() // /search
        val probeReq = server.takeRequest()
        assertEquals("320", probeReq.requestUrl?.queryParameter("q"))
    }

    @Test
    fun `download separates a server that is down from a track it does not have`() = runTest {
        val query = TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L)
        val source =
            CommunityLosslessSource(
                httpClient = client,
                config = config(customUrl = server.url("").toString().trimEnd('/')),
                rateLimiter = AggregatorRateLimiter(),
            )
        server.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = MockResponse().setResponseCode(503)
            }

        val failure = runCatching { source.resolveForDownload(query, 27) }.exceptionOrNull()

        assertEquals(LosslessLookupException.Kind.UNANSWERED, (failure as? LosslessLookupException)?.kind)
        val streamingFailure = runCatching { source.resolveImmediate(query, 27) }.exceptionOrNull()
        assertEquals(LosslessLookupException.Kind.UNANSWERED, (streamingFailure as? LosslessLookupException)?.kind)
    }

    @Test
    fun `disabled community source returns null without network calls`() = runTest {
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(enabled = false),
            rateLimiter = AggregatorRateLimiter(),
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = 27,
        )
        assertNull(result)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `monochrome skips raw ISRC query term and searches by artist and title`() = runTest {
        val searchBody = """
            {
              "tracks": [
                {
                  "id": "mono_bohemian",
                  "title": "Bohemian Rhapsody",
                  "artist": "Queen",
                  "duration": 354,
                  "isrc": "GBAYE0601498"
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        server.enqueue(flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16))

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "sess_123",
                monochromeSessionExpiresSec = System.currentTimeMillis() / 1000L + 3600L,
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
        )
        val result = source.resolveForDownload(
            TrackQuery(
                artist = "Queen",
                title = "Bohemian Rhapsody",
                isrc = "GBAYE0601498",
                durationMs = 354_000L,
            ),
            requestedQuality = 27,
        )

        assertNotNull(result)
        val searchReq = server.takeRequest()
        assertEquals("Queen Bohemian Rhapsody", searchReq.requestUrl?.queryParameter("q"))
    }

    @Test
    fun `monochrome v2 searches catalog with x colon ids, retries failed source, refreshes 401 and returns contentLengthBytes`() = runTest {
        val searchBody = """
            {
              "tracks": [
                {
                  "id": "x:iWbwIM9Wf5XAhEfC6tqChTCv0j31bzl61I7ZVZfahLE",
                  "trackId": "x:iWbwIM9Wf5XAhEfC6tqChTCv0j31bzl61I7ZVZfahLE",
                  "title": "Places We've Never Been",
                  "artists": [{"displayName": "Ourson", "name": "Ourson"}],
                  "albumTitle": "Places We've Never Been",
                  "duration": 212000,
                  "trackNumber": 1,
                  "discNumber": 1,
                  "releaseDate": "2024-06-07T00:00:00.000Z",
                  "isrc": "FR1234567890",
                  "playable": true
                }
              ]
            }
        """.trimIndent()
        val futureExp = (System.currentTimeMillis() / 1000L) + 7200L
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        // 1st /v2/play returns 401 SESSION_REQUIRED
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"SESSION_REQUIRED"}"""))
        // Session exchange returns fresh token
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"session":"v2_fresh_sess","expires":$futureExp}"""))
        // 2nd /v2/play returns lossy source r1
        server.enqueue(playGrant("r1", "aac", "/v2/lossy"))
        // 3rd /v2/play with failed=r1 returns true FLAC source r2
        server.enqueue(playGrant("r2", "flac", "/v2/real.flac"))
        // Range probe returns HTTP 206 with Content-Range total size
        server.enqueue(
            flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16)
                .addHeader("Content-Range", "bytes 0-41/28456789"),
        )

        var savedSession = "expired_tok"
        var savedExpires = futureExp
        val mutableConfig = object : CommunityLosslessConfig {
            override suspend fun losslessEnabled(): Boolean = true
            override suspend fun enabled(): Boolean = true
            override suspend fun selectedBackend(): CommunityBackend = CommunityBackend.MONOCHROME
            override suspend fun region(): String = "US"
            override suspend fun customServerUrl(): String = ""
            override suspend fun monochromeSessionToken(): String = savedSession
            override suspend fun monochromeSessionExpiresSec(): Long = savedExpires
            override suspend fun saveMonochromeSession(session: String, expiresSec: Long) {
                savedSession = session
                savedExpires = expiresSec
            }
            override suspend fun clearMonochromeSession() {
                savedSession = ""
                savedExpires = 0L
            }
        }

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = mutableConfig,
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            monochromeWebCheck = MonochromeWebCheck { _, _ -> "cf_v2_token" },
            monochromeSessionEndpoint = "$baseUrl/session",
            useMonochromeV2 = true,
        )
        val result = source.resolveForDownload(
            TrackQuery(artist = "Ourson", title = "Places We've Never Been", durationMs = 212_000L),
            requestedQuality = 27,
        )

        assertNotNull(result)
        assertEquals("v2_fresh_sess", savedSession)
        assertEquals(server.url("/v2/real.flac").toString(), result!!.url)
        assertEquals(28_456_789L, result.contentLengthBytes)
        assertEquals("Places We've Never Been", result.trackInfo?.album)
        assertEquals(1, result.trackInfo?.trackNumber)
        assertEquals("2024-06-07", result.trackInfo?.releaseDate)
        val paths = List(server.requestCount) { server.takeRequest().path }
        assertTrue(paths[0]!!.startsWith("/catalog/search?q="))
        assertTrue(paths[1]!!.startsWith("/v2/play/x:iWbwIM9Wf5XAhEfC6tqChTCv0j31bzl61I7ZVZfahLE?q=lossless"))
        assertEquals("/session", paths[2])
        assertTrue(paths[4]!!.contains("failed=r1"))
    }

    @Test
    fun `monochrome v2 retries transient 503 on catalog search and falls back to equivalent track id`() = runTest {
        val searchBody = """
            {
              "tracks": [
                {
                  "id": "x:primary_404",
                  "title": "Afterglow",
                  "artistNames": ["Bob Moses"],
                  "duration": 269000,
                  "isrc": "US1234567890"
                },
                {
                  "id": "x:equiv_flac",
                  "title": "Afterglow",
                  "artistNames": ["Bob Moses"],
                  "duration": 269000,
                  "isrc": "US1234567890"
                }
              ]
            }
        """.trimIndent()
        // 1st catalog search returns 503 -> retried automatically without 3-min cooldown
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        // Primary track id returns 404 NOT_AVAILABLE
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"NOT_AVAILABLE"}"""))
        // Equivalent track id returns valid FLAC grant + header
        server.enqueue(playGrant("r_eq", "flac", "/v2/equiv.flac"))
        server.enqueue(
            flacHeaderResponse(sampleRateHz = 96_000, bitsPerSample = 24)
                .addHeader("Content-Range", "bytes 0-41/45000000"),
        )

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "sess_ok",
                monochromeSessionExpiresSec = (System.currentTimeMillis() / 1000L) + 7200L,
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            useMonochromeV2 = true,
        ).apply {
            monochromeRetryDelayMs = 0L
            monochromeLosslessRetryMs = 0L
        }
        val result = source.resolveForDownload(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", isrc = "US1234567890", durationMs = 269_000L),
            requestedQuality = 27,
        )

        assertNotNull(result)
        assertEquals("x:equiv_flac", result!!.sourceTrackId)
        assertEquals(server.url("/v2/equiv.flac").toString(), result.url)
        assertEquals(24, result.bitDepth)
        assertEquals(96_000, result.sampleRateHz)
        assertEquals(45_000_000L, result.contentLengthBytes)
    }

    @Test
    fun `monochrome v2 rotates explicit only sources when auto returns lossy and caches valid grant`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"x:rot_track","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        // Auto mode returns lossy from newapi without rid (stops Phase A and enters Phase B explicit rotation)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/lossy.m4a")}","quality":"high","lossless":false,"format":"aac","source":"newapi"}""",
            ),
        )
        // Explicit only=fallback returns genuine FLAC
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/fallback.flac")}","rid":"r_fb","exp":${(System.currentTimeMillis() / 1000L) + 7200L},"quality":"lossless","lossless":true,"format":"flac","source":"fallback"}""",
            ),
        )
        server.enqueue(flacHeaderResponse(sampleRateHz = 44_100, bitsPerSample = 16))

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "sess_rot",
                monochromeSessionExpiresSec = (System.currentTimeMillis() / 1000L) + 7200L,
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            useMonochromeV2 = true,
        ).apply {
            monochromeLosslessRetryMs = 0L
        }
        val query = TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L)
        val first = source.resolveForDownload(query, requestedQuality = 27)
        assertNotNull(first)
        assertEquals(server.url("/fallback.flac").toString(), first!!.url)
        val reqCountAfterFirst = server.requestCount

        // Second lookup hits grant cache without extra /v2/play calls
        val second = source.resolveForDownload(query, requestedQuality = 27)
        assertNotNull(second)
        assertEquals(first.url, second!!.url)
        assertEquals(reqCountAfterFirst, server.requestCount)

        val paths = List(reqCountAfterFirst) { server.takeRequest().path!! }
        assertTrue(paths.any { it.contains("only=fallback") })
        assertTrue("already tried newapi in auto mode", paths.none { it.contains("only=newapi") })
    }

    @Test
    fun `monochrome v2 serves q=high 320kbps MP3 or AAC High when requestedQuality is 5`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"x:hq_320","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/hq/afterglow.mp3")}","rid":"r_hq","quality":"high","lossless":false,"format":"mp3","bitrate":320000}""",
            ),
        )
        val mp3Head = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x03, 0x00) + ByteArray(37)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 0-41/10485760")
                .setBody(Buffer().write(mp3Head)),
        )

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "sess_hq",
                monochromeSessionExpiresSec = (System.currentTimeMillis() / 1000L) + 7200L,
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            useMonochromeV2 = true,
        )
        val result = source.resolveForDownload(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = CommunityLosslessSource.MP3_320_QUALITY,
        )

        assertNotNull(result)
        assertEquals("mp3", result!!.codec)
        assertEquals(320, result.bitrateKbps)
        assertEquals(10_485_760L, result.contentLengthBytes)
        server.takeRequest() // search
        val playReq = server.takeRequest()
        assertEquals("high", playReq.requestUrl?.queryParameter("q"))
    }

    @Test
    fun `custom server supports qobuz-rest-api protocol with X-API-Key for Hi-Res FLAC and MP3 320`() = runTest {
        val searchBody = """
            {
              "query": "Bob Moses Afterglow",
              "tracks": {
                "items": [
                  {
                    "id": 420232043,
                    "title": "Afterglow",
                    "duration": 269,
                    "isrc": "US1234567890",
                    "maximum_bit_depth": 24,
                    "maximum_sampling_rate": 48.0,
                    "performer": { "name": "Bob Moses" },
                    "album": { "title": "The Silence in Between" }
                  }
                ]
              }
            }
        """.trimIndent()
        val downloadUrlBody = """
            {
              "track_id": "420232043",
              "quality": "hi96",
              "format_id": 27,
              "mime_type": "audio/flac",
              "bit_depth": 24,
              "sampling_rate": 48.0,
              "file_size": 42831737,
              "url": "https://streaming.qobuz.com/file?sig=ok"
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(404)) // /api/get-music (Qobuz-DL miss)
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody)) // /search?q=...&type=tracks
        server.enqueue(MockResponse().setResponseCode(200).setBody(downloadUrlBody)) // /download-url/420232043?quality=hi96

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.CUSTOM,
                customUrl = baseUrl,
                customApiKey = "secret_qra_key",
            ),
            rateLimiter = AggregatorRateLimiter(),
        )
        val result = source.resolveForDownload(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", isrc = "US1234567890", durationMs = 269_000L),
            requestedQuality = 27,
        )

        assertNotNull(result)
        assertEquals(CommunityBackend.CUSTOM, result!!.backend)
        assertEquals("https://streaming.qobuz.com/file?sig=ok", result.url)
        assertEquals("flac", result.codec)
        assertEquals(24, result.bitDepth)
        assertEquals(48_000, result.sampleRateHz)
        assertEquals(42_831_737L, result.contentLengthBytes)

        server.takeRequest() // /api/get-music
        val searchReq = server.takeRequest()
        assertEquals("secret_qra_key", searchReq.getHeader("X-API-Key"))
        assertEquals("tracks", searchReq.requestUrl?.queryParameter("type"))
        val dlReq = server.takeRequest()
        assertEquals("/download-url/420232043", dlReq.requestUrl?.encodedPath)
        assertEquals("hi96", dlReq.requestUrl?.queryParameter("quality"))
        assertEquals("secret_qra_key", dlReq.getHeader("X-API-Key"))
    }

    @Test
    fun `custom server parses inline url pipe apiKey and probes qobuz-rest-api in health checker`() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        val specs = CommunityLosslessSource.parseCustomServerSpecs("$baseUrl|inline_key_99", defaultApiKey = "fallback_key")
        assertEquals(1, specs.size)
        assertEquals(baseUrl, specs[0].baseUrl)
        assertEquals("inline_key_99", specs[0].apiKey)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"query":"Creep","tracks":{"items":[]}}"""))
        val checker = CommunityBackendHealthChecker(client)
        val res = checker.check(
            CommunityBackendHealthChecker.Target(
                backend = CommunityBackend.CUSTOM,
                endpoint = baseUrl,
                apiKey = "inline_key_99",
            ),
        )
        assertEquals(CommunityBackendHealthChecker.Status.ONLINE, res.status)
        val probeReq = server.takeRequest()
        assertEquals("inline_key_99", probeReq.getHeader("X-API-Key"))
    }

    @Test
    fun `monochrome v2 q=high rejects Ogg Opus and low-bitrate M4A, rotates sources and accepts AAC 256+`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"x:smooth_sailing","title":"Smooth Sailing","artistNames":["Queens of the Stone Age"],"duration":292000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        // Source 1 (newapi): returns Ogg Opus (~119 kbps) -> must be rejected
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/hq/smooth.ogg")}","rid":"r_ogg","quality":"high","lossless":false,"format":"high","source":"newapi"}""",
            ),
        )
        val oggHead = byteArrayOf('O'.code.toByte(), 'g'.code.toByte(), 'g'.code.toByte(), 'S'.code.toByte()) + ByteArray(38)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 0-41/4331873")
                .setBody(Buffer().write(oggHead)),
        )
        // Source 2 (fallback via failed=r_ogg): returns M4A but real bitrate is only ~128 kbps -> must be rejected
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/hq/smooth_128.m4a")}","rid":"r_128","quality":"high","lossless":false,"format":"aac","source":"fallback"}""",
            ),
        )
        val m4aHead = byteArrayOf(0x00, 0x00, 0x00, 0x20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()) + ByteArray(34)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 0-41/4672000")
                .setBody(Buffer().write(m4aHead)),
        )
        // Phase A auto chain ends with 404 after failed=r_128 -> Phase B explicitly probes only=fallback2
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"NOT_AVAILABLE"}"""))
        // Source 3 (only=fallback2): returns genuine AAC 256 kbps (~257 kbps real) -> ACCEPTED
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/hq/smooth_256.m4a")}","rid":"r_256","quality":"high","lossless":false,"format":"aac","bitrate":256000,"source":"fallback2"}""",
            ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 0-41/9400000")
                .setBody(Buffer().write(m4aHead)),
        )

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "sess_hq_rot",
                monochromeSessionExpiresSec = (System.currentTimeMillis() / 1000L) + 7200L,
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            useMonochromeV2 = true,
        )
        val result = source.resolveForDownload(
            TrackQuery(artist = "Queens of the Stone Age", title = "Smooth Sailing", durationMs = 292_000L),
            requestedQuality = CommunityLosslessSource.MP3_320_QUALITY,
        )

        assertNotNull(result)
        assertEquals("m4a", result!!.codec)
        assertEquals(256, result.bitrateKbps)
        assertEquals(server.url("/hq/smooth_256.m4a").toString(), result.url)
        val paths = List(server.requestCount) { server.takeRequest().path!! }
        assertTrue(paths.any { it.contains("failed=r_ogg") })
        assertTrue(paths.any { it.contains("failed=r_128") })
        assertTrue(paths.any { it.contains("only=fallback2") && it.contains("q=high") })
    }

    @Test
    fun `monochrome v2 q=high returns null when all sources only serve Ogg Opus`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"x:opus_only","title":"Smooth Sailing","artistNames":["Queens of the Stone Age"],"duration":292000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))
        // All 3 sources return Ogg Opus (explicit format or OggS magic bytes)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/s1.ogg")}","rid":"r1","quality":"high","lossless":false,"format":"opus","source":"newapi"}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/s2.ogg")}","rid":"r2","quality":"high","lossless":false,"format":"ogg","source":"fallback"}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"url":"${server.url("/s3.ogg")}","rid":"r3","quality":"high","lossless":false,"format":"high","source":"fallback2"}""",
            ),
        )
        val oggHead = byteArrayOf('O'.code.toByte(), 'g'.code.toByte(), 'g'.code.toByte(), 'S'.code.toByte()) + ByteArray(38)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .addHeader("Content-Range", "bytes 0-41/4331873")
                .setBody(Buffer().write(oggHead)),
        )

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "sess_opus_only",
                monochromeSessionExpiresSec = (System.currentTimeMillis() / 1000L) + 7200L,
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
            useMonochromeV2 = true,
        )
        val result = source.resolveForDownload(
            TrackQuery(artist = "Queens of the Stone Age", title = "Smooth Sailing", durationMs = 292_000L),
            requestedQuality = CommunityLosslessSource.MP3_320_QUALITY,
        )

        assertNull("Ogg Opus must never be accepted for 320 kbps (belongs to YouTube fallback)", result)
    }

    @Test
    fun `validateHighQualityLossy rejects OGG and low bitrates while accepting MP3 320 and AAC 256+`() {
        assertEquals(
            320,
            CommunityLosslessSource.validateHighQualityLossy(
                codec = "mp3",
                declaredBitrateKbps = 320,
                contentLengthBytes = 11_680_000L,
                durationSec = 292,
            ),
        )
        assertEquals(
            256,
            CommunityLosslessSource.validateHighQualityLossy(
                codec = "m4a",
                declaredBitrateKbps = 256,
                contentLengthBytes = 9_100_000L, // ~249 kbps VBR
                durationSec = 292,
            ),
        )
        assertNull(
            "OGG/Opus is always rejected",
            CommunityLosslessSource.validateHighQualityLossy(
                codec = "ogg",
                declaredBitrateKbps = 320,
                contentLengthBytes = 11_680_000L,
                durationSec = 292,
            ),
        )
        assertNull(
            "Declared bitrate below 256 kbps is rejected",
            CommunityLosslessSource.validateHighQualityLossy(
                codec = "m4a",
                declaredBitrateKbps = 192,
                contentLengthBytes = 9_400_000L,
                durationSec = 292,
            ),
        )
        assertNull(
            "Measured bitrate below 240 kbps is rejected even if declared 320",
            CommunityLosslessSource.validateHighQualityLossy(
                codec = "mp3",
                declaredBitrateKbps = 320,
                contentLengthBytes = 4_331_873L, // ~119 kbps
                durationSec = 292,
            ),
        )
    }
}
