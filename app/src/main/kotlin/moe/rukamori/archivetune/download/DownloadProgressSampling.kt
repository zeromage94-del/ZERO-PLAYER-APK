/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val MIN_PERCENT_STEP = 1f
private const val MIN_BYTES_STEP = 256L * 1024L

/**
 * true quando vale avisar as telas: uma música entrou ou saiu, ou alguma andou pelo menos 1%. Sem o tamanho total
 * não existe percentual, e valem os bytes.
 */
internal fun isVisibleProgress(
    previous: Map<String, Download>,
    current: Map<String, Download>,
): Boolean =
    previous.keys != current.keys ||
        current.any { (id, download) ->
            val before = previous.getValue(id)
            if (download.percentDownloaded >= 0f && before.percentDownloaded >= 0f) {
                abs(download.percentDownloaded - before.percentDownloaded) >= MIN_PERCENT_STEP
            } else {
                download.percentDownloaded >= 0f || abs(download.bytesDownloaded - before.bytesDownloaded) >= MIN_BYTES_STEP
            }
        }

/** [states] com os bytes e o percentual mais recentes das músicas que estão baixando. */
internal fun withLiveProgress(
    states: Map<String, Download>,
    running: Map<String, Download>,
): Map<String, Download> {
    val live = running.filterKeys { states[it]?.state == Download.STATE_DOWNLOADING }
    return if (live.isEmpty()) states else states + live
}

/** Grava no máximo uma vez a cada [intervalMs], sempre com o estado mais recente; pedidos no meio viram um só. */
internal class CoalescedSaver<T>(
    scope: CoroutineScope,
    private val intervalMs: Long,
    private val save: suspend (T) -> Unit,
) {
    private val requests = Channel<T>(Channel.CONFLATED)

    init {
        scope.launch {
            for (request in requests) {
                delay(intervalMs)
                save(requests.tryReceive().getOrNull() ?: request)
            }
        }
    }

    fun request(target: T) {
        requests.trySend(target)
    }
}
