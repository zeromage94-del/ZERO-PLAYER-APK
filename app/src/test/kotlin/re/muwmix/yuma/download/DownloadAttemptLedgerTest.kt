package re.muwmix.yuma.download

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Só falhas de verdade contam: uma interrupção do sistema não pode rebaixar nem desistir do FLAC. */
class DownloadAttemptLedgerTest {
    private val stored = HashMap<String, Any?>()
    private val editor =
        mockk<SharedPreferences.Editor>(relaxed = true) {
            every { putString(any(), any()) } answers {
                stored[firstArg()] = secondArg<String>()
                this@mockk
            }
            every { remove(any()) } answers {
                stored.remove(firstArg<String>())
                this@mockk
            }
        }
    private val prefs =
        mockk<SharedPreferences> {
            every { getString(any(), any()) } answers { stored[firstArg()] as String? ?: secondArg() }
            every { contains(any()) } answers { firstArg<String>() in stored }
            every { all } answers { HashMap(stored) }
            every { edit() } returns editor
        }
    private var now = 1_000L
    private val ledger = DownloadAttemptLedger(prefs) { now }

    @Test
    fun aWorkThatNeverFailedHasNoFailures() {
        assertEquals(DownloadAttemptLedger.Failures(0, 0), ledger.failuresOf("w1"))
    }

    @Test
    fun lookupProblemsDoNotCountAsFileServerFailures() {
        ledger.record("w1", inTransfer = false)
        ledger.record("w1", inTransfer = false)
        val after = ledger.record("w1", inTransfer = true)

        assertEquals(DownloadAttemptLedger.Failures(total = 3, transfer = 1), after)
        assertEquals(after, ledger.failuresOf("w1"))
        assertEquals("another download is not affected", DownloadAttemptLedger.Failures(), ledger.failuresOf("w2"))
    }

    @Test
    fun theCountSurvivesTheProcessAndEndsWithTheWork() {
        ledger.record("w1", inTransfer = true)
        assertEquals(1, DownloadAttemptLedger(prefs) { now }.failuresOf("w1").transfer)

        ledger.clear("w1")
        assertEquals(DownloadAttemptLedger.Failures(), ledger.failuresOf("w1"))
    }

    @Test
    fun oldRecordsOfCancelledWorksAreDropped() {
        repeat(250) { ledger.record("old$it", inTransfer = true) }
        now += 8L * 24L * 60L * 60L * 1000L
        ledger.record("new", inTransfer = true)

        assertEquals(setOf("new"), stored.keys)
    }

    @Test
    fun unreadableRecordsCountAsNoFailure() {
        stored["w1"] = "garbage"
        assertTrue(ledger.failuresOf("w1").total == 0)
    }
}
