package re.muwmix.yuma.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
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
import re.muwmix.yuma.localmedia.FileState
import re.muwmix.yuma.localmedia.LocalFileEvidence
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber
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
    /** Extensões que o [FlacFinalizer] grava, além de `.flac`. */
    private val LOSSY_EXTENSIONS = setOf("mp3", "m4a", "ogg")

    /** Bytes que [LibraryCheck.parseStreamInfo] precisa. Com menos do que isso, o arquivo não abriu. */
    private const val FLAC_HEADER_BYTES = 42

    /**
     * Devolve a lista de faixas marcadas como baixadas no banco cujo arquivo não está nem no
     * cache concluído do YouTube/ExoPlayer, nem como música local do aparelho, nem como arquivo
     * íntegro na pasta de downloads ([healthyLocalTrackNames]), nem no registro do próprio download
     * ([registeredFile], null quando não há registro: o arquivo pode ter outro título no banco).
     *
     * Sem o índice de downloads ([completedYoutubeIds] null) ou com alguma pasta sem resposta
     * ([everyFolderRead] false), não dá para dizer que um arquivo sumiu: nenhuma faixa é devolvida.
     */
    internal fun findOrphanedDownloads(
        songsMarkedDownloaded: List<OfflineCandidateSong>,
        completedYoutubeIds: Set<String>?,
        healthyLocalTrackNames: Collection<String>,
        everyFolderRead: Boolean = true,
        registeredFile: (String) -> FileState? = { null },
    ): List<OfflineCandidateSong> {
        if (songsMarkedDownloaded.isEmpty() || completedYoutubeIds == null || !everyFolderRead) return emptyList()
        // Índice O(M) das assinaturas saudáveis em disco evita varredura O(N × M) com Normalizer/Regex
        // que disparava dezenas de NativeAlloc GCs (~750 MB) em bibliotecas grandes.
        val healthySignatures = HashSet<LibraryCheck.TrackSignature>(healthyLocalTrackNames.size)
        for (fileName in healthyLocalTrackNames) {
            val ext = extensionOf(fileName)
            if (ext != "flac" && ext !in LOSSY_EXTENSIONS) continue
            LibraryCheck.trackSignature(fileName.substringBeforeLast('.'))?.let(healthySignatures::add)
        }
        return songsMarkedDownloaded.filter { song ->
            if (song.isLocal) return@filter false
            if (song.id in completedYoutubeIds) return@filter false
            val signature = LibraryCheck.trackSignature(song.title)
            if (signature != null && signature in healthySignatures) return@filter false
            val registered = registeredFile(song.id)
            registered == null || registered == FileState.GONE
        }
    }

    /**
     * Este arquivo da pasta de downloads segura a marca de "baixada"? Um FLAC que não abriu agora (o
     * [header] veio incompleto) segura: só um cabeçalho lido por inteiro prova que ele está ruim.
     */
    internal fun keepsMark(
        fileName: String,
        size: Long,
        header: () -> ByteArray,
    ): Boolean =
        when (extensionOf(fileName)) {
            "flac" -> size >= 64 * 1024L && header().let { it.size < FLAC_HEADER_BYTES || LibraryCheck.isHealthy(size, it) }
            in LOSSY_EXTENSIONS -> size >= LibraryCheck.MIN_AUDIO_BYTES
            else -> false
        }

    private fun extensionOf(fileName: String): String = fileName.substringAfterLast('.', "").lowercase()

    /**
     * Músicas locais (MediaStore) cujo arquivo sumiu do aparelho. Só entram as que têm um URI
     * `content://` ou `file://` como ID: as outras não dá para conferir. [mayExist] é true também quando
     * não dá para saber (sem permissão, cartão SD fora): apagar a música a tira também das playlists.
     */
    fun findMissingLocalSongs(
        localSongs: List<OfflineCandidateSong>,
        mayExist: (String) -> Boolean,
    ): List<OfflineCandidateSong> =
        localSongs.filter { song ->
            song.isLocal &&
                (song.id.startsWith("content://") || song.id.startsWith("file://")) &&
                !mayExist(song.id)
        }
}

/**
 * Varredura real no dispositivo: confere todas as músicas com `dateDownload != null` no banco
 * contra o cache do Media3 e os arquivos íntegros na pasta configurada, limpando
 * `dateDownload = null` apenas nos registros órfãos (sem apagar nenhum arquivo nem música).
 */
