package re.muwmix.yuma.download

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class QobuzRequestGateTest {
    private fun TestScope.gate(
        breakAfter: Int = 3,
        callTimeoutMs: Long = 30_000L,
    ) = QobuzRequestGate(
        minSpacingMs = 600L,
        maxSpacingMs = 600L,
        callTimeoutMs = callTimeoutMs,
        breakAfter = breakAfter,
        baseBackoffMs = 15_000L,
        maxBackoffMs = 5 * 60_000L,
        slowMissMs = 10_000L,
        clock = { currentTime },
        spacing = { from, _ -> from },
    )

    @Test
    fun `runs one request at a time with spacing between them`() =
        runTest {
            val gate = gate()
            val running = AtomicInteger(0)
            var maxRunning = 0
            val starts = mutableListOf<Long>()

            (1..4).map {
                async {
                    gate.run {
                        starts += currentTime
                        maxRunning = maxOf(maxRunning, running.incrementAndGet())
                        delay(100)
                        running.decrementAndGet()
                        "url"
                    }
                }
            }.awaitAll()

            assertEquals(1, maxRunning)
            starts.zipWithNext().forEach { (a, b) -> assertTrue("gap ${b - a}", b - a >= 700L) }
        }

    @Test
    fun `fast empty answer is a miss and does not open the circuit`() =
        runTest {
            val gate = gate(breakAfter = 2)
            repeat(5) { assertEquals(QobuzRequestGate.Outcome.Missing, gate.run<String> { null }) }
            assertTrue(!gate.isOpen)
        }

    @Test
    fun `timeouts open the circuit with exponential backoff and success closes it`() =
        runTest {
            val gate = gate(breakAfter = 2, callTimeoutMs = 1_000L)
            val hang: suspend () -> String? = {
                delay(60_000)
                "late"
            }

            assertTrue(gate.run(hang) is QobuzRequestGate.Outcome.Trouble)
            assertTrue(gate.run(hang) is QobuzRequestGate.Outcome.Trouble)
            assertTrue("circuit should be open", gate.isOpen)
            val firstBlock = gate.blockedUntil - currentTime
            assertEquals(15_000L, firstBlock)

            // With the circuit open the request does not even run.
            val calls = AtomicInteger(0)
            val blocked = gate.run { calls.incrementAndGet(); "x" }
            assertTrue(blocked is QobuzRequestGate.Outcome.Trouble)
            assertEquals(0, calls.get())

            delay(firstBlock)
            gate.run(hang)
            gate.run(hang)
            assertEquals(30_000L, gate.blockedUntil - currentTime)

            delay(30_000L)
            assertEquals(QobuzRequestGate.Outcome.Served("ok"), gate.run { "ok" })
            gate.run(hang)
            gate.run(hang)
            assertEquals("backoff restarts after a success", 15_000L, gate.blockedUntil - currentTime)
        }

    @Test
    fun `exceptions count as trouble, slow empty answers too`() =
        runTest {
            val gate = gate(breakAfter = 3)
            assertTrue(gate.run<String> { error("boom") } is QobuzRequestGate.Outcome.Trouble)
            assertTrue(
                gate.run<String> {
                    delay(12_000)
                    null
                } is QobuzRequestGate.Outcome.Trouble,
            )
            gate.reportTrouble()
            assertTrue(gate.isOpen)
        }
}
