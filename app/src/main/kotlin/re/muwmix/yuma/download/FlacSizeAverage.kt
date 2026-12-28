package re.muwmix.yuma.download

import android.content.Context
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.firstOrNull
import re.muwmix.yuma.constants.FlacQuality

private const val MIN_FILES = 10
private const val MIN_SECONDS = 30

/**
 * Bytes por segundo dos FLACs que a pessoa já tem. "Hi-Res" e "Máxima" são o teto pedido, e a maior parte do
 * catálogo só existe em 16 bits: a média real fica bem abaixo do tamanho de um arquivo de 24 bits.
 *
 * Nulo com menos de [MIN_FILES] arquivos, ou quando nenhum tem mais de 16 bits e a qualidade pedida é maior
 * (foram baixados em qualidade de CD e não dizem nada sobre ela).
 */
internal fun averageFlacBytesPerSecond(
    items: List<QobuzDownloadedItem>,
    quality: FlacQuality,
): Long? {
    val flacs = items.filter { it.codec.equals("flac", ignoreCase = true) && it.sizeBytes > 0L && it.durationSec >= MIN_SECONDS }
    val samples =
        if (quality == FlacQuality.CD) {
            flacs.filter { (it.bitsPerSample ?: 0) <= 16 }
        } else {
            flacs.takeIf { all -> all.any { (it.bitsPerSample ?: 0) > 16 } }.orEmpty()
        }
    if (samples.size < MIN_FILES) return null
    return samples.sumOf { it.sizeBytes } / samples.sumOf { it.durationSec.toLong() }
}

/** [averageFlacBytesPerSecond] da biblioteca deste aparelho. */
internal suspend fun loadFlacBytesPerSecond(
    context: Context,
    quality: FlacQuality,
): Long? {
    val library =
        EntryPointAccessors
            .fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
            .qobuzDownloadLibrary()
    return averageFlacBytesPerSecond(library.observe().firstOrNull().orEmpty(), quality)
}
