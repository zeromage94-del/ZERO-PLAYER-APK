/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Threads que cedem a CPU para a interface e o áudio enquanto baixam, gravam em disco e escrevem tags. */
internal fun backgroundThreadFactory(
    name: String,
    lowerPriority: () -> Unit = { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) },
): ThreadFactory {
    val count = AtomicInteger()
    return ThreadFactory { task ->
        Thread(
            {
                lowerPriority()
                task.run()
            },
            "$name-${count.incrementAndGet()}",
        )
    }
}

/** 4 faixas x até 4 segmentos de rede (Hi-Res), 3 gravações de tags e 1 de folga. */
private const val FLAC_DOWNLOAD_THREADS = 20

/** Cópia de bytes, capa e tags dos downloads FLAC/MP3. As threads ociosas terminam sozinhas. */
internal val FlacDownloadDispatcher: CoroutineDispatcher by lazy {
    ThreadPoolExecutor(
        FLAC_DOWNLOAD_THREADS,
        FLAC_DOWNLOAD_THREADS,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(),
        backgroundThreadFactory("flac-download"),
    ).apply { allowCoreThreadTimeOut(true) }
        .asCoroutineDispatcher()
}
