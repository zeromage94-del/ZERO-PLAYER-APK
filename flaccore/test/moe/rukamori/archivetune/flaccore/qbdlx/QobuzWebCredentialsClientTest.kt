package moe.rukamori.archivetune.flaccore.qbdlx

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class QobuzWebCredentialsClientTest {
    @Test
    fun `extractOpenQobuzCreds parses app_id and 32-char hex secret`() {
        val sampleJs = """var cfg={foo:1,app_id:"798273057",app_secret:"abb21364945c0583309667d13ca3d93a",bar:2};"""
        val creds = QobuzWebCredentialsClient.extractOpenQobuzCreds(sampleJs)
        assertNotNull(creds)
        assertEquals("798273057", creds!!.appId)
        assertEquals(listOf("abb21364945c0583309667d13ca3d93a"), creds.appSecrets)
        assertEquals("abb21364945c0583309667d13ca3d93a", creds.normalizedSecrets)
    }

    @Test
    fun `extractPlayBundleCreds decodes timezone-seeded base64 secrets`() {
        val secret = "0123456789abcdef0123456789abcdef"
        val encoded = Base64.getEncoder().encodeToString(secret.toByteArray(Charsets.UTF_8))
        val padded = encoded + "X".repeat(44)
        val seed = padded.substring(0, 20)
        val info = padded.substring(20, 40)
        val extras = padded.substring(40)
        val bundleJs =
            """
            production:{api:{appId:"950096963",appSecret:""}}
            h.initialSeed("$seed",window.utimezone.berlin)
            name:"Europe/Berlin",info:"$info",extras:"$extras"
            """.trimIndent()

        val creds = QobuzWebCredentialsClient.extractPlayBundleCreds(bundleJs)
        assertNotNull(creds)
        assertEquals("950096963", creds!!.appId)
        assertEquals(listOf(secret), creds.appSecrets)
    }

    @Test
    fun `fetch reads open origin first and falls back to play origin when open fails`() = runBlocking {
        val openServer = MockWebServer()
        val playServer = MockWebServer()
        try {
            openServer.start()
            playServer.start()

            // Case 1: open.qobuz.com succeeds
            openServer.enqueue(MockResponse().setBody("""<script src="/resources/1.2.3/app.js"></script>"""))
            openServer.enqueue(
                MockResponse().setBody("""app_id:"123456789",app_secret:"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa""""),
            )
            val client =
                QobuzWebCredentialsClient(
                    client = OkHttpClient(),
                    openOrigin = openServer.url("").toString().trimEnd('/'),
                    playOrigin = playServer.url("").toString().trimEnd('/'),
                )
            val openCreds = client.fetch()
            assertNotNull(openCreds)
            assertEquals("123456789", openCreds!!.appId)
            assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", openCreds.normalizedSecrets)

            // Case 2: open.qobuz.com fails 404 -> falls back to play.qobuz.com bundle
            val secret = "fedcba9876543210fedcba9876543210"
            val encoded = Base64.getEncoder().encodeToString(secret.toByteArray(Charsets.UTF_8)) + "Z".repeat(44)
            openServer.enqueue(MockResponse().setResponseCode(404))
            playServer.enqueue(MockResponse().setBody("""<script src="/resources/7.1.0/bundle.js"></script>"""))
            playServer.enqueue(
                MockResponse().setBody(
                    """production:{api:{appId:"987654321"}} initialSeed("${encoded.substring(0, 16)}",window.utimezone.london) name:"Europe/London",info:"${encoded.substring(16, 36)}",extras:"${encoded.substring(36)}"""",
                ),
            )
            val playCreds = client.fetch()
            assertNotNull(playCreds)
            assertEquals("987654321", playCreds!!.appId)
            assertEquals(secret, playCreds.normalizedSecrets)

            // Case 3: both fail -> returns null cleanly
            openServer.enqueue(MockResponse().setResponseCode(500))
            playServer.enqueue(MockResponse().setResponseCode(500))
            assertNull(client.fetch())
        } finally {
            openServer.shutdown()
            playServer.shutdown()
        }
    }
}
