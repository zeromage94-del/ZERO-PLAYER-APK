/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.downloads

import androidx.compose.runtime.Immutable
import androidx.work.WorkInfo

@Immutable
data class QobuzQueueUiModel(
    /** Tracks waiting or downloading. */
    val count: Int,
    /** Progress of the tracks being downloaded now; null while none has reported its size. */
    val progress: Float?,
    val speedBytesPerSecond: Long,
) {
    companion object {
        val Empty = QobuzQueueUiModel(count = 0, progress = null, speedBytesPerSecond = 0L)
    }
}

internal fun qobuzQueueOf(infos: List<WorkInfo>): QobuzQueueUiModel {
    val unfinished = infos.filterNot { it.state.isFinished }
    val transfers =
        unfinished
            .filter { it.state == WorkInfo.State.RUNNING }
            .map { it.progress }
            .filter { it.getLong("total", -1L) > 0L }
    return QobuzQueueUiModel(
        count = unfinished.size,
        progress =
            if (transfers.isEmpty()) {
                null
            } else {
                val done = transfers.sumOf { it.getLong("done", 0L) }
                (done.toFloat() / transfers.sumOf { it.getLong("total", 0L) }).coerceIn(0f, 1f)
            },
        speedBytesPerSecond = transfers.sumOf { it.getLong("speed", 0L) },
    )
}
