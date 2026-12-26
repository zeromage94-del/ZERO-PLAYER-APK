package re.muwmix.yuma.download

import java.io.File

/**
 * Origem de um `.part` baixado em conexão única (`.<id>.part.src`): qual arquivo é e quantos bytes tem.
 *
 * Cada tentativa pode receber outra URL, de outra fonte ou em outra qualidade. Continuar o parcial
 * com o que essa URL entrega juntava o começo de um FLAC com o fim de outro: o cabeçalho ficava
 * íntegro, a conferência passava e a música saía estragada no meio.
 */
internal object LinearResume {
    fun sourceFileFor(tmpFile: File): File = File(tmpFile.parentFile, "${tmpFile.name}.src")

    fun save(
        tmpFile: File,
        fingerprint: String,
        totalBytes: Long,
    ) {
        if (totalBytes <= 0L) return
        runCatching { sourceFileFor(tmpFile).writeText("$totalBytes\n$fingerprint") }
    }

    /** Tamanho total do arquivo de que [tmpFile] é o começo, ou null se não dá para continuar o parcial. */
    fun resumableTotal(
        tmpFile: File,
        fingerprint: String,
    ): Long? {
        val lines = runCatching { sourceFileFor(tmpFile).readText() }.getOrNull()?.split('\n', limit = 2) ?: return null
        val total = lines.first().toLongOrNull() ?: return null
        return total.takeIf { lines.getOrNull(1) == fingerprint && tmpFile.length() in 1L..total }
    }
}
