package re.muwmix.yuma.flaccore.community

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.ratelimit.AggregatorRateLimiter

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
        backend: CommunityBackend = CommunityBackend.MONOKENNY,
        region: String = "US",
        customUrl: String = "",
        monochromeSessionToken: String = "",
        monochromeSessionExpiresSec: Long = 0L,
    ) = object : CommunityLosslessConfig {
        override suspend fun losslessEnabled(): Boolean = true
        override suspend fun enabled(): Boolean = enabled
        override suspend fun selectedBackend(): CommunityBackend = backend
        override suspend fun region(): String = region
        override suspend fun customServerUrl(): String = customUrl
        override suspend fun monochromeSessionToken(): String = monochromeSessionToken
        override suspend fun monochromeSessionExpiresSec(): Long = monochromeSessionExpiresSec
    }

    @Test
    fun `resolves track via Qobuz-DL community style backend (MuSicX Monokenny)`() = runTest {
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
            config = config(backend = CommunityBackend.MONOKENNY),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOKENNY to baseUrl),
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
        assertEquals(CommunityBackend.MONOKENNY, result!!.backend)
        assertEquals("https://cdn.example.com/afterglow.flac", result.url)
        assertEquals("flac", result.codec)
        assertEquals(24, result.bitDepth)
        assertEquals(96_000, result.sampleRateHz)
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

        val baseUrl = server.url("").toString().trimEnd('/')
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(backend = CommunityBackend.MONOCHROME),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to baseUrl),
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = 6,
        )

        assertNotNull(result)
        assertEquals(CommunityBackend.MONOCHROME, result!!.backend)
        assertEquals("$baseUrl/track/track_abc_99", result.url)
        assertEquals("flac", result.codec)
        assertEquals(16, result.bitDepth)
    }

    @Test
    fun `puts backend in cooldown after 403 captcha and fails over in AUTO mode`() = runTest {
        val secondServer = MockWebServer()
        secondServer.start()
        try {
            // Backend 1 na ordem AUTO (Monochrome) retorna 403
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"Captcha required."}"""))
            // Backend 2 (Jumo) responde OK (search + fetch)
            secondServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "success": true,
                      "data": {
                        "tracks": {
                          "items": [
                            {
                              "id": 998877,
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
            secondServer.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """
                    {
                      "directUrl": "https://cdn.example.com/afterglow-jumo.flac",
                      "bit_depth": 16,
                      "sampling_rate": 44.1
                    }
                    """.trimIndent(),
                ),
            )

            val secondBase = secondServer.url("").toString().trimEnd('/')
            val source = CommunityLosslessSource(
                httpClient = client,
                config = config(backend = CommunityBackend.AUTO),
                rateLimiter = AggregatorRateLimiter(),
                baseUrlOverrides = mapOf(
                    CommunityBackend.MONOCHROME to server.url("").toString().trimEnd('/'),
                    CommunityBackend.JUMO to secondBase,
                ),
            )
            val result = source.resolveImmediate(
                TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
                requestedQuality = 27,
            )

            assertNotNull(result)
            assertEquals(CommunityBackend.JUMO, result!!.backend)
            assertEquals("https://cdn.example.com/afterglow-jumo.flac", result.url)
        } finally {
            secondServer.shutdown()
        }
    }

    @Test
    fun `monochrome appends session query parameter when fresh session token is configured`() = runTest {
        val searchBody = """
            {"tracks":[{"id":"track_sess_1","title":"Afterglow","artistNames":["Bob Moses"],"duration":269000}]}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchBody))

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
        val recordedSearch = server.takeRequest()
        assertEquals("tok_live_123", recordedSearch.requestUrl?.queryParameter("s"))
    }

    @Test
    fun `monochrome skips monochrome st host cleanly without session token`() = runTest {
        val source = CommunityLosslessSource(
            httpClient = client,
            config = config(
                backend = CommunityBackend.MONOCHROME,
                monochromeSessionToken = "",
            ),
            rateLimiter = AggregatorRateLimiter(),
            baseUrlOverrides = mapOf(CommunityBackend.MONOCHROME to "https://apiv2.monochrome.st/default"),
        )
        val result = source.resolveImmediate(
            TrackQuery(artist = "Bob Moses", title = "Afterglow", durationMs = 269_000L),
            requestedQuality = 6,
        )
        assertNull(result)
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
}
