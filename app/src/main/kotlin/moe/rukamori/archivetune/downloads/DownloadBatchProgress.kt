/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.downloads

import androidx.compose.runtime.Immutable

/** A download seen as a span of time: from when it was queued until it finished, or null while it has not. */
data class DownloadBatchItem(
    val queuedAtMs: Long,
    val finishedAtMs: Long?,
    val failed: Boolean = false,
    /** From 0 to 1, for the ones that have not finished. */
    val progress: Float = 0f,
)

@Immutable
data class DownloadBatchProgress(
    val completed: Int,
    val total: Int,
    val failed: Int,
    val fraction: Float,
)

/**
 * The batch being downloaded now: what has not finished, plus every download that finished after the
 * batch started. The spans are followed backwards while they overlap, so downloads of earlier batches
 * stay out. With nothing left to do, the batch is the one of the last failure; without failures there
 * is none.
 */
internal fun currentDownloadBatch(items: List<DownloadBatchItem>): DownloadBatchProgress? {
    val (waiting, finished) = items.partition { it.finishedAtMs == null }
    var startedAt =
        waiting.minOfOrNull { it.queuedAtMs }
            ?: finished.filter { it.failed }.maxOfOrNull { it.finishedAtMs ?: 0L }
            ?: return null
    var completed = 0
    var failed = 0
    for (item in finished.sortedByDescending { it.finishedAtMs }) {
        if ((item.finishedAtMs ?: 0L) < startedAt) break
        startedAt = minOf(startedAt, item.queuedAtMs)
        if (item.failed) failed++ else completed++
    }
    val total = waiting.size + completed + failed
    val done = completed + waiting.sumOf { it.progress.coerceIn(0f, 1f).toDouble() }
    return DownloadBatchProgress(
        completed = completed,
        total = total,
        failed = failed,
        fraction = (done / total).toFloat().coerceIn(0f, 1f),
    )
}
