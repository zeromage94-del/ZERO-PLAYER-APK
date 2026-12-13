/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.innertube.playback

import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.innertube.network.PlaybackAuthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class RefusedVisitorRetryTest {
    private class Refused : Exception()

    private val asked = mutableListOf<String?>()
    private var created = 0

    private fun retry(vararg newVisitors: String?) =
        RefusedVisitorRetry(isRefusal = { it is Refused }) { newVisitors.getOrNull(created++) }

    private fun RefusedVisitorRetry.play(
        account: String,
        vararg accepted: String,
    ): String? =
        runBlocking {
            run(PlaybackAuthState(visitorData = account)) { authState ->
                asked += authState.visitorData
                if (authState.visitorData !in accepted) throw Refused()
                authState.visitorData
            }
        }

    @Test
    fun `an accepted visitor is used as it is`() {
        assertEquals("account", retry("new").play("account", "account"))
        assertEquals(0, created)
    }

    @Test
    fun `a refused visitor is replaced and the next song starts with the one that worked`() {
        val retry = retry("alsoRefused", "good")

        assertEquals("good", retry.play("account", "good"))
        assertEquals(listOf("account", "alsoRefused", "good"), asked)

        asked.clear()
        assertEquals("good", retry.play("account", "good"))
        assertEquals(listOf("good"), asked)
        assertEquals(2, created)
    }

    @Test
    fun `a new account visitor is tried before any replacement`() {
        val retry = retry("good")
        retry.play("account", "good")
        asked.clear()

        assertEquals("otherAccount", retry.play("otherAccount", "otherAccount", "good"))
        assertEquals(listOf("otherAccount"), asked)
    }

    @Test
    fun `gives up with the refusal when no visitor works`() {
        assertThrows(Refused::class.java) { retry(*Array(20) { "refused$it" }).play("account", "good") }
        assertEquals(5, created)
    }

    @Test
    fun `other failures do not look for a new visitor`() {
        assertThrows(IOException::class.java) {
            runBlocking { retry("good").run<String>(PlaybackAuthState(visitorData = "account")) { throw IOException("offline") } }
        }
        assertEquals(0, created)
    }
}
