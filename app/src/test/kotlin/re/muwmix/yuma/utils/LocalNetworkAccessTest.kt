/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkAccessTest {
    @Test
    fun anotherDeviceOnTheNetworkNeedsThePermission() {
        listOf("192.168.0.10", " 10.0.0.2 ", "172.16.4.1", "[fd00::1]", "pc.local").forEach {
            assertTrue(it, isOnLocalNetwork(it))
        }
    }

    @Test
    fun thePhoneItselfAndTheInternetDoNot() {
        listOf("127.0.0.1", "localhost", "::1", "[::1]", "8.8.8.8", "proxy.example.com", "", null).forEach {
            assertFalse(it.toString(), isOnLocalNetwork(it))
        }
    }
}
