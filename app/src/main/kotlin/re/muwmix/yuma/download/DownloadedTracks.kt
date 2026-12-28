package re.muwmix.yuma.download

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.net.toUri
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import re.muwmix.yuma.constants.DownloadLocationUriKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import timber.log.Timber

/** Uma música que já está no aparelho: arquivo FLAC/MP3 ([uri]) ou download do YouTube Music ([youtubeId]). */
data class DownloadedTrack(
    val title: String,
    val artist: String,
    val durationSec: Int?,
    val album: String = "",
    val sizeBytes: Long = 0L,
    val uri: Uri? = null,
    val codec: String? = null,
    val youtubeId: String? = null,
    val alternateTitle: String? = null,
    val dateModifiedMs: Long = 0L,
)

/**
 * O que está baixado, procurado pela música e não pelo ID: em outra playlist a mesma música costuma vir
 * com outro ID, outro álbum ou o título escrito de outro jeito.
 */
class DownloadedTracks(tracks: List<DownloadedTrack> = emptyList()) {
    private class Entry(val track: DownloadedTrack, val artists: Set<String>)

    /** Todos os arquivos locais reais (FLAC/MP3/etc.) encontrados no MediaStore e na pasta SAF. */
    val localFiles: List<DownloadedTrack> = tracks.filter { it.uri != null }

    private val youtubeIds: Set<String> = tracks.mapNotNullTo(HashSet()) { it.youtubeId?.takeIf(String::isNotBlank) }

    /** Verdadeiro quando o ID do YouTube já consta entre os downloads concluídos. */
    fun hasYoutubeId(id: String?): Boolean = !id.isNullOrBlank() && id in youtubeIds

    private val byTitle: Map<String, List<Entry>> =
        tracks.flatMap { track ->
            val artists = artistKeys(track.artist)
            val entry = Entry(track, artists)
            val primaryKey = titleKey(track.title).takeIf(String::isNotEmpty)
            val altKey = track.alternateTitle?.let(::titleKey)?.takeIf { it.isNotEmpty() && it != primaryKey }
            listOfNotNull(primaryKey?.let { it to entry }, altKey?.let { it to entry })
        }.groupBy({ it.first }, { it.second })

    /**
     * Mesmo título e versão, um artista em comum e a mesma duração (até [DURATION_TOLERANCE_SEC] s). Sem a
     * duração de um dos lados, só vale se o álbum for o mesmo. FLAC vem antes de MP3, e MP3 antes do YouTube.
     */
    fun find(
        title: String,
        artist: String,
        durationSec: Int?,
        album: String? = null,
        accept: (DownloadedTrack) -> Boolean = { true },
    ): DownloadedTrack? =
        findAll(title, artist, durationSec, album, accept)
            .maxWithOrNull(compareBy({ it.rank }, { it.sizeBytes }))

    /** Todas as cópias equivalentes desta faixa presentes no catálogo (FLACs, MP3s e downloads do YouTube). */
    fun findAll(
        title: String,
        artist: String,
        durationSec: Int?,
        album: String? = null,
        accept: (DownloadedTrack) -> Boolean = { true },
    ): List<DownloadedTrack> {
        val duration = durationSec?.takeIf { it > 0 }
        // O álbum só decide quando falta a duração de um dos lados: calcular a chave dele à toa pesa na rolagem.
        val albumKey by lazy(LazyThreadSafetyMode.NONE) { album?.let(LibraryCheck::wordsKey).orEmpty() }
        val albumNormKey by lazy(LazyThreadSafetyMode.NONE) { album?.let(LibraryCheck::normalizedKey).orEmpty() }
        return candidates(title, artist)
            .distinct()
            .filter { track ->
                if (duration != null && track.durationSec != null) {
                    abs(track.durationSec - duration) <= DURATION_TOLERANCE_SEC
                } else {
                    albumKey.isNotEmpty() &&
                        (
                            LibraryCheck.wordsKey(track.album) == albumKey ||
                                (albumNormKey.isNotEmpty() && LibraryCheck.normalizedKey(track.album) == albumNormKey)
                        )
                }
            }.filter(accept)
    }