object OfflineConsistencyAuditor {
    /** [completedYoutubeIds] vem de [DownloadUtil.completedIdsOnceLoaded]: null quando o índice não pôde ser lido. */
    suspend fun auditAndRepair(
        context: Context,
        database: MusicDatabase,
        completedYoutubeIds: Set<String>?,
    ): OfflineAuditReport = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val allSongs = database.allSongs().first()
        val stalePartRemoved = cleanStalePartFiles(appContext)
        // Uma única consulta em lote ao MediaStore substitui milhares de openFileDescriptor() IPCs.
        val evidence = LocalFileEvidence.collect(appContext)
        // Registros da varredura local cujo arquivo foi apagado no gerenciador de arquivos.
        val missingLocal =
            OfflineConsistencyPlanner.findMissingLocalSongs(
                localSongs = allSongs.filter { it.song.isLocal }.map { OfflineCandidateSong(it.song.id, it.song.title, isLocal = true) },
                mayExist = { id -> evidence.stateOf(id) != FileState.GONE },
            )
        val missingLocalIds = missingLocal.mapTo(HashSet()) { m -> m.id }
        if (missingLocal.isNotEmpty()) {
            // Espera terminar: o volume dos arquivos que sumiram só é esquecido depois que as linhas saíram.
            database.withTransaction {
                missingLocal.map { it.id }.chunked(SQL_BATCH).forEach(::deleteSongsByIds)
            }
        }
        LocalAudioIndex.purgeMissing(appContext, evidence::stateOf)
        evidence.rememberVolumes(dropMissing = true)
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
        val nonLocalNonYoutube =
            if (completedYoutubeIds == null) emptyList() else downloadedSongs.filter { !it.song.isLocal && it.song.id !in completedYoutubeIds }
        // As pastas padrão ficam no armazenamento principal: sem a leitura dele, elas parecem vazias. O resultado
        // é null quando alguma pasta não respondeu.
        val defaultFoldersAnswer =
            evidence.reading?.readVolumes.orEmpty().contains(LocalFileEvidence.EXTERNAL_PRIMARY_VOLUME_NAME)
        val healthyFileNames =
            when {
                nonLocalNonYoutube.isEmpty() -> emptyList()
                defaultFoldersAnswer -> collectHealthyAudioFileNames(appContext, nonLocalNonYoutube.map { it.song.title })
                else -> null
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
            healthyLocalTrackNames = healthyFileNames.orEmpty(),
            everyFolderRead = healthyFileNames != null,
            registeredFile = { id -> LocalAudioIndex.peekStored(appContext, id)?.let { evidence.stateOf(it.uri.toString()) } },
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

    /** Nomes dos arquivos que seguram a marca de baixada, ou null quando a pasta escolhida não pôde ser lida até o fim. */
    private suspend fun collectHealthyAudioFileNames(
        context: Context,
        candidateTitles: List<String>,
    ): List<String>? {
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

        // Sem limite de tempo: com ele, uma leitura lenta da preferência pareceria "sem pasta escolhida".
        val treeUriString = context.dataStore.data.first()[DownloadLocationUriKey].orEmpty()
        if (treeUriString.isNotEmpty()) {
            val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull()
            val rootDocId = treeUri?.let { runCatching { DocumentsContract.getTreeDocumentId(it) }.getOrNull() }
            if (treeUri == null || rootDocId == null) return null
            if (!walkSafFast(context, treeUri, rootDocId, 0, ::mightMatchCandidate, out)) return null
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
                            entry.name.takeIf { OfflineConsistencyPlanner.keepsMark(it, entry.length) { DownloadStorage.readHeader(entry) } }
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        out.addAll(healthyRootNames)
        return out
    }

    /** Devolve false quando alguma pasta não respondeu: aí a ausência em [out] não prova que um arquivo sumiu. */
    private fun walkSafFast(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        mightMatch: (String) -> Boolean,
        out: MutableList<String>,
    ): Boolean {
        if (depth > 4) return true
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection =
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
        return try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idCol < 0 || nameCol < 0 || mimeCol < 0) return@use false
                var everyFolderRead = true
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    val mime = cursor.getString(mimeCol).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (name == "_Revisar (Zero Player)") continue
                        if (!walkSafFast(context, treeUri, docId, depth + 1, mightMatch, out)) everyFolderRead = false
                    } else {
                        if (!mightMatch(name)) continue
                        val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                        val keeps =
                            OfflineConsistencyPlanner.keepsMark(name, size) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                readHeader { context.contentResolver.openInputStream(docUri) }
                            }
                        if (keeps) out.add(name)
                    }
                }
                everyFolderRead
            } ?: false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: RuntimeException) {
            Timber.tag(LOG_TAG).w(e, "Não deu para ler uma pasta de downloads")
            false
        }
    }

    private const val LOG_TAG = "OfflineConsistencyAuditor"
    private const val SQL_BATCH = 500
    private const val HEALTH_CHECK_CONCURRENCY = 8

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
