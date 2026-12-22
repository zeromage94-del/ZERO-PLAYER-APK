package re.muwmix.yuma.lyrics.language

import java.io.File
import java.security.MessageDigest

/**
 * Cache local em disco para traduções de letras via IA. Só recebe traduções completas.
 * Evita chamadas repetidas à API e mantém traduções disponíveis offline.
 */
internal class AiLyricsDiskCache(
    private val cacheRoot: File,
    private val maxEntries: Int = 300,
) {
    private val dir: File get() = File(cacheRoot, "ai_lyrics_cache")

    fun cacheKey(lyrics: String, targetLanguage: String): String {
        val normLang = targetLanguage.trim().uppercase()
        val digest = MessageDigest.getInstance("SHA-256")
            // "v2": as entradas antigas podiam ter linhas sem tradução e não são mais lidas.
            .digest("v2\n$normLang\n$lyrics".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun get(lyrics: String, targetLanguage: String): String? {
        if (lyrics.isBlank()) return null
        val file = File(dir, "${cacheKey(lyrics, targetLanguage)}.txt")
        if (!file.isFile) return null
        return runCatching {
            val text = file.readText(Charsets.UTF_8)
            if (text.isBlank()) null else {
                file.setLastModified(System.currentTimeMillis())
                text
            }
        }.getOrNull()
    }

    fun put(lyrics: String, targetLanguage: String, translated: String) {
        if (lyrics.isBlank() || translated.isBlank()) return
        runCatching {
            dir.mkdirs()
            val key = cacheKey(lyrics, targetLanguage)
            val target = File(dir, "$key.txt")
            // Temp com nome único: duas traduções simultâneas da mesma letra não disputam o mesmo arquivo.
            val tmp = File.createTempFile("$key-", ".tmp", dir)
            try {
                tmp.writeText(translated, Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
            pruneIfNeeded()
        }
    }

    private fun pruneIfNeeded() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".txt") } ?: return
        if (files.size <= maxEntries) return
        files.sortedBy { it.lastModified() }
            .take(files.size - maxEntries)
            .forEach { it.delete() }
    }
}