    /**
     * Busca Local-First para reprodução e menus (ex.: resultados da Busca do YouTube sem duração/álbum
     * ou videoclipes com introdução de até [maxRelaxedDriftSec] s). Continua exigindo mesmo título,
     * mesmas marcas de versão (live/remix/acústica/sped up) e artista em comum.
     */
    fun findBestByTitleAndArtist(
        title: String,
        artist: String,
        durationSec: Int? = null,
        album: String? = null,
        maxRelaxedDriftSec: Int = RELAXED_PLAYBACK_TOLERANCE_SEC,
        accept: (DownloadedTrack) -> Boolean = { true },
    ): DownloadedTrack? {
        find(title, artist, durationSec, album, accept)?.let { return it }
        val duration = durationSec?.takeIf { it > 0 }
        return candidates(title, artist)
            .distinct()
            .filter(accept)
            .filter { track ->
                duration == null || track.durationSec == null || abs(track.durationSec - duration) <= maxRelaxedDriftSec
            }
            .maxWithOrNull(compareBy({ it.rank }, { it.sizeBytes }))
    }

    /** Há uma música baixada com este título e artista, mas falta a duração para ter certeza. */
    fun mayHave(
        title: String,
        artist: String,
    ): Boolean = candidates(title, artist).isNotEmpty()

    private fun candidates(
        title: String,
        artist: String,
    ): List<DownloadedTrack> {
        val artists = artistKeys(artist)
        // Vídeos do YouTube costumam vir como "Artista - Título".
        val withoutArtist = title.substringAfter(" - ", "").takeIf { LibraryCheck.wordsKey(title.substringBefore(" - ")) in artists }
        val entries = byTitle[titleKey(title)] ?: withoutArtist?.let { byTitle[titleKey(it)] } ?: return emptyList()
        return entries.filter { it.artists.any(artists::contains) }.map { it.track }
    }

    private val DownloadedTrack.rank: Int
        get() =
            when {
                codec == "flac" -> 2
                uri != null -> 1
                else -> 0
            }

    internal companion object {
        const val DURATION_TOLERANCE_SEC = 8
        const val RELAXED_PLAYBACK_TOLERANCE_SEC = 20

        /** Um remaster é a mesma gravação; as outras versões (ao vivo, remix, acústica...) não são. */
        private val REMASTER =
            Regex("""\s*[-–(\[]\s*(\d{4}\s+)?(digital(ly)?\s+)?remaster(ed)?(\s+\d{4})?(\s+version)?\s*[)\]]?\s*$""", RegexOption.IGNORE_CASE)
        private val SAME_RECORDING_TAGS = setOf("remaster", "deluxe", "explicit", "clean")
        private val OTHER_VERSION = Regex("""\b(sped\s*up|slowed|nightcore|reverb|8d|karaoke|extended|edit|version|vers[aã]o)\b""", RegexOption.IGNORE_CASE)
        private val ARTIST_SEPARATORS = Regex("""[,;•/&]|\s(?:e|and|x|feat\.?|ft\.?|with|com)\s""", RegexOption.IGNORE_CASE)

        /** Prefixo numérico comum em arquivos locais/exportados ("01 - Song", "02. Song"). */
        private val LEADING_TRACK_NUMBER = Regex("""^\s*\d{1,3}\s*[-._)]\s+""")

        // As linhas das listas pedem a mesma chave a cada vez que aparecem, na thread da tela.
        private const val MAX_KEYS = 4096
        private val titleKeys = recentKeys<String>()
        private val artistKeySets = recentKeys<Set<String>>()

        private fun <V> recentKeys(): MutableMap<String, V> =
            Collections.synchronizedMap(
                object : LinkedHashMap<String, V>(256, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>) = size > MAX_KEYS
                },
            )

        /** Numa versão diferente o que está entre parênteses conta ("X (Fulano Remix)"), senão não. */
        fun titleKey(title: String): String = titleKeys.getOrPut(title) { computeTitleKey(title) }

        private fun computeTitleKey(title: String): String {
            val withoutNumber = LEADING_TRACK_NUMBER.replace(title.replace('_', ' '), "")
            val clean = REMASTER.replace(withoutNumber, "")
            val versions = LibraryCheck.versionTags(clean) - SAME_RECORDING_TAGS
            return if (versions.isEmpty() && !OTHER_VERSION.containsMatchIn(clean)) {
                LibraryCheck.normalizedKey(clean)
            } else {
                LibraryCheck.wordsKey(clean)
            }
        }

