/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.downloads

import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.FlacQueueState
import re.muwmix.yuma.download.FlacQueueTrackSpec
import androidx.compose.runtime.Immutable
import androidx.work.WorkInfo

/** Faixa individual na fila FLAC (baixando, enfileirada ou pausada). */
@Immutable
data class QobuzQueuedTrack(
    val songId: String,
    val title: String,
    val artist: String,
    val isRunning: Boolean,
    val isPaused: Boolean = false,
    val isRetrying: Boolean = false,
    val doneBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSecond: Long = 0L,
    /** Formato pedido ao Qobuz (5 = MP3); nulo quando a fila não guardou. */
    val formatId: Int? = null,
) {
    val progress: Float?
        get() = if (totalBytes > 0L) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null

    val estimatedRemainingSeconds: Long?
        get() =
            if (isRunning && totalBytes > doneBytes && speedBytesPerSecond > 0L) {
                ((totalBytes - doneBytes) / speedBytesPerSecond).coerceAtLeast(1L)
            } else {
                null
            }
}

/** Faixa do Qobuz que falhou, com o motivo guardado pelo worker. */
@Immutable
data class QobuzFailedItem(
    val songId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    /** null = falha gravada por uma versão que não guardava o motivo. */
    val reason: FlacDownloader.FlacFailureReason?,
    /** Código de erro HTTP devolvido pelo servidor, quando houve. */
    val httpCode: Int?,
)

@Immutable
data class QobuzQueueUiModel(
    /** Tracks waiting, downloading, or paused. */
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
    /** Lista detalhada da fila FLAC (em andamento + próximas + pausadas). */
    val items: List<QobuzQueuedTrack> = emptyList(),
    /** true quando a fila FLAC está pausada pelo usuário. */
    val isPaused: Boolean = false,
    /** Estimativa de segundos restantes das transferências ativas, quando conhecida. */
    val estimatedRemainingSeconds: Long? = null,
) {
    companion object {
        val Empty = QobuzQueueUiModel(count = 0, progress = null, speedBytesPerSecond = 0L)
    }
}

internal fun qobuzQueueOf(
    infos: List<WorkInfo>,
    pausedSpecs: List<FlacQueueTrackSpec> = emptyList(),
    dismissedFailedIds: Set<String> = emptySet(),
): QobuzQueueUiModel {
    val unfinished = infos.filterNot { it.state.isFinished }
    val transfers =
        unfinished
            .filter { it.state == WorkInfo.State.RUNNING }
            .map { it.progress }
            .filter { it.getLong("total", -1L) > 0L }
    val retryingCount = unfinished.count { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount > 0 }
    val waitingCount = unfinished.count { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 0 }

    val activeTracks =
        unfinished
            .mapNotNull { info ->
                val songId = info.songIdOrNull() ?: return@mapNotNull null
                val spec = FlacQueueState.specFor(songId)
                val title = info.progress.getString("title")?.takeIf(String::isNotBlank) ?: spec?.title ?: songId
                val artist = info.progress.getString("artist")?.takeIf(String::isNotBlank) ?: spec?.artist.orEmpty()
                val isRunning = info.state == WorkInfo.State.RUNNING
                QobuzQueuedTrack(
                    songId = songId,
                    title = title,
                    artist = artist,
                    isRunning = isRunning,
                    isPaused = false,
                    isRetrying = info.state == WorkInfo.State.ENQUEUED && info.runAttemptCount > 0,
                    doneBytes = if (isRunning) info.progress.getLong("done", 0L) else 0L,
                    totalBytes = if (isRunning) info.progress.getLong("total", -1L) else -1L,
                    speedBytesPerSecond = if (isRunning) info.progress.getLong("speed", 0L) else 0L,
                    formatId = spec?.formatId,
                )
            }
            .sortedWith(compareByDescending<QobuzQueuedTrack> { it.isRunning }.thenBy { it.title.lowercase() })

    val activeIds = activeTracks.mapTo(HashSet(activeTracks.size)) { it.songId }
    val pausedTracks =
        pausedSpecs
            .filter { it.songId !in activeIds }
            .map { spec ->
                QobuzQueuedTrack(
                    songId = spec.songId,
                    title = spec.title,
                    artist = spec.artist,
                    isRunning = false,
                    isPaused = true,
                    formatId = spec.formatId,
                )
            }
    val allQueuedItems = activeTracks + pausedTracks
    val totalCount = unfinished.size + pausedTracks.size
    val totalSpeed = transfers.sumOf { it.getLong("speed", 0L) }
    val totalDone = transfers.sumOf { it.getLong("done", 0L) }
    val totalBytes = transfers.sumOf { it.getLong("total", 0L) }
    val etaSec =
        if (totalBytes > totalDone && totalSpeed > 0L) {
            ((totalBytes - totalDone) / totalSpeed).coerceAtLeast(1L)
        } else {
            null
        }

    // Último sucesso FLAC (não fallback) e último sucesso qualquer por faixa, para descartar
    // falhas/fallbacks históricos já superados por um download ou upgrade mais recente.
    val latestFlacSuccessAt = HashMap<String, Long>()
    val latestAnySuccessAt = HashMap<String, Long>()
    for (info in infos) {
        if (info.state != WorkInfo.State.SUCCEEDED) continue
        val songId = info.songIdOrNull() ?: continue
        val finishedAt = info.finishedAtMsOrNull() ?: Long.MAX_VALUE
        latestAnySuccessAt[songId] = maxOf(latestAnySuccessAt[songId] ?: Long.MIN_VALUE, finishedAt)
        if (!info.isFallbackSuccess()) {
            latestFlacSuccessAt[songId] = maxOf(latestFlacSuccessAt[songId] ?: Long.MIN_VALUE, finishedAt)
        }
    }

    val unresolvedFailedInfos =
        infos.filter { info ->
            if (info.state != WorkInfo.State.FAILED) return@filter false
            val songId = info.songIdOrNull()
            if (songId != null) {
                if (songId in dismissedFailedIds || songId in activeIds) return@filter false
                val failedAt = info.finishedAtMsOrNull() ?: 0L
                val succeededAt = latestAnySuccessAt[songId]
                if (succeededAt != null && succeededAt > failedAt) return@filter false
            }
            true
        }
    val failedItems = failedItemsOf(unresolvedFailedInfos)
    val failedCount = unresolvedFailedInfos.map { it.songIdOrNull() ?: it.id.toString() }.toSet().size

    val batchStartedAt = currentBatchStartedAtMs(infos, unfinished, unresolvedFailedInfos)
    val fallbackCount =
        if (unfinished.isEmpty() && unresolvedFailedInfos.isEmpty()) {
            0
        } else {
            infos
                .asSequence()
                .filter { it.isFallbackSuccess() }
                .filter { info ->
                    val songId = info.songIdOrNull() ?: info.outputData.getString(FlacDownloader.OUT_FALLBACK_ID)
                    if (songId != null && songId in activeIds) return@filter false
                    val finishedAt = info.finishedAtMsOrNull()
                    if (songId != null) {
                        val flacSuccessAt = latestFlacSuccessAt[songId]
                        if (flacSuccessAt != null && (finishedAt == null || flacSuccessAt >= finishedAt)) {
                            return@filter false
                        }
                    }
                    if (batchStartedAt != null) {
                        finishedAt != null && finishedAt >= batchStartedAt
                    } else {
                        true
                    }
                }
                .map { it.songIdOrNull() ?: it.outputData.getString(FlacDownloader.OUT_FALLBACK_ID) ?: it.id.toString() }
                .toSet()
                .size
        }

    return QobuzQueueUiModel(
        count = totalCount,
        progress =
            if (transfers.isEmpty() || totalBytes <= 0L) {
                null
            } else {
                (totalDone.toFloat() / totalBytes).coerceIn(0f, 1f)
            },
        speedBytesPerSecond = totalSpeed,
        failedCount = failedCount,
        failedItems = failedItems,
        batchItems = infos.mapNotNull { it.toBatchItem() },
        retryingCount = retryingCount,
        waitingCount = waitingCount,
        fallbackCount = fallbackCount,
        items = allQueuedItems,
        isPaused = unfinished.isEmpty() && pausedTracks.isNotEmpty(),
        estimatedRemainingSeconds = etaSec,
    )
}

