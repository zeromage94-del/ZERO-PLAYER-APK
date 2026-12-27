/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Textos grandes vindos da rede, cada um no próprio arquivo, com no máximo [maxFiles] guardados. Dentro dos
 * ajustes (DataStore) eles eram lidos em toda abertura e regravados a cada preferência salva.
 * As funções acessam o disco: chame fora da thread principal.
 */
internal class TextFileCache(
    private val directory: File,
    private val maxFiles: Int = 64,
) {
    fun read(name: String): String? =
        try {
            fileOf(name).takeIf(File::isFile)?.let { file ->
                file.setLastModified(System.currentTimeMillis())
                file.readText()
            }
        } catch (_: IOException) {
            null
        }

    /** Grava em outro arquivo e só então troca: um corte no meio nunca deixa metade do texto. */
    fun write(
        name: String,
        text: String,
    ): Boolean {
        val partial =
            try {
                directory.mkdirs()
                File.createTempFile("cache", PARTIAL_SUFFIX, directory)
            } catch (_: IOException) {
                return false
            }
        return try {
            partial.writeText(text)
            val target = fileOf(name)
            val saved = partial.renameTo(target) || (target.delete() && partial.renameTo(target))
            if (saved) deleteOldest()
            saved
        } catch (_: IOException) {
            false
        } finally {
            partial.delete()
        }
    }

    fun clear() {
        directory.listFiles()?.forEach { it.delete() }
    }

    private fun deleteOldest() {
        val saved = directory.listFiles { file -> !file.name.endsWith(PARTIAL_SUFFIX) }.orEmpty()
        if (saved.size > maxFiles) {
            saved.sortedByDescending(File::lastModified).drop(maxFiles).forEach { it.delete() }
        }
    }

    /** O nome pode ter qualquer caractere (ID de playlist, conta): no disco fica só o resumo dele. */
    private fun fileOf(name: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(name.toByteArray())
        return File(directory, digest.joinToString("") { "%02x".format(it) })
    }

    private companion object {
        const val PARTIAL_SUFFIX = ".tmp"
    }
}