        fun artistKeys(artist: String): Set<String> = artistKeySets.getOrPut(artist) { computeArtistKeys(artist) }

        private fun computeArtistKeys(artist: String): Set<String> =
            (artist.replace('_', '/').split(ARTIST_SEPARATORS) + artist)
                .map(LibraryCheck::wordsKey)
                .filterTo(HashSet(), String::isNotEmpty)
    }
}

/** Mantém [DownloadedTracks] em dia com a pasta de downloads e com os downloads do YouTube Music. */
@Singleton
class DownloadedTrackCatalog
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val downloadUtil: DownloadUtil,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Sobe a cada pedido de releitura: arquivo apagado no gerenciador de arquivos não muda o banco
         * nem os downloads do YouTube, então só o MediaStore (ou a tela que abriu) avisa.
         */
        private val refreshTick = MutableStateFlow(0L)

        private val mediaStoreObserver =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    scheduleRefresh()
                }
            }

        @Volatile
        private var observerRegistered = false
        private var pendingRefresh: Job? = null

        /** Sobe a cada releitura pedida: quem guarda arquivos em cache (tela Downloads) descarta o cache. */
        val changes: StateFlow<Long> get() = refreshTick

        private val reconcileMutex = Mutex()

        @Volatile
        private var lastReconcileAt = 0L

        init {
            registerObserver()
        }

        /** Relê a pasta de downloads (ao abrir Downloads, Biblioteca local ou ao voltar ao app). */
        fun refresh() {
            refreshTick.value = refreshTick.value + 1
        }

        /**
         * Releitura + reconciliação leve do banco em segundo plano: limpa a marca de baixado de quem
         * perdeu o arquivo, tira músicas locais apagadas e entradas mortas do índice Local-First.
         * Uma rodada por [RECONCILE_MIN_INTERVAL_MS], a não ser que [force].
         *
         * Não dispara [refresh] incondicionalmente quando [force] é false: o ContentObserver do
         * MediaStore e o worker de download já atualizam o catálogo em tempo real, evitando invalidar
         * caches a cada abertura da tela Downloads ou retorno ao primeiro plano.
         */
        fun reconcile(force: Boolean = false) {
            if (force) refresh()
            scope.launch {
                if (!reconcileMutex.tryLock()) return@launch
                try {
                    val now = SystemClock.elapsedRealtime()
                    if (!force && lastReconcileAt > 0L && now - lastReconcileAt < RECONCILE_MIN_INTERVAL_MS) return@launch
                    lastReconcileAt = now
                    val report = OfflineConsistencyAuditor.auditAndRepair(context, database, downloadUtil.completedIdsOnceLoaded())
                    if (report.repaired > 0) {
                        Timber.tag(TAG).i("Reconciliação offline: %d registro(s) órfão(s) corrigido(s)", report.repaired)
                        refresh()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag(TAG).w(e, "Reconciliação offline falhou")
                } finally {
                    reconcileMutex.unlock()
                }
            }
        }

        private fun scheduleRefresh() {
            pendingRefresh?.cancel()
            pendingRefresh =
                scope.launch {
                    delay(OBSERVER_DEBOUNCE_MS)
                    refresh()
                }
        }

        private fun registerObserver() {
            if (observerRegistered) return
            observerRegistered = true
            runCatching {
                context.contentResolver.registerContentObserver(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    true,
                    mediaStoreObserver,
                )
            }.onFailure { Timber.tag(TAG).w(it, "Sem observador do MediaStore") }
        }

        /** `null` até a primeira leitura. Durante um lote, uma leitura por [REFRESH_INTERVAL_MS] basta. */
        val tracks: StateFlow<DownloadedTracks?> =
            combine(
                // Cada reprodução regrava a linha da música: só interessa quando muda o que está baixado.
                database.downloadedSongs().distinctUntilChanged { old, new ->
                    old.size == new.size && old.indices.all { old[it].song.id == new[it].song.id && old[it].song.dateDownload == new[it].song.dateDownload }
                },
                downloadUtil.completedDownloadIds,
                refreshTick,
            ) { songs, youtubeIds, _ -> songs to youtubeIds }
                .onStart { registerObserver() }
                .conflate()
                .transform { (songs, youtubeIds) ->
                    emit(DownloadedTracks(files() + youtubeTracks(songs, youtubeIds)))
                    delay(REFRESH_INTERVAL_MS)
                }.stateIn(scope, SharingStarted.Lazily, null)

        suspend fun current(): DownloadedTracks = tracks.filterNotNull().first()

        private fun youtubeTracks(songs: List<Song>, youtubeIds: Set<String>): List<DownloadedTrack> =
            songs.filter { it.song.id in youtubeIds }.map { song ->
                DownloadedTrack(
                    title = song.song.title,
                    artist = song.artists.joinToString { it.name },
                    durationSec = song.song.duration.takeIf { it > 0 },
                    album = song.song.albumName.orEmpty(),
                    youtubeId = song.song.id,
                )
            }

        private suspend fun files(): List<DownloadedTrack> {
            val fromMediaStore =
                try {
                    queryFiles(
                        (
                            listOf(
                                "Music/${DownloadStorage.ROOT_DIR}/",
                                "Music/${DownloadStorage.LEGACY_ROOT_DIR}/",
                                "Music/ZeroMusic/",
                                "Download/Música Yuma/",
                            ) + DownloadStorage.LEGACY_DOWNLOAD_ROOTS + listOfNotNull(chosenFolder())
                        ).distinct(),
                    )
                } catch (error: SecurityException) {
                    Timber.tag(TAG).w(error, "Sem acesso aos arquivos baixados")
                    emptyList()
                } catch (error: RuntimeException) {
                    Timber.tag(TAG).w(error, "Não deu para listar os arquivos baixados")
                    emptyList()
                }
            val fromSaf = querySafFiles()
            if (fromSaf.isEmpty()) return fromMediaStore
            val knownKeys =
                fromMediaStore.mapTo(HashSet()) { t ->
                    "${DownloadedTracks.titleKey(t.title)}|${t.sizeBytes}|${t.codec.orEmpty()}"
                }
            val merged = ArrayList<DownloadedTrack>(fromMediaStore.size + fromSaf.size)
            merged.addAll(fromMediaStore)
            for (t in fromSaf) {
                val key = "${DownloadedTracks.titleKey(t.title)}|${t.sizeBytes}|${t.codec.orEmpty()}"
                if (knownKeys.add(key)) merged.add(t)
            }
            return merged
        }

        /**
         * Varre a pasta SAF escolhida pelo usuário usando [DocumentsContract.buildChildDocumentsUriUsingTree]
         * (1 consulta IPC por subpasta em vez de 6 IPCs por arquivo no DocumentFile), sendo dezenas de
         * vezes mais rápido em bibliotecas grandes no cartão SD / armazenamento externo.
         */
        private suspend fun querySafFiles(): List<DownloadedTrack> {
            val treeUriStr = context.dataStore.getAsync(DownloadLocationUriKey, "").takeIf(String::isNotEmpty) ?: return emptyList()
            val treeUri = runCatching { treeUriStr.toUri() }.getOrNull() ?: return emptyList()
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
            val fallbackArtist = context.getString(re.muwmix.yuma.R.string.unknown_artist)
            val projection =
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                )
            val out = ArrayList<DownloadedTrack>()
            fun walk(parentDocId: String, pathParts: List<String>, depth: Int) {
                if (depth > 4) return
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                runCatching {
                    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                        val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        if (idCol < 0 || nameCol < 0 || mimeCol < 0) return@use
                        while (cursor.moveToNext()) {
                            val docId = cursor.getString(idCol) ?: continue
                            val name = cursor.getString(nameCol) ?: continue
                            val mime = cursor.getString(mimeCol).orEmpty()
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                if (name == "_Revisar (Zero Player)") continue
                                walk(docId, pathParts + name, depth + 1)
                            } else {
                                val codec = name.substringAfterLast('.', "").lowercase()
                                if (codec !in PLAYABLE_FILES) continue
                                val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                                if (size < LibraryCheck.MIN_AUDIO_BYTES) continue
                                val modified = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol).coerceAtLeast(0L) else 0L
                                val artist = pathParts.getOrNull(0).orEmpty().ifBlank { fallbackArtist }
                                val album = pathParts.getOrNull(1).orEmpty()
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                out += DownloadedTrack(
                                    title = name.substringBeforeLast('.'),
                                    artist = artist,
                                    album = album,
                                    durationSec = null,
                                    sizeBytes = size,
                                    uri = docUri,
                                    codec = codec,
                                    dateModifiedMs = modified,
                                )
                            }
                        }
                    }
                }.onFailure { Timber.tag(TAG).w(it, "Falha ao varrer pasta SAF no catálogo") }
            }
            walk(rootDocId, emptyList(), 0)
            return out
        }

        /** Caminho da pasta escolhida pelo usuário, quando ela fica no armazenamento que o Android indexa. */
        private suspend fun chosenFolder(): String? {
            val tree = context.dataStore.getAsync(DownloadLocationUriKey, "").takeIf(String::isNotEmpty)?.toUri() ?: return null
            val path = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull()?.substringAfter(':', "").orEmpty()
            return path.trim('/').takeIf(String::isNotEmpty)?.plus("/")
        }

        private fun queryFiles(roots: List<String>): List<DownloadedTrack> {
            val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val collection =
                if (modern) {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                } else {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                }

            @Suppress("DEPRECATION")
            val pathColumn = if (modern) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
            val fallbackArtist = context.getString(re.muwmix.yuma.R.string.unknown_artist)
            val found = ArrayList<DownloadedTrack>()
            context.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.Audio.Media.DURATION,
                    pathColumn,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                ),
                roots.joinToString(" OR ") { "$pathColumn LIKE ?" },
                roots.map { if (modern) "$it%" else "%/$it%" }.toTypedArray(),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1) ?: continue
                    val path = cursor.getString(4) ?: continue
                    if (path.contains("/_Revisar (Zero Player)/")) continue
                    val tagArtist = cursor.getString(5)?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    val tagAlbum = cursor.getString(6)?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    val tagTitle = cursor.getString(7)?.takeIf { it.isNotBlank() }
                    // <pasta>/<Artista>/<Álbum>/<Título>.<ext>, com fallback para tags MediaStore em pastas planas.
                    val root = roots.filter { if (modern) path.startsWith(it, ignoreCase = true) else "/$it" in path }.maxByOrNull { it.length } ?: continue
                    val folders = (if (modern) path.substring(root.length) else path.substringAfter(root)).split('/')
                    val folderArtist = folders.first().takeIf { folders.size > 1 }.orEmpty()
                    val artist = folderArtist.ifBlank { tagArtist.orEmpty() }.ifBlank { fallbackArtist }
                    val album = folders.getOrNull(1).takeIf { folders.size > 2 }.orEmpty().ifBlank { tagAlbum.orEmpty() }
                    val codec = name.substringAfterLast('.', "").lowercase()
                    if (codec !in PLAYABLE_FILES) continue
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                    val fileTitle = name.substringBeforeLast('.')
                    val effectiveTitle = tagTitle?.takeIf { it.isNotBlank() } ?: fileTitle
                    found +=
                        DownloadedTrack(
                            title = effectiveTitle,
                            artist = artist,
                            album = album,
                            durationSec = cursor.getLong(3).takeIf { it > 0L }?.let { ((it + 500L) / 1000L).toInt() },
                            sizeBytes = cursor.getLong(2),
                            uri = uri,
                            codec = codec,
                            alternateTitle = fileTitle.takeIf { !it.equals(effectiveTitle, ignoreCase = true) },
                            dateModifiedMs = cursor.getLong(8).takeIf { it > 0L }?.times(1000L) ?: 0L,
                        )
                }
            }
            return found
        }

        private companion object {
            const val TAG = "DownloadedTracks"
            const val REFRESH_INTERVAL_MS = 2_000L
            const val OBSERVER_DEBOUNCE_MS = 1_000L
            const val RECONCILE_MIN_INTERVAL_MS = 5 * 60_000L
            val PLAYABLE_FILES = setOf("flac", "mp3", "m4a", "ogg", "opus", "wav", "aac")

        }
    }

@EntryPoint
@InstallIn(SingletonComponent::class)
interface DownloadedTrackCatalogEntryPoint {
    fun downloadedTrackCatalog(): DownloadedTrackCatalog
}
