package moe.rukamori.archivetune.flaccore.qbdlx

import kotlinx.coroutines.test.runTest
import moe.rukamori.archivetune.flaccore.FlacConfig
import moe.rukamori.archivetune.flaccore.FlacKvStore
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Fase 2 / P0-6: vários Qobuz App Secrets colados de qualquer jeito não podem virar uma string única
 * inválida, e a recusa de assinatura tem que ser detectada no corpo inteiro (não truncado) para a
 * rotação para o próximo secret acontecer.
 */
class QobuzSecretsRotationTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer(); server.start()
    }

    @After fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `parse separa por espaco quebra de linha ponto e virgula e virgula`() {
        assertEquals(
            listOf("aaa", "bbb", "ccc", "ddd", "eee"),
            QobuzSecrets.parse("  aaa bbb\nccc;ddd , eee\t"),
        )
    }

    @Test
    fun `normalize grava separado por virgula e nunca funde secrets`() {
        assertEquals("aaa,bbb,ccc", QobuzSecrets.normalize("aaa bbb\r\nccc"))
        assertEquals("", QobuzSecrets.normalize("  \n "))
        assertEquals("", QobuzSecrets.normalize(null))
    }

    @Test
    fun `credential store usa secrets colados com quebra de linha`() = runTest {
        val store = QbdlxCredentialStore(Config("aaa\nbbb ccc"), Kv(), QbdlxPoolProvider { "" })
        assertEquals(listOf("aaa", "bbb", "ccc"), store.primarySecretCandidates())
        assertEquals("aaa", store.signingFor("token").appSecret)
    }

    @Test
    fun `recusa de assinatura detectada mesmo apos 120 caracteres do corpo`() {
        val longBody = "{\"status\":\"error\",\"message\":\"" + "x".repeat(300) + " request_sig mismatch\"}"
        assertTrue(QbdlxApiClient.isSignatureRejection(400, longBody))
        assertTrue(QbdlxApiClient.isSignatureRejection(400, "Invalid Signature"))
        assertTrue(QbdlxApiClient.isSignatureRejection(400, """{"message":"Invalid Request Signature"}"""))
        assertFalse(QbdlxApiClient.isSignatureRejection(500, longBody))
        assertFalse(QbdlxApiClient.isSignatureRejection(400, "outro erro"))
    }

    @Test
    fun `getFileUrl rotaciona para o proximo secret quando request_sig vem no fim do corpo longo`() = runTest {
        val store = QbdlxCredentialStore(Config("errado1 errado2,certo"), Kv(), QbdlxPoolProvider { "" })
        val client = QbdlxApiClient(Config("errado1 errado2,certo"), OkHttpClient(), QbdlxSigner { 1000L }, store)
            .also { it.baseUrl = server.url("/").toString().trimEnd('/') }
        val rejection = "{\"message\":\"" + "y".repeat(400) + " Invalid Request Signature parameter (request_sig)\"}"
        server.enqueue(MockResponse().setResponseCode(400).setBody(rejection))
        server.enqueue(MockResponse().setResponseCode(400).setBody(rejection))
        server.enqueue(
            MockResponse().setBody(
                """{"track_id":1,"format_id":6,"url":"https://cdn/x.flac","bit_depth":16,"sampling_rate":44.1,"sample":false,"restrictions":[]}""",
            ),
        )

        val result = client.getFileUrl(1L, 6, "tok")

        assertTrue(result is QbdlxResolveResult.Ok)
        assertEquals(3, server.requestCount)
        assertEquals("certo", store.signingFor("tok").appSecret)
    }

    @Test
    fun `todos os secrets recusados sobe QbdlxSignatureException`() = runTest {
        val store = QbdlxCredentialStore(Config("a b"), Kv(), QbdlxPoolProvider { "" })
        val client = QbdlxApiClient(Config("a b"), OkHttpClient(), QbdlxSigner { 1000L }, store)
            .also { it.baseUrl = server.url("/").toString().trimEnd('/') }
        repeat(2) { server.enqueue(MockResponse().setResponseCode(400).setBody("bad request_sig")) }
        try {
            client.getFileUrl(1L, 6, "tok")
            fail("deveria lançar QbdlxSignatureException")
        } catch (e: QbdlxSignatureException) {
            assertEquals("app", e.appId)
        }
    }

    @Test
    fun `429 com Retry-After em segundos chega na excecao limitado ao teto`() = runTest {
        val store = QbdlxCredentialStore(Config("s"), Kv(), QbdlxPoolProvider { "" })
        val client = QbdlxApiClient(Config("s"), OkHttpClient(), QbdlxSigner { 1000L }, store)
            .also { it.baseUrl = server.url("/").toString().trimEnd('/') }
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "7").setBody("slow down"))
        try {
            client.search("q", "tok")
            fail("deveria lançar QbdlxApiException")
        } catch (e: QbdlxApiException) {
            assertEquals(429, e.status)
            assertEquals(7_000L, e.retryAfterMs)
        }
    }

    @Test
    fun `parseRetryAfterMs aceita segundos e HTTP-date e limita o teto`() {
        assertEquals(0L, QbdlxApiClient.parseRetryAfterMs(null))
        assertEquals(0L, QbdlxApiClient.parseRetryAfterMs("lixo"))
        assertEquals(30_000L, QbdlxApiClient.parseRetryAfterMs("30"))
        assertEquals(QbdlxApiClient.MAX_RETRY_AFTER_MS, QbdlxApiClient.parseRetryAfterMs("99999"))
        val now = java.time.ZonedDateTime.parse("Sun, 06 Nov 1994 08:49:37 GMT", java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant().toEpochMilli()
        assertEquals(20_000L, QbdlxApiClient.parseRetryAfterMs("Sun, 06 Nov 1994 08:49:57 GMT", nowMs = now))
    }

    private class Config(private val secrets: String) : FlacConfig {
        override suspend fun qbdlxEnabled() = true
        override suspend fun qbdlxAppId() = "app"
        override suspend fun qbdlxAppSecret() = secrets
        override suspend fun qbdlxTokenPool() = ""
    }

    private class Kv : FlacKvStore {
        val map = HashMap<String, String?>()
        override suspend fun get(key: String) = map[key]
        override suspend fun put(key: String, value: String?) { map[key] = value }
    }
}
