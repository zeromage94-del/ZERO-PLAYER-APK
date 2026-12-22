/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

class AiLyricsTranslator {
    /**
     * Traduz as linhas de [document] em lotes paralelos e chama [onProgress] com tudo o que já chegou
     * a cada lote. Depois de [TotalTimeoutMs] devolve só o que chegou: a linha que falta não está no mapa.
     * Falha se nada chegou ou se a chave foi recusada.
     */
    suspend fun translate(
        config: AiServiceConfig,
        document: AiLyricsDocument,
        targetLanguage: String,
        onProgress: suspend (Map<Int, String>) -> Unit = {},
    ): Map<Int, String> {
        if (document.segments.isEmpty()) return emptyMap()
        // Refrão repetido é traduzido uma vez só: menos texto para a IA e a mesma frase em todas as repetições.
        val idsByText = document.segments.groupBy({ it.text }, { it.id })
        val batches = document.segments.distinctBy { it.text }.chunkedByBudget()
        val translated = LinkedHashMap<Int, String>()
        var firstFailure: Exception? = null
        val lock = Mutex()
        val permits = Semaphore(ParallelBatches)
        withTimeoutOrNull(TotalTimeoutMs) {
            batches.forEach { batch ->
                launch {
                    permits.withPermit {
                        try {
                            val lines =
                                AiTextService.translateLines(
                                    config = config,
                                    targetLanguage = normalizeTargetLanguage(targetLanguage),
                                    lines = batch.associate { it.id to it.text },
                                    formatName = document.formatName,
                                )
                            lock.withLock {
                                batch.forEach { segment ->
                                    val text = lines[segment.id] ?: return@forEach
                                    idsByText.getValue(segment.text).forEach { id -> translated[id] = text }
                                }
                                onProgress(translated.toMap())
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // Chave recusada: os outros lotes falhariam igual.
                            if ((e as? AiServiceException)?.isKeyRejected == true) throw e
                            Timber.tag(LogTag).w(e, "AI lyrics batch failed (%d lines)", batch.size)
                            lock.withLock { if (firstFailure == null) firstFailure = e }
                        }
                    }
                }
            }
        }
        if (translated.isEmpty()) {
            throw firstFailure ?: AiServiceException(AiTextService.TimeoutMessage, status = 408)
        }
        return translated
    }

    private fun List<AiLyricsSegment>.chunkedByBudget(): List<List<AiLyricsSegment>> {
        val chunks = ArrayList<List<AiLyricsSegment>>()
        val current = ArrayList<AiLyricsSegment>()
        var currentChars = 0
        forEach { segment ->
            val nextSize = currentChars + segment.text.length
            if (current.isNotEmpty() && (current.size >= MaxItemsPerBatch || nextSize > MaxCharsPerBatch)) {
                chunks.add(current.toList())
                current.clear()
                currentChars = 0
            }
            current.add(segment)
            currentChars += segment.text.length
        }
        if (current.isNotEmpty()) chunks.add(current.toList())
        return chunks
    }

    private fun normalizeTargetLanguage(language: String): String =
        language
            .ifBlank { "ENGLISH" }
            .replace('_', ' ')
            .lowercase()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    internal companion object {
        /** Espera máxima pela IA na letra inteira. */
        const val TotalTimeoutMs = 15_000L
        private const val MaxItemsPerBatch = 25
        private const val MaxCharsPerBatch = 1800
        private const val ParallelBatches = 4
        private const val LogTag = "AiLyricsTranslator"
    }
}
