/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.app.init

import org.junit.Assert.assertEquals
import org.junit.Test

class CrashHandlerTest {
    private val events = mutableListOf<String>()
    private var stored: Long? = null
    private var time = 100_000L
    private val lastCrash = object : CrashHandler.LastCrash {
        override fun read(): Long? = stored
        override fun write(timeMs: Long) {
            stored = timeMs
        }
    }

    private fun handler(
        previous: Boolean = true,
        store: CrashHandler.LastCrash = lastCrash,
        showCrash: (Throwable) -> Unit = { events += "show" },
    ) = CrashHandler(
        previous = if (previous) Thread.UncaughtExceptionHandler { _, _ -> events += "previous" } else null,
        lastCrash = store,
        now = { time },
        showCrash = showCrash,
        killProcess = { events += "kill" },
    )

    private fun CrashHandler.crash() = uncaughtException(Thread.currentThread(), IllegalStateException("boom"))

    @Test
    fun `a crash opens the report screen and ends the process`() {
        handler().crash()
        assertEquals(listOf("show", "kill"), events)
        assertEquals(time, stored)
    }

    @Test
    fun `a second crash within three seconds goes to the system handler`() {
        stored = time - CrashHandler.CRASH_LOOP_MS + 1
        handler().crash()
        assertEquals(listOf("previous"), events)
    }

    @Test
    fun `an older crash is not a loop`() {
        stored = time - CrashHandler.CRASH_LOOP_MS
        handler().crash()
        assertEquals(listOf("show", "kill"), events)
    }

    @Test
    fun `a crash while handling one is not handled again`() {
        lateinit var handler: CrashHandler
        handler = handler(showCrash = {
            events += "show"
            handler.crash()
        })
        handler.crash()
        assertEquals(listOf("show", "previous", "kill"), events)
    }

    @Test
    fun `when the report screen fails the system handler takes over`() {
        handler(showCrash = { error("no activity") }).crash()
        assertEquals(listOf("previous"), events)
        events.clear()
        stored = null
        handler(previous = false, showCrash = { error("no activity") }).crash()
        assertEquals(listOf("kill"), events)
    }

    @Test
    fun `an unreadable record does not stop the report`() {
        val broken = object : CrashHandler.LastCrash {
            override fun read(): Long? = error("disk")
            override fun write(timeMs: Long) = error("disk")
        }
        handler(store = broken).crash()
        assertEquals(listOf("show", "kill"), events)
    }
}
