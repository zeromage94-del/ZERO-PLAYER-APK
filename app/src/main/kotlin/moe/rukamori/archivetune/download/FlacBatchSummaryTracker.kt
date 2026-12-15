package moe.rukamori.archivetune.download

import java.util.Locale

data class FlacBatchSummary(
    val flacCount: Int,
    val mp3Count: Int,
    val fallbackYoutubeCount: Int,
    val failedCount: Int,
    val totalBytes: Long,
) {
    val totalProcessed: Int
        get() = flacCount + mp3Count + fallbackYoutubeCount + failedCount
}

/**
 * Acumula resultados de um lote de downloads FLAC/MP3/fallback do [FlacDownloadWorker]
 * para emitir uma única notificação de resumo quando a fila terminar (somente para lotes >= 2 faixas).
 */
internal object FlacBatchSummaryTracker {
    private const val MIN_BATCH_SIZE_FOR_SUMMARY = 2

    private var flacCount: Int = 0
    private var mp3Count: Int = 0
    private var fallbackYoutubeCount: Int = 0
    private var failedCount: Int = 0
    private var totalBytes: Long = 0L

    @Synchronized
    fun recordFlac(bytes: Long) {
        flacCount++
        if (bytes > 0L) totalBytes += bytes
    }

    @Synchronized
    fun recordMp3(bytes: Long) {
        mp3Count++
        if (bytes > 0L) totalBytes += bytes
    }

    @Synchronized
    fun recordYoutubeFallback() {
        fallbackYoutubeCount++
    }

    @Synchronized
    fun recordFailure() {
        failedCount++
    }

    /**
     * Se não restar mais nenhum worker pendente na fila (`remainingQueued == 0`), consome e zera
     * os contadores. Devolve `null` se o lote ainda estiver em andamento ou tiver menos de 2 faixas.
     */
    @Synchronized
    fun consumeIfBatchFinished(remainingQueued: Int): FlacBatchSummary? {
        if (remainingQueued > 0) return null
        val snapshot =
            FlacBatchSummary(
                flacCount = flacCount,
                mp3Count = mp3Count,
                fallbackYoutubeCount = fallbackYoutubeCount,
                failedCount = failedCount,
                totalBytes = totalBytes,
            )
        flacCount = 0
        mp3Count = 0
        fallbackYoutubeCount = 0
        failedCount = 0
        totalBytes = 0L
        return snapshot.takeIf { it.totalProcessed >= MIN_BATCH_SIZE_FOR_SUMMARY }
    }

    @Synchronized
    fun resetForTest() {
        flacCount = 0
        mp3Count = 0
        fallbackYoutubeCount = 0
        failedCount = 0
        totalBytes = 0L
    }

    fun formatBytes(bytes: Long, locale: Locale = Locale.getDefault()): String =
        when {
            bytes >= 1_073_741_824L -> String.format(locale, "%.2f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format(locale, "%.1f MB", bytes / 1_048_576.0)
            bytes > 0L -> String.format(locale, "%.0f KB", bytes / 1024.0)
            else -> ""
        }

    fun formatLine(
        summary: FlacBatchSummary,
        flacLabel: (Int) -> String,
        mp3Label: (Int) -> String,
        fallbackLabel: (Int) -> String,
        failedLabel: (Int) -> String,
        locale: Locale = Locale.getDefault(),
    ): String =
        buildList {
            if (summary.flacCount > 0) add(flacLabel(summary.flacCount))
            if (summary.mp3Count > 0) add(mp3Label(summary.mp3Count))
            if (summary.fallbackYoutubeCount > 0) add(fallbackLabel(summary.fallbackYoutubeCount))
            if (summary.failedCount > 0) add(failedLabel(summary.failedCount))
            val sizeText = formatBytes(summary.totalBytes, locale)
            if (sizeText.isNotEmpty()) add(sizeText)
        }.joinToString(" · ")
}
