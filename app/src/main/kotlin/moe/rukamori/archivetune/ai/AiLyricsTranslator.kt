/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

class AiLyricsTranslator {
    suspend fun translate(
        config: AiServiceConfig,
        lyrics: String,
        targetLanguage: String,
    ): String {
        val document = AiLyricsDocumentParser.parse(lyrics)
        if (document.segments.isEmpty()) return lyrics
        val translated = mutableMapOf<Int, String>()
        document.segments.chunkedByBudget().forEach { batch ->
            val batchTranslations =
                AiTextService.translateLines(
                    config = config,
                    targetLanguage = normalizeTargetLanguage(targetLanguage),
                    lines = batch.associate { it.id to it.text },
                    formatName = document.formatName,
                )
            // Merge parcial por ID: linha que a IA não devolveu mantém o texto original.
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
        const val MaxItemsPerBatch = 60
        const val MaxCharsPerBatch = 5000
    }
}
