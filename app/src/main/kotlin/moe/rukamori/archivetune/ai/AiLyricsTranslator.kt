/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber

class AiLyricsTranslator {
    suspend fun translate(
        config: AiServiceConfig,
        lyrics: String,
        targetLanguage: String,
    ): String {
        val document = AiLyricsDocumentParser.parse(lyrics)
        if (document.segments.isEmpty()) return lyrics
        val translated = mutableMapOf<Int, String>()
        val batches = document.segments.chunkedByBudget()
        // Lotes pequenos respondem rápido no modelo grátis; até [ParallelBatches] de cada vez.
        val results =
            coroutineScope {
                val permits = Semaphore(ParallelBatches)
                batches.map { batch ->
                    async {
                        permits.withPermit {
                            runCatching {
                                AiTextService.translateLines(
                                    config = config,
                                    targetLanguage = normalizeTargetLanguage(targetLanguage),
                                    lines = batch.associate { it.id to it.text },
                                    formatName = document.formatName,
                                )
                            }.onFailure { error ->
                                if (error is CancellationException) throw error
                                Timber.tag(LogTag).w(error, "AI lyrics batch failed (%d lines)", batch.size)
                            }
                        }
                    }
                }.awaitAll()
            }
        // Chave recusada ou nenhum lote traduzido: falha de verdade (o chamador decide o fallback).
        results.firstNotNullOfOrNull { result ->
            (result.exceptionOrNull() as? AiServiceException)?.takeIf { it.isKeyRejected }
        }?.let { throw it }
        if (results.none { it.isSuccess }) throw results.first().exceptionOrNull() ?: AiServiceException("AI translation failed")
        batches.zip(results).forEach { (batch, result) ->
            val batchTranslations = result.getOrNull().orEmpty()
            // Merge parcial por ID: linha que a IA não devolveu (ou lote que falhou) mantém o texto original.
            batch.forEach { segment ->
                translated[segment.id] = batchTranslations[segment.id] ?: segment.text
            }
        }
        return document.rebuild(translated, targetLanguage)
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

    private companion object {
        const val MaxItemsPerBatch = 20
        const val MaxCharsPerBatch = 1500
        const val ParallelBatches = 2
        const val LogTag = "AiLyricsTranslator"
    }
}
