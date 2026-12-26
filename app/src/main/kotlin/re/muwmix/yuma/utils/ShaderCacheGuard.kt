package re.muwmix.yuma.utils

import android.content.Context
import timber.log.Timber
import java.io.File
import java.io.RandomAccessFile

/**
 * O Android guarda os shaders do app em um arquivo e recusa qualquer item de 2 MB ou mais. Quando o item dos pipelines
 * chega lá, ele nunca mais é salvo, e a cada shader novo o sistema copia os 2 MB em todo quadro por alguns segundos
 * ("ShaderCache::store: sizes 4 2156977 not allowed", uma vez por quadro). Só uma atualização do app limpava o arquivo.
 */
internal object ShaderCacheGuard {
    /** Perto do limite de 2 MB: na próxima sessão ele não caberia mais. */
    const val FULL_BYTES = 1_792L * 1024L

    private const val FILE_NAME = "com.android.skia.shaders_cache"
    private const val FILE_HEADER = 8L
    private const val CACHE_HEADER = 32L
    private const val BUILD_ID_LENGTH_AT = FILE_HEADER + 24L
    private const val ENTRY_HEADER = 16L

    /** Chamar antes da primeira tela, quando o sistema ainda não leu o arquivo. */
    fun clearIfFull(context: Context) {
        runCatching {
            val file = File(context.createDeviceProtectedStorageContext().codeCacheDir, FILE_NAME)
            if (isFull(file) && file.delete()) Timber.tag("ShaderCacheGuard").w("Full shader cache cleared")
        }.onFailure { Timber.tag("ShaderCacheGuard").w(it, "Shader cache not checked") }
    }

    /** Percorre só os tamanhos dos itens. Um formato desconhecido conta como "não está cheio". */
    fun isFull(file: File): Boolean {
        if (file.length() < FULL_BYTES) return false
        return RandomAccessFile(file, "r").use { input ->
            val end = input.length()
            if (input.readInt() != 0x45474C24) return false // "EGL$"
            input.seek(BUILD_ID_LENGTH_AT)
            val buildIdLength = Integer.reverseBytes(input.readInt())
            if (buildIdLength !in 0..256) return false

            var position = FILE_HEADER + align4(CACHE_HEADER + buildIdLength)
            while (position + ENTRY_HEADER <= end) {
                input.seek(position)
                val keySize = java.lang.Long.reverseBytes(input.readLong())
                val valueSize = java.lang.Long.reverseBytes(input.readLong())
                if (keySize !in 1..end || valueSize !in 1..end) return false
                position += align4(ENTRY_HEADER + keySize + valueSize)
                if (position > end) return false
                if (valueSize >= FULL_BYTES) return true
            }
            false
        }
    }

    private fun align4(size: Long): Long = (size + 3) and 3L.inv()
}
