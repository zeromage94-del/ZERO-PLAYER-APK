package re.muwmix.yuma.download

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.DownloadLocationUriKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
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

    /**
     * Músicas locais (MediaStore) cujo arquivo sumiu do aparelho. Só entram as que têm um URI
     * `content://` ou `file://` como ID: as outras não dá para conferir.
     */
    fun findMissingLocalSongs(
        localSongs: List<OfflineCandidateSong>,
        fileExists: (String) -> Boolean,
    ): List<OfflineCandidateSong> =
        localSongs.filter { song ->
            song.isLocal &&
                (song.id.startsWith("content://") || song.id.startsWith("file://")) &&
                !fileExists(song.id)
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
        val allSongs = database.allSongs().first()
        // Uma única consulta em lote ao MediaStore substitui milhares de openFileDescriptor() IPCs.
        val existingMediaStoreIds = queryAllMediaStoreAudioIds(appContext)
        // Registros da varredura local cujo arquivo foi apagado no gerenciador de arquivos.
        val missingLocal =
            OfflineConsistencyPlanner.findMissingLocalSongs(
                localSongs = allSongs.filter { it.song.isLocal }.map { OfflineCandidateSong(it.song.id, it.song.title, isLocal = true) },
                fileExists = { id ->
                    val uri = Uri.parse(id)
                    if (existingMediaStoreIds != null && uri.authority == MediaStore.AUTHORITY) {
                        val mediaId = runCatching { ContentUris.parseId(uri) }.getOrNull()
                        if (mediaId != null && mediaId >= 0L) {
                            mediaId in existingMediaStoreIds
                        } else {
                            isReadable(appContext, uri)
                        }
                    } else {
                        isReadable(appContext, uri)
                    }
                },
            )
        val missingLocalIds = missingLocal.mapTo(HashSet()) { m -> m.id }
        if (missingLocal.isNotEmpty()) {
            database.transaction {
                missingLocal.map { it.id }.chunked(SQL_BATCH).forEach(::deleteSongsByIds)
            }
        }
        LocalAudioIndex.purgeMissing(appContext, existingMediaStoreIds)
        val downloadedSongs = allSongs.filter { it.song.dateDownload != null && it.song.id !in missingLocalIds }
        if (downloadedSongs.isEmpty()) {
            return@withContext OfflineAuditReport(
                checked = 0,
                valid = 0,
                repaired = missingLocal.size,
                orphanedTitles = missingLocal.map { it.title },
                stalePartFilesRemoved = stalePartRemoved,
            )
        }

        // Só varre pastas/cabeçalhos se houver faixas baixadas não-locais fora do cache do YouTube.
        val nonLocalNonYoutube = downloadedSongs.filter { !it.song.isLocal && it.song.id !in completedYoutubeIds }
        val healthyFileNames =
            if (nonLocalNonYoutube.isEmpty()) {
                emptyList()
            } else {
                collectHealthyAudioFileNames(appContext, nonLocalNonYoutube.map { it.song.title })
            }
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
            repaired = orphaned.size + missingLocal.size,
            orphanedTitles = orphaned.map { it.title } + missingLocal.map { it.title },
            stalePartFilesRemoved = stalePartRemoved,
        )
    }

    /** Uma única consulta leve de _ID no MediaStore (O(1) para milhares de faixas locais). */
    internal fun queryAllMediaStoreAudioIds(context: Context): Set<Long>? =
        runCatching {
            val collection =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                } else {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                }
            val ids = HashSet<Long>(512)
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    ids.add(cursor.getLong(0))
                }
            } ?: return@runCatching null
            ids
        }.getOrNull()

    private val PARTIAL_SUFFIXES = listOf(".part", ".part.meta", ".part.meta.tmp", ".part.src")

    /** Remove parciais de download abandonados (> 1h sem modificação) nas pastas de cache e de destino local. */
    private fun cleanStalePartFiles(context: Context): Int {
        val cutoffMs = System.currentTimeMillis() - 3_600_000L
        var removed = 0
        fun sweep(dir: File?) {
            if (dir == null || !dir.isDirectory) return
            for (file in dir.listFiles().orEmpty()) {
                if (file.isDirectory) {
                    if (file.name != "_Revisar (Zero Player)") sweep(file)
                } else if (file.isFile && PARTIAL_SUFFIXES.any(file.name::endsWith) && file.lastModified() < cutoffMs) {
                    if (file.delete()) removed++
                }
            }
        }
        sweep(File(context.cacheDir, "flac_download"))
        context.externalCacheDir?.let { sweep(File(it, "flac_download")) }
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        sweep(File(musicDir, DownloadStorage.ROOT_DIR))
        sweep(File(musicDir, DownloadStorage.LEGACY_ROOT_DIR))
        return removed
    }

    private suspend fun collectHealthyAudioFileNames(
        context: Context,
        candidateTitles: List<String>,
    ): List<String> {
        val out = ArrayList<String>()
        val targetTitleKeys =
            candidateTitles
                .mapTo(HashSet()) { LibraryCheck.normalizedKey(it) }
                .apply { remove("") }
        fun mightMatchCandidate(fileName: String): Boolean {
            if (targetTitleKeys.isEmpty()) return true
            val key = LibraryCheck.normalizedKey(fileName.substringBeforeLast('.'))
            return key in targetTitleKeys
        }

        val treeUriString = context.dataStore.getAsync(DownloadLocationUriKey, "")
        if (treeUriString.isNotEmpty()) {
            val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull()
            val rootDocId = treeUri?.let { runCatching { DocumentsContract.getTreeDocumentId(it) }.getOrNull() }
            if (treeUri != null && rootDocId != null) {
                walkSafFast(context, treeUri, rootDocId, 0, ::mightMatchCandidate, out)
            }
        }
        // Sempre também as pastas padrão (Music/ZeroPlayer, Music/YumaPlayer) e a legada (Download/Zeroplayer),
        // as mesmas que o catálogo de downloads lê: um download antigo fica lá mesmo com uma pasta SAF escolhida.
        // Verificação paralela limitada (8 workers) acelera bibliotecas com 500+ FLACs de ~12 s para ~1–2 s.
        val rootEntries =
            DownloadStorage.allDownloadRootEntries(context).filter { entry ->
                mightMatchCandidate(entry.name)
            }
        val semaphore = Semaphore(HEALTH_CHECK_CONCURRENCY)
        val healthyRootNames =
            coroutineScope {
                rootEntries.map { entry ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val name = entry.name
                            when {
                                name.endsWith(".flac", ignoreCase = true) -> {
                                    if (entry.length >= 64 * 1024L && LibraryCheck.isHealthy(entry.length, DownloadStorage.readHeader(entry))) {
                                        name
                                    } else {
                                        null
                                    }
                                }
                                name.endsWith(".mp3", ignoreCase = true) -> {
                                    if (entry.length >= LibraryCheck.MIN_AUDIO_BYTES) name else null
                                }
                                else -> null
                            }
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        out.addAll(healthyRootNames)
        return out
    }

    private fun walkSafFast(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        mightMatch: (String) -> Boolean,
        out: MutableList<String>,
    ) {
        if (depth > 4) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection =
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idCol < 0 || nameCol < 0 || mimeCol < 0) return@use
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    val mime = cursor.getString(mimeCol).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (name == "_Revisar (Zero Player)") continue
                        walkSafFast(context, treeUri, docId, depth + 1, mightMatch, out)
                    } else {
                        if (!mightMatch(name)) continue
                        val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                        when {
                            name.endsWith(".flac", ignoreCase = true) -> {
                                if (size >= 64 * 1024L) {
                                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                    val header = readHeader { context.contentResolver.openInputStream(docUri) }
                                    if (LibraryCheck.isHealthy(size, header)) out.add(name)
                                }
                            }
                            name.endsWith(".mp3", ignoreCase = true) -> {
                                if (size >= LibraryCheck.MIN_AUDIO_BYTES) out.add(name)
                            }
                        }
                    }
                }
            }
        }
    }

    private const val SQL_BATCH = 500
    private const val HEALTH_CHECK_CONCURRENCY = 8

    private fun isReadable(context: Context, uri: Uri): Boolean =
        runCatching {
            if (uri.scheme == "file") {
                File(requireNotNull(uri.path)).isFile
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
            }
        }.getOrElse { it is SecurityException }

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
