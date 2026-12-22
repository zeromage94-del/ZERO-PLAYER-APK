package re.muwmix.yuma.playback.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeyPressTest {
    private var now = 0L
    private val waiting = mutableListOf<Pair<Long, Runnable>>()
    private val events = mutableListOf<String>()
    private val press =
        VolumeKeyPress(
            schedule = { delay, action -> waiting += now + delay to action },
            cancel = { action -> waiting.removeAll { it.second === action } },
            onHold = { events += "hold $it" },
            onTap = { events += "tap $it" },
        )

    private fun pass(ms: Long) {
        now += ms
        waiting.filter { it.first <= now }.sortedBy { it.first }.forEach {
            if (waiting.remove(it)) it.second.run()
        }
    }

    @Test
    fun `a short press is still a volume step`() {
        press.onDirection(1)
        pass(100)
        press.onDirection(0)
        pass(1_000)
        assertEquals(listOf("tap 1"), events)
    }

    @Test
    fun `holding skips once and leaves the volume alone`() {
        press.onDirection(-1)
        repeat(10) {
            pass(100)
            press.onDirection(-1)
        }
        press.onDirection(0)
        assertEquals(listOf("hold -1"), events)
    }

    @Test
    fun `a lost release does not block the next press`() {
        press.onDirection(1)
        pass(600)
        pass(5_000)
        press.onDirection(1)
        press.onDirection(0)
        assertEquals(listOf("hold 1", "tap 1"), events)
    }

    @Test
    fun `keys come from the system or from its interface, never from another app`() {
        assertTrue(isPhoneKeys(1000, "android"))
        assertTrue(isPhoneKeys(10057, "com.android.systemui"))
        assertFalse(isPhoneKeys(10372, "com.example.app"))
    }
}
