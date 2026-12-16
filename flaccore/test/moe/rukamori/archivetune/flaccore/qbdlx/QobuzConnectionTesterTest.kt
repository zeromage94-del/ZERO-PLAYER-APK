package moe.rukamori.archivetune.flaccore.qbdlx

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class QobuzConnectionTesterTest {
    @Test
    fun `returns MissingCredentials when any field is blank`() = runBlocking {
        val tester = QobuzConnectionTester(OkHttpClient())
        assertEquals(QobuzConnectionResult.MissingCredentials, tester.test("", "abc", "tok"))
        assertEquals(QobuzConnectionResult.MissingCredentials, tester.test("123", "", "tok"))
        assertEquals(QobuzConnectionResult.MissingCredentials, tester.test("123", "abc", "  "))
    }

    @Test
    fun `returns Connected with signingValid true on valid account and signed getFileUrl`() = runBlocking {
        val server = MockWebServer()
        try {
            server.start()
            // 1. /user/get
            server.enqueue(
                MockResponse().setBody(
                    """{"display_name":"Zero","country_code":"BR","credential":{"label":"Studio","parameters":{"short_label":"Studio","lossless_streaming":true,"hires_streaming":true}}}""",
                ),
            )
            // 2. /catalog/search
            server.enqueue(
                MockResponse().setBody("""{"tracks":{"items":[{"id":12345,"title":"Get Lucky"}]}}"""),
            )
            // 3. /track/getFileUrl
            server.enqueue(
                MockResponse().setBody("""{"url":"https://cdn.example/12345.flac","format_id":6,"sampling_rate":44.1,"bit_depth":16,"sample":false}"""),
            )
            val tester = QobuzConnectionTester(OkHttpClient(), baseUrl = server.url("").toString().trimEnd('/'))
            val res = tester.test("798273057", "0123456789abcdef0123456789abcdef", "user_tok_123")
            assertTrue(res is QobuzConnectionResult.Connected)
            val connected = res as QobuzConnectionResult.Connected
            assertTrue(connected.signingValid)
            assertTrue(connected.account.hiRes)
            assertTrue(connected.account.lossless)
            assertEquals("Studio", connected.account.plan)
            assertEquals("BR", connected.account.country)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `returns Connected with signingValid false when app secret is rejected`() = runBlocking {
        val server = MockWebServer()
        try {
            server.start()
            server.enqueue(
                MockResponse().setBody(
                    """{"display_name":"Zero","country_code":"BR","credential":{"parameters":{"short_label":"Studio","lossless_streaming":true,"hires_streaming":false}}}""",
                ),
            )
            server.enqueue(MockResponse().setBody("""{"tracks":{"items":[{"id":12345,"title":"Get Lucky"}]}}"""))
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"message":"Invalid Request Signature"}"""))

            val tester = QobuzConnectionTester(OkHttpClient(), baseUrl = server.url("").toString().trimEnd('/'))
            val res = tester.test("798273057", "badsecret0123456789abcdef0123456", "user_tok_123")
            assertTrue(res is QobuzConnectionResult.Connected)
            val connected = res as QobuzConnectionResult.Connected
            assertFalse(connected.signingValid)
            assertTrue(connected.account.lossless)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `returns InvalidToken on HTTP 401`() = runBlocking {
        val server = MockWebServer()
        try {
            server.start()
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Unauthorized"}"""))
            val tester = QobuzConnectionTester(OkHttpClient(), baseUrl = server.url("").toString().trimEnd('/'))
            assertEquals(
                QobuzConnectionResult.InvalidToken,
                tester.test("798273057", "0123456789abcdef0123456789abcdef", "expired_tok"),
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `auto-heals mismatched open appId using play web credentials and rotates secret on Invalid Request Signature`() = runBlocking {
        val apiServer = MockWebServer()
        val playServer = MockWebServer()
        val openServer = MockWebServer()
        try {
            apiServer.start()
            playServer.start()
            openServer.start()

            val badSecret = "11111111111111111111111111111111"
            val goodSecret = "22222222222222222222222222222222"
            val encBad = Base64.getEncoder().encodeToString(badSecret.toByteArray(Charsets.UTF_8)) + "A".repeat(44)
            val encGood = Base64.getEncoder().encodeToString(goodSecret.toByteArray(Charsets.UTF_8)) + "B".repeat(44)
            playServer.enqueue(MockResponse().setBody("""<script src="/resources/8.4.0/bundle.js"></script>"""))
            playServer.enqueue(
                MockResponse().setBody(
                    """production:{api:{appId:"798273057"}} """ +
                        """initialSeed("${encBad.substring(0, 16)}",window.utimezone.berlin) """ +
                        """initialSeed("${encGood.substring(0, 16)}",window.utimezone.london) """ +
                        """name:"Europe/Berlin",info:"${encBad.substring(16, 36)}",extras:"${encBad.substring(36)}" """ +
                        """name:"Europe/London",info:"${encGood.substring(16, 36)}",extras:"${encGood.substring(36)}"""",
                ),
            )
            openServer.enqueue(MockResponse().setResponseCode(404))

            // 1. Original saved appId (712109809) gets 401
            apiServer.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Unauthorized"}"""))
            // 2. Retried with play.qobuz.com appId (798273057): /user/get succeeds
            apiServer.enqueue(
                MockResponse().setBody(
                    """{"display_name":"Zero","country_code":"BR","credential":{"parameters":{"short_label":"Studio","lossless_streaming":true,"hires_streaming":true}}}""",
                ),
            )
            // 3. /catalog/search succeeds
            apiServer.enqueue(MockResponse().setBody("""{"tracks":{"items":[{"id":999,"title":"Get Lucky"}]}}"""))
            // 4. First secret rejected with "Invalid Request Signature" -> rotates to second secret
            apiServer.enqueue(MockResponse().setResponseCode(400).setBody("""{"message":"Invalid Request Signature"}"""))
            apiServer.enqueue(
                MockResponse().setBody("""{"url":"https://cdn.example/999.flac","format_id":6,"sampling_rate":44.1,"bit_depth":16,"sample":false}"""),
            )

            val http = OkHttpClient()
            val webClient =
                QobuzWebCredentialsClient(
                    client = http,
                    openOrigin = openServer.url("").toString().trimEnd('/'),
                    playOrigin = playServer.url("").toString().trimEnd('/'),
                )
            val tester =
                QobuzConnectionTester(
                    client = http,
                    baseUrl = apiServer.url("").toString().trimEnd('/'),
                    webCredentialsClient = webClient,
                )

            val result =
                tester.test(
                    appId = "712109809",
                    appSecretRaw = "589be88e4538daea11f509d29e4a23b1",
                    userAuthToken = "valid_play_token",
                    tryWebCredentialsFallback = true,
                )

            assertTrue(result is QobuzConnectionResult.Connected)
            val connected = result as QobuzConnectionResult.Connected
            assertTrue(connected.signingValid)
            assertTrue(connected.account.hiRes)
            assertNotNull(connected.healedCredentials)
            val healed = connected.healedCredentials!!
            assertEquals("798273057", healed.appId)
            assertEquals("$badSecret,$goodSecret", healed.normalizedSecrets)
        } finally {
            apiServer.shutdown()
            playServer.shutdown()
            openServer.shutdown()
        }
    }
}
