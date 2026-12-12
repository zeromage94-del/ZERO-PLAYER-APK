package moe.rukamori.archivetune.lyrics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRequestGuardTest {
    @Test
    fun simultaneousRequestsShareOneFetch() =
        runTest {
            val requests = InFlightRequests<String, String>(backgroundScope)
            val gate = CompletableDeferred<String>()
            var fetches = 0
            val callers =
                List(8) {
                    async {
                        requests.await("song") {
                            fetches++
                            gate.await()
                        }
                    }
                }
            runCurrent()
            gate.complete("letra")
            assertEquals(List(8) { "letra" }, callers.awaitAll())
            assertEquals(1, fetches)
        }

    @Test
    fun cancelledCallerDoesNotRestartTheFetchForTheNextOne() =
        runTest {
            val requests = InFlightRequests<String, String>(backgroundScope)
            val gate = CompletableDeferred<String>()
            var fetches = 0
            suspend fun ask() =
                requests.await("song") {
                    fetches++
                    gate.await()
                }
            val first = launch { ask() }
            runCurrent()
            first.cancelAndJoin()
            val second = async { ask() }
            runCurrent()
            gate.complete("letra")
            assertEquals("letra", second.await())
            assertEquals(1, fetches)
        }

    @Test
    fun finishedOrForgottenRequestsFetchAgain() =
        runTest {
            val requests = InFlightRequests<String, Int>(backgroundScope)
            var fetches = 0
            assertEquals(1, requests.await("song") { ++fetches })
            runCurrent()
            assertEquals(2, requests.await("song") { ++fetches })
        }

    @Test
    fun missingEntryExpiresAndCacheStaysBounded() {
        var time = 0L
        val cache = NegativeCache<String>(ttlMs = 1_000, maxEntries = 2) { time }
        cache.add("a")
        assertTrue("a" in cache)
        time = 999
        assertTrue("a" in cache)
        time = 1_000
        assertFalse("a" in cache)

        listOf("b", "c", "d").forEach(cache::add)
        assertFalse("b" in cache)
        assertTrue("c" in cache && "d" in cache)
        cache.remove("c")
        assertFalse("c" in cache)
        cache.clear()
        assertFalse("d" in cache)
    }
}
