package moe.rukamori.archivetune.flaccore.qbdlx

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import moe.rukamori.archivetune.flaccore.FlacConfig
import moe.rukamori.archivetune.flaccore.FlacKvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QbdlxSecretRotationTest {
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

    private fun store(secrets: String, kv: Kv = Kv()) =
        QbdlxCredentialStore(Config(secrets), kv, QbdlxPoolProvider { "" })

    @Test
    fun `varios secrets colados sao separados e o primeiro e usado`() = runTest {
        val s = store("aaa, bbb,ccc")
        assertEquals(listOf("aaa", "bbb", "ccc"), s.primarySecretCandidates())
        assertEquals("aaa", s.signingFor("token").appSecret)
    }

    @Test
    fun `recusas simultaneas do mesmo secret avancam uma vez so e todas tentam de novo`() = runTest {
        val s = store("aaa,bbb,ccc")
        s.signingFor("token")
        val results = (1..10).map { async { s.rotateSecretAfterRejection("app", "aaa") } }.awaitAll()
        assertTrue(results.all { it })
        assertEquals("bbb", s.signingFor("token").appSecret)
    }

    @Test
    fun `sem mais secrets a rotacao para`() = runTest {
        val s = store("aaa,bbb")
        assertTrue(s.rotateSecretAfterRejection("app", "aaa"))
        assertFalse(s.rotateSecretAfterRejection("app", "bbb"))
    }

    @Test
    fun `o secret que funcionou e lembrado depois de reiniciar`() = runTest {
        val kv = Kv()
        val first = store("aaa,bbb,ccc", kv)
        first.signingFor("token")
        first.rotateSecretAfterRejection("app", "aaa")
        first.rotateSecretAfterRejection("app", "bbb")
        val restarted = store("aaa,bbb,ccc", kv)
        assertEquals("ccc", restarted.signingFor("token").appSecret)
    }

    @Test
    fun `indice salvo no ultimo secret volta ao primeiro`() = runTest {
        val kv = Kv()
        val first = store("aaa,bbb,ccc", kv)
        first.signingFor("token")
        first.rotateSecretAfterRejection("app", "aaa")
        first.rotateSecretAfterRejection("app", "bbb")
        val restarted = store("aaa,bbb,ccc", kv)
        assertEquals("ccc", restarted.signingFor("token").appSecret)
        assertTrue(restarted.rotateSecretAfterRejection("app", "ccc"))
        assertEquals("aaa", restarted.signingFor("token").appSecret)
        assertTrue(restarted.rotateSecretAfterRejection("app", "aaa"))
        assertFalse(restarted.rotateSecretAfterRejection("app", "bbb"))
    }
}
