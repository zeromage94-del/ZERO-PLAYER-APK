package re.muwmix.yuma.flaccore.qbdlx

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.flaccore.FlacConfig
import re.muwmix.yuma.flaccore.FlacKvStore

/** Conta conectada por e-mail: convive com o token colado, que continua com prioridade. */
class QbdlxCredentialStoreLoginTest {
    private class Config : FlacConfig {
        override suspend fun qbdlxEnabled() = true
        override suspend fun qbdlxAppId() = "111111111"
        override suspend fun qbdlxAppSecret() = "primary_secret"
        override suspend fun qbdlxTokenPool() = ""
    }

    private class Kv : FlacKvStore {
        val map = HashMap<String, String?>()
        override suspend fun get(key: String) = map[key]
        override suspend fun put(key: String, value: String?) { map[key] = value }
    }

    private fun store(pool: String, kv: Kv = Kv()) =
        QbdlxCredentialStore(Config(), kv, QbdlxPoolProvider { pool })

    @Test
    fun `token colado continua com prioridade sobre a conta conectada`() = runTest {
        val s = store("pasted_tok")
        s.setUserCredential("login_tok", "999999999", "login_secret", "user@example.com")

        assertEquals("pasted_tok", s.activeToken())
        assertEquals("user@example.com", s.connectedEmail())
        assertEquals(QbdlxSigning("111111111", "primary_secret"), s.signingFor("pasted_tok"))
        assertEquals(QbdlxSigning("999999999", "login_secret"), s.signingFor("login_tok"))
    }

    @Test
    fun `conta conectada assume quando nao ha token colado vivo`() = runTest {
        val s = store("pasted_tok")
        s.setUserCredential("login_tok", "999999999", "login_secret")

        s.markDead("pasted_tok")

        assertEquals("login_tok", s.activeToken())
        assertFalse(s.allDead())
        assertEquals(listOf("login_tok"), s.tokensForRegion(null))
    }

    @Test
    fun `sem nenhum token a conta conectada habilita a fonte`() = runTest {
        val s = store("")
        assertTrue(s.allDead())

        s.setUserCredential("login_tok", "999999999", "login_secret")
        assertFalse(s.allDead())
        assertEquals("login_tok", s.activeToken())

        s.markDead("login_tok")
        assertTrue(s.allDead())
    }

    @Test
    fun `desconectar apaga so a conta e mantem o token colado`() = runTest {
        val kv = Kv()
        val s = store("pasted_tok", kv)
        s.setUserCredential("login_tok", "999999999", "login_secret", "user@example.com")

        s.clearUserCredential()

        assertNull(s.loginCredential())
        assertNull(s.connectedEmail())
        assertEquals("pasted_tok", s.activeToken())
    }

    @Test
    fun `secret recusado da conta conectada passa ao proximo e para ao dar a volta`() = runTest {
        val s = store("")
        s.setUserCredential("login_tok", "999999999", "aaa, bbb")
        assertEquals("aaa", s.signingFor("login_tok").appSecret)

        assertTrue(s.rotateSecretAfterRejection("999999999", "aaa"))
        assertEquals("bbb", s.signingFor("login_tok").appSecret)

        assertFalse(s.rotateSecretAfterRejection("999999999", "bbb"))
    }
}
