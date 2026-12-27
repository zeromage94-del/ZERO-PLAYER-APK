/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lossless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlacSourceStateTest {
    private val now = 1_800_000_000_000L
    private val nowSec = now / 1000L

    private fun state(
        isEnabled: Boolean = true,
        usesMonochrome: Boolean = true,
        hasOwnServer: Boolean = false,
        hasSession: Boolean = false,
        sessionExpiresSec: Long = 0L,
        unreachableAtMillis: Long = 0L,
    ) = communitySourceState(
        isEnabled,
        usesMonochrome,
        hasOwnServer,
        hasSession,
        sessionExpiresSec,
        unreachableAtMillis,
        now,
    )

    @Test
    fun `an account connected by email counts as configured`() {
        assertEquals(
            QobuzAccount.Email,
            qobuzAccountOf(pasted = listOf("", "", ""), emailLogin = listOf("id", "secret", "token")),
        )
    }

    @Test
    fun `a pasted token wins over the email account`() {
        assertEquals(
            QobuzAccount.Token,
            qobuzAccountOf(pasted = listOf("id", "secret", "token"), emailLogin = listOf("id", "secret", "token")),
        )
    }

    @Test
    fun `an incomplete pair of credentials is not an account`() {
        assertEquals(
            QobuzAccount.None,
            qobuzAccountOf(pasted = listOf("id", " ", "token"), emailLogin = listOf(null, "secret", "token")),
        )
    }

    @Test
    fun `the switch off wins over an active session`() {
        assertEquals(CommunitySourceState.Off, state(isEnabled = false, hasSession = true, sessionExpiresSec = nowSec + 9_000))
    }

    @Test
    fun `an active session tells how long it lasts`() {
        assertEquals(CommunitySourceState.Active(300), state(hasSession = true, sessionExpiresSec = nowSec + 5 * 3600))
        assertEquals(CommunitySourceState.Active(null), state(hasSession = true, sessionExpiresSec = 0L))
    }

    @Test
    fun `a session warns only in the last half hour`() {
        assertTrue(CommunitySourceState.Active(29).isExpiring)
        assertFalse(CommunitySourceState.Active(30).isExpiring)
        assertFalse(CommunitySourceState.Active(null).isExpiring)
    }

    @Test
    fun `an expired or missing session needs the check again`() {
        assertEquals(CommunitySourceState.NeedsCheck, state(hasSession = false))
        assertEquals(CommunitySourceState.NeedsCheck, state(hasSession = true, sessionExpiresSec = nowSec + 30))
    }

    @Test
    fun `an own server works without a session`() {
        assertEquals(CommunitySourceState.OwnServer, state(hasOwnServer = true))
        assertEquals(CommunitySourceState.OwnServer, state(usesMonochrome = false, hasOwnServer = true))
        assertEquals(CommunitySourceState.NeedsServer, state(usesMonochrome = false))
    }

    @Test
    fun `a failed test is shown for a while and then forgotten`() {
        val recent = now - 60_000L
        assertEquals(CommunitySourceState.Unreachable(recent), state(hasSession = true, unreachableAtMillis = recent))
        assertEquals(CommunitySourceState.NeedsCheck, state(unreachableAtMillis = now - 7 * 60 * 60 * 1000L))
        assertEquals(CommunitySourceState.NeedsCheck, state(unreachableAtMillis = now + 60_000L))
    }
}
