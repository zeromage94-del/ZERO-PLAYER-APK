package moe.rukamori.archivetune.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlacFailureReasonTest {
    @Test
    fun allFailureReasonsHaveNonBlankUserMessages() {
        val reasons = FlacDownloader.FlacFailureReason.entries
        assertTrue(reasons.size >= 8)
        for (reason in reasons) {
            assertTrue("Expected non-blank message for $reason", reason.userMessage.isNotBlank())
        }
        assertEquals("failureReason", FlacDownloader.OUT_FAILURE_REASON)
    }
}
