package moe.rukamori.archivetune.download

import java.io.File

data class LocalIntegrityReport(
    val scannedAudioCount: Int,
    val zeroByteFiles: List<File>,
    val corruptHeaderFiles: List<File>,
    val orphanPartFiles: List<File>,
) {
    val totalIssues: Int
        get() = zeroByteFiles.size + corruptHeaderFiles.size + orphanPartFiles.size
}

/**
 * Verificador de integridade da pasta local de downloads:
 * identifica arquivos de áudio vazios (0 bytes), cabeçalhos FLAC/WAV corrompidos
 * e arquivos temporários (.part/.tmp) órfãos, sem apagar músicas válidas.
 */
object LocalLibraryIntegrityChecker {
    private val audioExts = setOf("flac", "mp3", "m4a", "opus", "ogg", "wav")
    private val tempExts = setOf("part", "tmp", "crdownload")

    fun inspectDirectory(root: File): LocalIntegrityReport {
        if (!root.exists() || !root.isDirectory) {
            return LocalIntegrityReport(0, emptyList(), emptyList(), emptyList())
        }
        var scanned = 0
        val zeroByte = mutableListOf<File>()
        val corrupt = mutableListOf<File>()
        val parts = mutableListOf<File>()

        root.walkTopDown().forEach { file ->
            if (!file.isFile) return@forEach
            val ext = file.extension.lowercase()
            if (ext in tempExts || file.name.endsWith(".flac.part", ignoreCase = true)) {
                parts.add(file)
                return@forEach
            }
            if (ext !in audioExts) return@forEach
            scanned += 1
            val len = file.length()
            if (len <= 0L) {
                zeroByte.add(file)
                return@forEach
            }
            if (!hasPlausibleHeader(file, ext, len)) {
                corrupt.add(file)
            }
        }
        return LocalIntegrityReport(
            scannedAudioCount = scanned,
            zeroByteFiles = zeroByte,
            corruptHeaderFiles = corrupt,
            orphanPartFiles = parts,
        )
    }

    fun cleanupOrphanPartFiles(files: List<File>): Int {
        var removed = 0
        files.forEach { file ->
            val ext = file.extension.lowercase()
            if (ext in tempExts && file.isFile && file.delete()) {
                removed += 1
            }
        }
        return removed
    }

    private fun hasPlausibleHeader(file: File, ext: String, len: Long): Boolean {
        return runCatching {
            val header = ByteArray(12)
            val read = file.inputStream().use { it.read(header) }
            when (ext) {
                "flac" -> read >= 4 && len >= 42L &&
                    header[0] == 'f'.code.toByte() &&
                    header[1] == 'L'.code.toByte() &&
                    header[2] == 'a'.code.toByte() &&
                    header[3] == 'C'.code.toByte()
                "wav" -> read >= 12 &&
                    header[0] == 'R'.code.toByte() &&
                    header[1] == 'I'.code.toByte() &&
                    header[2] == 'F'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
                "ogg", "opus" -> read >= 4 &&
                    header[0] == 'O'.code.toByte() &&
                    header[1] == 'g'.code.toByte() &&
                    header[2] == 'g'.code.toByte() &&
                    header[3] == 'S'.code.toByte()
                else -> read >= 4 && len >= 128L
            }
        }.getOrDefault(false)
    }
}
