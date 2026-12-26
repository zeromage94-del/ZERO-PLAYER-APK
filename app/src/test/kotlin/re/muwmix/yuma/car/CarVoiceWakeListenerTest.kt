package re.muwmix.yuma.car

import android.content.Context
import android.os.Handler
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarVoiceWakeListenerTest {
    private class FakeMainHandler {
        data class Entry(val runnable: Runnable, val delayMs: Long)

        val queue = ArrayList<Entry>()
        val scheduledDelays = ArrayList<Long>()

        val handler: Handler = mockk(relaxed = true) {
            every { post(any()) } answers {
                val r = firstArg<Runnable>()
                queue.add(Entry(r, 0L))
                true
            }
            every { postDelayed(any(), any<Long>()) } answers {
                val r = firstArg<Runnable>()
                val delay = secondArg<Long>()
                queue.add(Entry(r, delay))
                scheduledDelays.add(delay)
                true
            }
            every { removeCallbacks(any<Runnable>()) } answers {
                val r = firstArg<Runnable>()
                queue.removeAll { it.runnable === r }
            }
        }

        fun runNext(): Boolean {
            if (queue.isEmpty()) return false
            val entry = queue.removeAt(0)
            entry.runnable.run()
            return true
        }

        fun drainAll() {
            while (queue.isNotEmpty()) {
                runNext()
            }
        }
    }

    @Test
    fun `stop and pauseForExternalVoice cancel pending recreate runnable without stacking recognizers`() {
        val fakeHandler = FakeMainHandler()
        val context = mockk<Context>(relaxed = true)
        var createdCount = 0
        var lastListener: RecognitionListener? = null

        val wakeListener = CarVoiceWakeListener(
            context = context,
            wakeWordProvider = { "Sentra" },
            onStateChange = { _, _ -> },
            onWakeWordOnlyDetected = {},
            onCommandDetected = { _, _ -> },
            onUnavailable = {},
            mainHandler = fakeHandler.handler,
            isMainThread = { true },
            onDeviceAvailable = { false },
            standardAvailable = { true },
            standardFactory = {
                createdCount++
                mockk<SpeechRecognizer>(relaxed = true) {
                    every { setRecognitionListener(any()) } answers {
                        lastListener = firstArg()
                    }
                }
            },
            intentFactory = { mockk(relaxed = true) },
        )

        assertTrue(wakeListener.start())
        fakeHandler.runNext()
        assertEquals(1, createdCount)

        // Um erro agenda recreateRunnable com delay.
        lastListener!!.onError(SpeechRecognizer.ERROR_SERVER)
        assertEquals(1, fakeHandler.queue.size)

        // pauseForExternalVoice deve cancelar o recreateRunnable pendente.
        wakeListener.pauseForExternalVoice()
        assertTrue("Pending recreate runnable should be removed on pause", fakeHandler.queue.isEmpty())
        fakeHandler.drainAll()
        assertEquals(1, createdCount)

        // resumeAfterExternalVoice agenda recreate; stop() antes de disparar deve cancelá-lo.
        wakeListener.resumeAfterExternalVoice(delayMs = 700L)
        assertEquals(1, fakeHandler.queue.size)
        wakeListener.stop()
        assertTrue("Pending recreate runnable should be removed on stop", fakeHandler.queue.isEmpty())
        fakeHandler.drainAll()
        assertEquals(1, createdCount)
    }

    @Test
    fun `stops with exponential backoff and invokes onUnavailable after consecutive standard errors`() {
        val fakeHandler = FakeMainHandler()
        val context = mockk<Context>(relaxed = true)
        var unavailableCalls = 0
        var lastListener: RecognitionListener? = null

        val wakeListener = CarVoiceWakeListener(
            context = context,
            wakeWordProvider = { "Sentra" },
            onStateChange = { _, _ -> },
            onWakeWordOnlyDetected = {},
            onCommandDetected = { _, _ -> },
            onUnavailable = { unavailableCalls++ },
            mainHandler = fakeHandler.handler,
            isMainThread = { true },
            onDeviceAvailable = { false },
            standardAvailable = { true },
            standardFactory = {
                mockk<SpeechRecognizer>(relaxed = true) {
                    every { setRecognitionListener(any()) } answers {
                        lastListener = firstArg()
                    }
                }
            },
            intentFactory = { mockk(relaxed = true) },
        )

        assertTrue(wakeListener.start())
        fakeHandler.runNext()

        repeat(CarVoiceWakeListener.MAX_CONSECUTIVE_ERRORS - 1) {
            lastListener!!.onError(SpeechRecognizer.ERROR_SERVER)
            assertEquals(0, unavailableCalls)
            assertTrue(fakeHandler.runNext())
        }

        // O último erro consecutivo estoura o limite, para a escuta e dispara onUnavailable.
        lastListener!!.onError(SpeechRecognizer.ERROR_SERVER)
        assertEquals(1, unavailableCalls)
        assertTrue("No further restarts should be scheduled after hitting error cap", fakeHandler.queue.isEmpty())
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L),
            fakeHandler.scheduledDelays,
        )
    }

    @Test
    fun `onReadyForSpeech resets consecutive error counter`() {
        val fakeHandler = FakeMainHandler()
        val context = mockk<Context>(relaxed = true)
        var unavailableCalls = 0
        var lastListener: RecognitionListener? = null

        val wakeListener = CarVoiceWakeListener(
            context = context,
            wakeWordProvider = { "Sentra" },
            onStateChange = { _, _ -> },
            onWakeWordOnlyDetected = {},
            onCommandDetected = { _, _ -> },
            onUnavailable = { unavailableCalls++ },
            mainHandler = fakeHandler.handler,
            isMainThread = { true },
            onDeviceAvailable = { false },
            standardAvailable = { true },
            standardFactory = {
                mockk<SpeechRecognizer>(relaxed = true) {
                    every { setRecognitionListener(any()) } answers {
                        lastListener = firstArg()
                    }
                }
            },
            intentFactory = { mockk(relaxed = true) },
        )

        assertTrue(wakeListener.start())
        fakeHandler.runNext()

        repeat(CarVoiceWakeListener.MAX_CONSECUTIVE_ERRORS - 1) {
            lastListener!!.onError(SpeechRecognizer.ERROR_NETWORK)
            fakeHandler.runNext()
        }
        // Recuperou com sucesso -> contador deve zerar.
        lastListener!!.onReadyForSpeech(null)

        repeat(CarVoiceWakeListener.MAX_CONSECUTIVE_ERRORS - 1) {
            lastListener!!.onError(SpeechRecognizer.ERROR_NETWORK)
            fakeHandler.runNext()
        }
        assertEquals(0, unavailableCalls)
    }
}
