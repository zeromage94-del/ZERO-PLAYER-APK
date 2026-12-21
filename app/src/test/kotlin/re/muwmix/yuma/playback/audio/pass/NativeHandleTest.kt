/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class NativeHandleTest {
    @Test
    fun `after being taken it answers closed`() {
        val handle = NativeHandle(7L)
        assertEquals(7L, handle.use({ -1L }) { it })
        assertEquals(7L, handle.take())
        assertEquals(-1L, handle.use({ -1L }) { it })
    }

    @Test
    fun `only one of many threads gets the pointer to free`() {
        val handle = NativeHandle(7L)
        val start = CountDownLatch(1)
        val winners = AtomicInteger()
        val threads = List(8) {
            thread {
                start.await()
                if (handle.take() != 0L) winners.incrementAndGet()
            }
        }
        start.countDown()
        threads.forEach(Thread::join)
        assertEquals(1, winners.get())
    }

    @Test
    fun `taking waits for the call that still uses the pointer`() {
        val handle = NativeHandle(7L)
        val inside = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val freed = AtomicBoolean(false)
        val freedWhileInUse = AtomicBoolean(false)
        val user = thread {
            handle.use({ }) {
                inside.countDown()
                finish.await()
                freedWhileInUse.set(freed.get())
            }
        }
        inside.await()
        val closer = thread {
            handle.take()
            freed.set(true)
        }
        closer.join(100)
        assertFalse(freed.get())
        finish.countDown()
        user.join(TimeUnit.SECONDS.toMillis(5))
        closer.join(TimeUnit.SECONDS.toMillis(5))
        assertFalse(freedWhileInUse.get())
        assertEquals(true, freed.get())
    }
}
