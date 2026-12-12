package moe.rukamori.archivetune.download

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.PlaceholderDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import timber.log.Timber

/** Resultado de "Exportar para pasta". */
data class DownloadExportResult(val exported: Int, val alreadyThere: Int, val incomplete: Int)

/**
 * Copia as músicas baixadas (que ficam no cache interno do app) para uma pasta escolhida pelo
 * usuário, como arquivos comuns que outros players e o computador enxergam.
 *
 * O arquivo sai byte a byte como foi baixado — Opus fica em `.webm`, AAC em `.m4a` — sem
 * conversão nenhuma, então a qualidade é exatamente a do download. Arquivos que já existem na
 * pasta com o mesmo nome não são copiados de novo, e downloads incompletos são pulados.
 */
object DownloadExporter {
    suspend fun export(
        context: Context,
        downloadUtil: DownloadUtil,
        database: MusicDatabase,
        treeUri: Uri,
        songIds: Collection<String>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): DownloadExportResult = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext DownloadExportResult(0, 0, songIds.size)
        val existing = root.listFiles().mapNotNullTo(HashSet()) { it.name }
        val cache = downloadUtil.downloadCache
        var exported = 0
        var alreadyThere = 0
        var incomplete = 0
        songIds.forEachIndexed { index, id ->
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(id))
            val format = database.format(id).first()
            val container = format?.mimeType?.let(::containerFor)
            if (length <= 0 || container == null || !cache.isCached(id, 0, length)) {
                incomplete++
            } else {
                val song = database.getSongById(id)
                val artist = song?.artists?.joinToString(", ") { it.name }.orEmpty()
                val title = song?.song?.title ?: id
                val base = sanitizeFileName(if (artist.isBlank()) title else "$artist - $title")
                val fileName = "$base.${container.extension}"
                if (fileName in existing) {
                    alreadyThere++
                } else if (copyFromCache(context, root, cache, id, fileName, container.mimeType)) {
                    existing += fileName
                    exported++
                } else {
                    incomplete++
                }
            }
            onProgress(index + 1, songIds.size)
        }
        DownloadExportResult(exported = exported, alreadyThere = alreadyThere, incomplete = incomplete)
    }

    private fun copyFromCache(
        context: Context,
        root: DocumentFile,
        cache: androidx.media3.datasource.cache.Cache,
        id: String,
        fileName: String,
        mimeType: String,
    ): Boolean {
        val target = root.createFile(mimeType, fileName) ?: return false
        val source = CacheDataSource(cache, PlaceholderDataSource.INSTANCE)
        return try {
            source.open(DataSpec.Builder().setUri(id).setKey(id).build())
            context.contentResolver.openOutputStream(target.uri)?.use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == androidx.media3.common.C.RESULT_END_OF_INPUT) break
                    out.write(buffer, 0, read)
                }
            } ?: error("sem acesso de escrita à pasta")
            true
        } catch (e: CancellationException) {
            target.delete()
            throw e
        } catch (e: Exception) {
            // Arquivo pela metade não fica na pasta.
            Timber.w(e, "Falha ao exportar download %s", id)
            target.delete()
            false
        } finally {
            source.close()
        }
    }

    /**
     * Copia os arquivos FLAC/MP3 do Qobuz (já gravados em Music/ZeroPlayer ou na pasta SAF) para a
     * pasta de exportação, mantendo o nome original. Nada é convertido.
     */
    suspend fun exportLocalFiles(
        context: Context,
        treeUri: Uri,
        entries: List<AudioEntry>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): DownloadExportResult = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext DownloadExportResult(0, 0, entries.size)
        val existing = root.listFiles().mapNotNullTo(HashSet()) { it.name }
        var exported = 0
        var alreadyThere = 0
        var incomplete = 0
        entries.forEachIndexed { index, entry ->
            if (entry.name in existing) {
                alreadyThere++
            } else {
                val mime = if (entry.name.endsWith(".flac", ignoreCase = true)) "audio/flac" else "audio/mpeg"
                val baseName = entry.name.substringBeforeLast('.')
                val target = root.createFile(mime, baseName)?.also { created ->
                    fixSafDisplayName(created.name, baseName, entry.name.substringAfterLast('.'))?.let(created::renameTo)
                }
                val ok = target != null && try {
                    entry.open()?.use { input ->
                        context.contentResolver.openOutputStream(target.uri)?.use { out -> input.copyTo(out, 64 * 1024) }
                    } != null
                } catch (e: CancellationException) {
                    target.delete()
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Falha ao exportar %s", entry.name)
                    false
                }
                if (ok) {
                    existing += entry.name
                    exported++
                } else {
                    target?.delete()
                    incomplete++
                }
            }
            onProgress(index + 1, entries.size)
        }
        DownloadExportResult(exported = exported, alreadyThere = alreadyThere, incomplete = incomplete)
    }

    private data class Container(val extension: String, val mimeType: String)

    private fun containerFor(mimeType: String): Container? = when {
        mimeType.contains("webm", ignoreCase = true) -> Container("webm", "audio/webm")
        mimeType.contains("mp4", ignoreCase = true) -> Container("m4a", "audio/mp4")
        mimeType.contains("flac", ignoreCase = true) -> Container("flac", "audio/flac")
        mimeType.contains("mpeg", ignoreCase = true) -> Container("mp3", "audio/mpeg")
        else -> null
    }
}
