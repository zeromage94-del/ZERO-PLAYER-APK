package moe.rukamori.archivetune.download

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateThrottleTest {
    @Test
    fun firstUpdateIsImmediateAndNextOnesWaitForTheInterval() {
        val throttle = UpdateThrottle(1000L)
        assertEquals(0L, throttle.delayFrom(50L))

        throttle.onUpdated(50L)
        assertEquals(1000L, throttle.delayFrom(50L))
        assertEquals(300L, throttle.delayFrom(750L))
        assertEquals(0L, throttle.delayFrom(1050L))
        assertEquals(0L, throttle.delayFrom(90_000L))
    }

    @Test
    fun burstOfEventsNeverExceedsOneUpdatePerInterval() {
        val throttle = UpdateThrottle(1000L)
        val updates = (0L..10_000L step 10).filter { now ->
            (throttle.delayFrom(now) == 0L).also { if (it) throttle.onUpdated(now) }
        }
        assertEquals((0L..10_000L step 1000).toList(), updates)
    }
}
