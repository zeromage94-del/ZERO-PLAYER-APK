package moe.rukamori.archivetune.spotify.net

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import moe.rukamori.archivetune.spotify.Spotify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class SpotifyRateLimiterTest {
    private val now = 1_700_000_000_000L

    private fun httpDate(epochMs: Long): String =
        DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.UTC))

    @Test
    fun retryAfterSecondsIsParsed() {
        assertEquals(5_000L, SpotifyRateLimiter.parseRetryAfterMs("5", now))
        assertEquals(0L, SpotifyRateLimiter.parseRetryAfterMs(" 0 ", now))
    }

    @Test
    fun retryAfterIsCappedAtSixtySeconds() {
        assertEquals(60_000L, SpotifyRateLimiter.parseRetryAfterMs("3600", now))
        assertEquals(60_000L, SpotifyRateLimiter.parseRetryAfterMs(httpDate(now + 10 * 60_000L), now))
    }

    @Test
    fun retryAfterHttpDateIsParsed() {
        assertEquals(10_000L, SpotifyRateLimiter.parseRetryAfterMs(httpDate(now + 10_000L), now))
        assertEquals(0L, SpotifyRateLimiter.parseRetryAfterMs(httpDate(now - 10_000L), now))
    }

    @Test
    fun invalidRetryAfterReturnsNull() {
        assertNull(SpotifyRateLimiter.parseRetryAfterMs(null, now))
        assertNull(SpotifyRateLimiter.parseRetryAfterMs("", now))
        assertNull(SpotifyRateLimiter.parseRetryAfterMs("soon", now))
        assertNull(SpotifyRateLimiter.parseRetryAfterMs("-3", now))
    }

    @Test
    fun register429OpensGlobalCooldownAndNeverShortensIt() {
        var clock = now
        val limiter = SpotifyRateLimiter(clock = { clock })
        assertEquals(0L, limiter.cooldownRemainingMs())

        assertEquals(3_000L, limiter.register429("3", attempt = 0))
        assertEquals(3_000L, limiter.cooldownRemainingMs())

        // Um 429 posterior com espera menor não encurta o cooldown vigente.
        limiter.register429("1", attempt = 0)
        assertEquals(3_000L, limiter.cooldownRemainingMs())

        clock += 2_000L
        assertEquals(1_000L, limiter.cooldownRemainingMs())
        clock += 1_000L
        assertEquals(0L, limiter.cooldownRemainingMs())
    }

    @Test
    fun cooldownIsSharedByEveryCallerOfTheLimiter() =
        runBlocking {
            var clock = now
            val slept = mutableListOf<Long>()
            val limiter =
                SpotifyRateLimiter(
                    clock = { clock },
                    sleeper = { ms ->
                        slept += ms
                        clock += ms
                    },
                )
            limiter.register429("2", attempt = 0)

            val calls = AtomicInteger()
            List(3) { async { limiter.withPermit { calls.incrementAndGet() } } }.awaitAll()

            assertEquals(3, calls.get())
            // A primeira chamada esperou os 2 s inteiros; as outras já encontraram o cooldown vencido.
            assertEquals(2_000L, slept.sum())
            assertEquals(0L, limiter.cooldownRemainingMs())
        }

    @Test
    fun optionalCallFailsAtOnceInsteadOfWaitingTheCooldown() =
        runBlocking {
            val slept = mutableListOf<Long>()
            val limiter = SpotifyRateLimiter(clock = { now }, sleeper = { slept += it })
            limiter.register429("48", attempt = 0)

            var called = false
            val error = runCatching { limiter.withPermit(maxCooldownWaitMs = 0L) { called = true } }.exceptionOrNull()

            assertEquals(429, (error as Spotify.SpotifyException).statusCode)
            assertEquals(48L, error.retryAfterSec)
            assertEquals(false, called)
            assertTrue(slept.isEmpty())
        }

    /** api.spotify.com answers 429 to the web player's token; home and playlists use another API and can't stop with it. */
    @Test
    fun webApiCooldownDoesNotHoldTheGraphqlCalls() {
        SpotifyRateLimiter.WebApi.register429("1", attempt = 0)

        assertTrue(SpotifyRateLimiter.WebApi.cooldownRemainingMs() > 0L)
        assertEquals(0L, SpotifyRateLimiter.Gql.cooldownRemainingMs())
    }

    @Test
    fun concurrencyIsLimited() =
        runBlocking {
            val limiter = SpotifyRateLimiter(maxConcurrent = 2)
            val active = AtomicInteger()
            val peak = AtomicInteger()
            List(8) {
                async {
                    limiter.withPermit {
                        val current = active.incrementAndGet()
                        peak.accumulateAndGet(current, ::maxOf)
                        repeat(5) { yield() }
                        active.decrementAndGet()
                    }
                }
            }.awaitAll()
            assertEquals(2, peak.get())
        }

    @Test
    fun backoffWithoutRetryAfterGrowsWithBoundedJitter() {
        val random = Random(42)
        repeat(50) {
            val first = SpotifyRateLimiter.backoffMs(0, random)
            assertTrue(first in 1_000L..1_500L)
            val third = SpotifyRateLimiter.backoffMs(2, random)
            assertTrue(third in 4_000L..4_500L)
            val capped = SpotifyRateLimiter.backoffMs(10, random)
            assertTrue(capped in 16_000L..16_500L)
        }
        var clock = now
        val limiter = SpotifyRateLimiter(clock = { clock }, random = Random(7))
        val wait = limiter.register429(null, attempt = 1)
        assertTrue(wait in 2_000L..2_500L)
        assertEquals(wait, limiter.cooldownRemainingMs())
    }
}
