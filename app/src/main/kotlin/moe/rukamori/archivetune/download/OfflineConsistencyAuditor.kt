package moe.rukamori.archivetune.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.DownloadLocationUriKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.getAsync
import java.io.File
import java.io.InputStream

data class OfflineCandidateSong(
    val id: String,
    val title: String,
    val isLocal: Boolean,
)

data class OfflineAuditReport(
    val checked: Int,
    val valid: Int,
    val repaired: Int,
    val orphanedTitles: List<String>,
    val stalePartFilesRemoved: Int = 0,
)

/**
 * Regras puras (sem Android) para auditar consistência entre o banco de dados (dateDownload != null)
 * e os arquivos reais em disco / cache de downloads.
 * Garante que o app nunca indique uma faixa como disponível offline se o arquivo estiver ausente ou inválido.
 */
object OfflineConsistencyPlanner {
    /**
     * Devolve a lista de faixas marcadas como baixadas no banco cujo arquivo não está nem no
     * cache concluído do YouTube/ExoPlayer, nem como música local do aparelho, nem como arquivo
     * FLAC/MP3 íntegro na pasta de downloads.
     */
    fun findOrphanedDownloads(
        songsMarkedDownloaded: List<OfflineCandidateSong>,
        completedYoutubeIds: Set<String>,
        healthyLocalTrackNames: Collection<String>,
    ): List<OfflineCandidateSong> {
        if (songsMarkedDownloaded.isEmpty()) return emptyList()
        return songsMarkedDownloaded.filter { song ->
            if (song.isLocal) return@filter false
            if (song.id in completedYoutubeIds) return@filter false
            val hasHealthyFlac = LibraryCheck.findExisting(song.title, healthyLocalTrackNames) != null
            val hasHealthyMp3 = healthyLocalTrackNames.any { LibraryCheck.isMp3Of(song.title, it) }
            !hasHealthyFlac && !hasHealthyMp3
        }
    }
}

/**
 * Varredura real no dispositivo: confere todas as músicas com `dateDownload != null` no banco
 * contra o cache do Media3 e os arquivos FLAC/MP3 íntegros na pasta configurada, limpando
 * `dateDownload = null` apenas nos registros órfãos (sem apagar nenhum arquivo nem música).
 */
object OfflineConsistencyAuditor {
    suspend fun auditAndRepair(
        context: Context,
        database: MusicDatabase,
        completedYoutubeIds: Set<String>,
    ): OfflineAuditReport = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val stalePartRemoved = cleanStalePartFiles(appContext)
        val downloadedSongs = database.allSongs().first().filter { it.song.dateDownload != null }
        if (downloadedSongs.isEmpty()) {
            return@withContext OfflineAuditReport(
                checked = 0,
                valid = 0,
                repaired = 0,
                orphanedTitles = emptyList(),
                stalePartFilesRemoved = stalePartRemoved,
            )
        }

        val healthyFileNames = collectHealthyAudioFileNames(appContext)
        val candidates = downloadedSongs.map { s ->
            OfflineCandidateSong(
                id = s.song.id,
                title = s.song.title,
                isLocal = s.song.isLocal,
            )
        }
        val orphaned = OfflineConsistencyPlanner.findOrphanedDownloads(
            songsMarkedDownloaded = candidates,
            completedYoutubeIds = completedYoutubeIds,
            healthyLocalTrackNames = healthyFileNames,
        )
        val orphanedIds = orphaned.map { it.id }.toSet()
        if (orphanedIds.isNotEmpty()) {
            database.transaction {
                for (song in downloadedSongs) {
                    if (song.song.id in orphanedIds) {
                        update(song.song.copy(dateDownload = null))
                    }
                }
            }
        }
        OfflineAuditReport(
            checked = downloadedSongs.size,
            valid = downloadedSongs.size - orphaned.size,
            repaired = orphaned.size,
            orphanedTitles = orphaned.map { it.title },
            stalePartFilesRemoved = stalePartRemoved,
        )
    }

    /** Remove arquivos `.part` abandonados (> 1h sem modificação) nas pastas de cache e de destino local. */
    private fun cleanStalePartFiles(context: Context): Int {
        val cutoffMs = System.currentTimeMillis() - 3_600_000L
        var removed = 0
        fun sweep(dir: File?) {
            if (dir == null || !dir.isDirectory) return
            for (file in dir.listFiles().orEmpty()) {
                if (file.isDirectory) {
                    if (file.name != "_Revisar (Zero Player)") sweep(file)
                } else if (file.isFile && file.name.endsWith(".part") && file.lastModified() < cutoffMs) {
                    if (file.delete()) removed++
                }
            }
        }
        sweep(File(context.cacheDir, "flac_download"))
        context.externalCacheDir?.let { sweep(File(it, "flac_download")) }
        sweep(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "YumaPlayer"))
        return removed
    }

    private suspend fun collectHealthyAudioFileNames(context: Context): List<String> {
        val out = ArrayList<String>()
        val treeUriString = context.dataStore.getAsync(DownloadLocationUriKey, "")
        if (treeUriString.isNotEmpty()) {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
            if (root != null && root.isDirectory) {
                walkSaf(context, root, out)
            }
        } else {
            val root = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "YumaPlayer")
            if (root.isDirectory) {
                walkLocal(root, out)
            }
        }
        return out
    }

    private fun walkLocal(dir: File, out: MutableList<String>) {
        for (child in dir.listFiles().orEmpty()) {
            if (child.isDirectory) {
                if (child.name == "_Revisar (Zero Player)") continue
                walkLocal(child, out)
            } else {
                val name = child.name
                when {
                    name.endsWith(".flac", ignoreCase = true) -> {
                        val header = readHeader { child.inputStream() }
                        if (LibraryCheck.isHealthy(child.length(), header)) out.add(name)
                    }
                    name.endsWith(".mp3", ignoreCase = true) -> {
                        if (child.length() >= LibraryCheck.MIN_AUDIO_BYTES) out.add(name)
                    }
                }
            }
        }
    }

    private fun walkSaf(context: Context, dir: DocumentFile, out: MutableList<String>) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (child.isDirectory) {
                if (name == "_Revisar (Zero Player)") continue
                walkSaf(context, child, out)
            } else {
                when {
                    name.endsWith(".flac", ignoreCase = true) -> {
                        val header = readHeader { context.contentResolver.openInputStream(child.uri) }
                        if (LibraryCheck.isHealthy(child.length(), header)) out.add(name)
                    }
                    name.endsWith(".mp3", ignoreCase = true) -> {
                        if (child.length() >= LibraryCheck.MIN_AUDIO_BYTES) out.add(name)
                    }
                }
            }
        }
    }

    private fun readHeader(open: () -> InputStream?): ByteArray =
        try {
            open()?.use { input ->
                val buf = ByteArray(42)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
                buf.copyOf(read)
            } ?: ByteArray(0)
        } catch (_: Exception) {
            ByteArray(0)
        }
}