/**
 * Início do lote ativo (ou do lote da última falha não resolvida), usando a mesma lógica de intervalos
 * sobrepostos de [currentDownloadBatch]. Retorna null quando os trabalhos ativos não trazem tag `queued:`.
 */
private fun currentBatchStartedAtMs(
    infos: List<WorkInfo>,
    unfinished: List<WorkInfo>,
    unresolvedFailed: List<WorkInfo>,
): Long? {
    var startedAt =
        unfinished.mapNotNull { it.queuedAtMsOrNull() }.minOrNull()
            ?: unresolvedFailed.mapNotNull { it.finishedAtMsOrNull() }.maxOrNull()
            ?: return null
    val finishedSpans =
        infos
            .asSequence()
            .filter { it.state.isFinished && it.state != WorkInfo.State.CANCELLED }
            .mapNotNull { info ->
                val queuedAt = info.queuedAtMsOrNull() ?: return@mapNotNull null
                val finishedAt = info.finishedAtMsOrNull() ?: return@mapNotNull null
                queuedAt to finishedAt
            }
            .sortedByDescending { it.second }
    for ((queuedAt, finishedAt) in finishedSpans) {
        if (finishedAt < startedAt) break
        startedAt = minOf(startedAt, queuedAt)
    }
    return startedAt
}

private fun WorkInfo.songIdOrNull(): String? =
    tags
        .firstOrNull { it.startsWith(FlacDownloader.SONG_TAG_PREFIX) }
        ?.removePrefix(FlacDownloader.SONG_TAG_PREFIX)
        ?: progress.getString("songId")
        ?: outputData.getString("songId")

private fun WorkInfo.queuedAtMsOrNull(): Long? =
    tags.firstNotNullOfOrNull { tag ->
        if (tag.startsWith(FlacDownloader.QUEUED_TAG_PREFIX)) {
            tag.removePrefix(FlacDownloader.QUEUED_TAG_PREFIX).toLongOrNull()
        } else {
            null
        }
    }

private fun WorkInfo.finishedAtMsOrNull(): Long? =
    outputData.getLong(FlacDownloader.OUT_FINISHED_AT, 0L).takeIf { it > 0L }

private fun WorkInfo.isFallbackSuccess(): Boolean =
    state == WorkInfo.State.SUCCEEDED &&
        outputData.getString(FlacDownloader.OUT_FALLBACK_SOURCE) != null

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
                album = out.getString("album").orEmpty(),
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
