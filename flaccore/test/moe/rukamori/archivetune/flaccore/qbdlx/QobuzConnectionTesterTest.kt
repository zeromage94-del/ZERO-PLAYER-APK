package moe.rukamori.archivetune.flaccore.qbdlx

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
