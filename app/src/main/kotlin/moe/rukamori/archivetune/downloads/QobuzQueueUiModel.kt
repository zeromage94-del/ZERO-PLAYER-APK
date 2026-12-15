/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.downloads

import moe.rukamori.archivetune.download.FlacDownloader
import androidx.compose.runtime.Immutable
import androidx.work.WorkInfo

/** Faixa do Qobuz que falhou, com o motivo guardado pelo worker. */
@Immutable
data class QobuzFailedItem(
    val songId: String,
    val title: String,
    val artist: String,
    /** null = falha gravada por uma versão que não guardava o motivo. */
    val reason: FlacDownloader.FlacFailureReason?,
    /** Código de erro HTTP devolvido pelo servidor, quando houve. */
    val httpCode: Int?,
)

@Immutable
data class QobuzQueueUiModel(
    /** Tracks waiting or downloading. */
    val count: Int,
    /** Progress of the tracks being downloaded now; null while none has reported its size. */
    val progress: Float?,
    val speedBytesPerSecond: Long,
    /** Tracks that failed and can be tried again. */
    val failedCount: Int = 0,
    val failedItems: List<QobuzFailedItem> = emptyList(),
    val batchItems: List<DownloadBatchItem> = emptyList(),
    /** Faixas aguardando nova tentativa (backoff exponencial do WorkManager). */
    val retryingCount: Int = 0,
    /** Faixas enfileiradas aguardando restrição (ex.: Wi-Fi / carregador). */
    val waitingCount: Int = 0,
    /** Faixas redirecionadas automaticamente para o YouTube Music neste lote. */
    val fallbackCount: Int = 0,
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
    val retryingCount = unfinished.count { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount > 0 }
    val waitingCount = unfinished.count { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 0 }
    val fallbackCount =
        infos.count {
            it.state == WorkInfo.State.SUCCEEDED &&
                it.outputData.getString(FlacDownloader.OUT_FALLBACK_SOURCE) != null
        }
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
        failedCount = infos.count { it.state == WorkInfo.State.FAILED },
        failedItems = failedItemsOf(infos),
        batchItems = infos.mapNotNull { it.toBatchItem() },
        retryingCount = retryingCount,
        waitingCount = waitingCount,
        fallbackCount = fallbackCount,
    )
}

/** A falha mais recente primeiro. */
private fun failedItemsOf(infos: List<WorkInfo>): List<QobuzFailedItem> =
    infos
        .filter { it.state == WorkInfo.State.FAILED }
        .sortedByDescending { it.outputData.getLong(FlacDownloader.OUT_FINISHED_AT, 0L) }
        .mapNotNull { info ->
            val out = info.outputData
            QobuzFailedItem(
                songId = out.getString("songId") ?: return@mapNotNull null,
                title = out.getString("title") ?: return@mapNotNull null,
                artist = out.getString("artist").orEmpty(),
                reason =
                    FlacDownloader.FlacFailureReason.entries
                        .firstOrNull { it.name == out.getString(FlacDownloader.OUT_FAILURE_REASON) },
                httpCode = out.getInt(FlacDownloader.OUT_HTTP_CODE, 0).takeIf { it > 0 },
            )
        }.distinctBy { it.songId }

/** Null when cancelled, and for the ones queued by a version that did not write down the time. */
private fun WorkInfo.toBatchItem(): DownloadBatchItem? {
    if (state == WorkInfo.State.CANCELLED) return null
    if (outputData.getString(FlacDownloader.OUT_FALLBACK_SOURCE) != null) return null
    val queuedAt =
        tags.firstNotNullOfOrNull { tag ->
            if (tag.startsWith(FlacDownloader.QUEUED_TAG_PREFIX)) {
                tag.removePrefix(FlacDownloader.QUEUED_TAG_PREFIX).toLongOrNull()
            } else {
                null
            }
        }
    if (!state.isFinished) {
        val total = progress.getLong("total", -1L)
        return DownloadBatchItem(
            queuedAtMs = queuedAt ?: Long.MAX_VALUE,
            finishedAtMs = null,
            progress = if (total > 0L) progress.getLong("done", 0L).toFloat() / total else 0f,
        )
    }
    val finishedAt = outputData.getLong(FlacDownloader.OUT_FINISHED_AT, 0L).takeIf { it > 0L } ?: return null
    return DownloadBatchItem(
        queuedAtMs = queuedAt ?: return null,
        finishedAtMs = finishedAt,
        failed = state == WorkInfo.State.FAILED,
    )
}
