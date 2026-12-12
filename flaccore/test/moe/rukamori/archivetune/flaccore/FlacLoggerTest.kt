package moe.rukamori.archivetune.flaccore

import org.junit.Assert.assertEquals
import org.junit.Test

class FlacLoggerTest {

    @Test
    fun testLoggerMethods() {
        val logger = FlacLogger("TestTag")
        logger.d("Debug message")
        logger.i("Info message")
        logger.w("Warning message")
        logger.e("Error message")
    }

    @Test
    fun pluggableSinkReceivesTaggedMessages() {
        val received = mutableListOf<String>()
        FlacLogger.sink = FlacLogger.Sink { level, tag, message -> received += "$level|$tag|$message" }
        try {
            FlacLogger("Tag").w("hello")
        } finally {
            FlacLogger.sink = null
        }
        assertEquals(listOf("WARNING|Tag|hello"), received)
    }
}
