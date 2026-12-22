/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.app.init

import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Mostra a tela de erro do app na primeira falha. Quando isso não resolve (falha de novo logo depois, ou enquanto a
 * primeira ainda é tratada), quem decide é o handler do sistema, que registra a falha e encerra o processo.
 */
internal class CrashHandler(
    private val previous: Thread.UncaughtExceptionHandler?,
    private val lastCrash: LastCrash,
    private val now: () -> Long = System::currentTimeMillis,
    private val showCrash: (Throwable) -> Unit,
    private val killProcess: () -> Unit,
) : Thread.UncaughtExceptionHandler {

    interface LastCrash {
        fun read(): Long?
        fun write(timeMs: Long)
    }

    private val handling = AtomicBoolean(false)

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        if (!handling.compareAndSet(false, true)) return delegate(thread, throwable)

        val time = now()
        val sinceLast = runCatching { lastCrash.read() }.getOrNull()?.let { time - it }
        runCatching { lastCrash.write(time) }
        if (sinceLast != null && sinceLast in 0 until CRASH_LOOP_MS) return delegate(thread, throwable)

        try {
            // o handler do sistema, que faria este registro, não roda neste caminho
            runCatching { Log.e("AndroidRuntime", "FATAL EXCEPTION: ${thread.name}", throwable) }
            showCrash(throwable)
        } catch (_: Throwable) {
            return delegate(thread, throwable)
        }
        killProcess()
    }

    private fun delegate(thread: Thread, throwable: Throwable) {
        if (previous != null) previous.uncaughtException(thread, throwable) else killProcess()
    }

    companion object {
        const val CRASH_LOOP_MS = 3_000L

        /** [locate] só roda numa falha: achar a pasta já lê o disco, e isto é criado na abertura do app. */
        fun fileStore(locate: () -> File) = object : LastCrash {
            private val file by lazy(locate)

            override fun read(): Long? = file.takeIf(File::exists)?.readText()?.trim()?.toLongOrNull()
            override fun write(timeMs: Long) = file.writeText(timeMs.toString())
        }
    }
}
