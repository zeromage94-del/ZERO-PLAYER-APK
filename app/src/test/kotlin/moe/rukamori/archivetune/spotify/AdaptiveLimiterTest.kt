package moe.rukamori.archivetune.spotify

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AdaptiveLimiterTest {
    @Test
    fun `nunca roda mais buscas ao mesmo tempo do que o limite`() = runTest {
        val limiter = AdaptiveLimiter(min = 2, max = 6, initial = 4)
        val running = AtomicInteger()
        val peak = AtomicInteger()
        (1..40).map {
            async {
                limiter.withPermit {
                    val now = running.incrementAndGet()
                    peak.updateAndGet { maxOf(it, now) }
                    delay(50)
                    running.decrementAndGet()
                }
            }
        }.awaitAll()
        assertEquals(4, peak.get())
    }

    @Test
    fun `sobe com sucesso seguido e nao passa do maximo`() = runTest {
        val limiter = AdaptiveLimiter(min = 2, max = 6, initial = 4, growAfter = 2)
        repeat(100) { limiter.report(success = true) }
        assertEquals(6, limiter.limit)
    }

    @Test
    fun `erro corta pela metade e aumenta a pausa`() = runTest {
        val limiter = AdaptiveLimiter(min = 2, max = 6, initial = 6, baseSpacingMs = 150, backoffSpacingMs = 1_200)
        limiter.report(success = false)
        assertEquals(3, limiter.limit)
        assertEquals(1_200L, limiter.spacingMs)
        limiter.report(success = false)
        limiter.report(success = false)
        assertEquals(2, limiter.limit)
        assertTrue(limiter.spacingMs > 150L)
    }
}
