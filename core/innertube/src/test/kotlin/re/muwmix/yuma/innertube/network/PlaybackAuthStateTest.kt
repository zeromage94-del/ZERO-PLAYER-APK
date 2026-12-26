package re.muwmix.yuma.innertube.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackAuthStateTest {
    @Test
    fun `a visitor id is never sent as an account`() {
        // O que ficava salvo ao abrir a tela de login e sair sem entrar.
        val guest = PlaybackAuthState(visitorData = "visitor", dataSyncId = "123456789||").normalized()

        assertNull(guest.accountDataSyncId)
        assertNull(guest.copy(cookie = "VISITOR_INFO1_LIVE=abc; YSC=def").normalized().accountDataSyncId)
    }

    @Test
    fun `a signed in account keeps its id`() {
        val account = PlaybackAuthState(cookie = "SAPISID=abc; SID=def", dataSyncId = "123456789||").normalized()

        assertEquals("123456789", account.accountDataSyncId)
    }
}
