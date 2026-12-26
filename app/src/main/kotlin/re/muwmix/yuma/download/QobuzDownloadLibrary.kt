package re.muwmix.yuma.download

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.playback.resolvers.LOCAL_FILE_PLAYBACK_URL
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.playback.resolvers.formatIdForSource
import re.muwmix.yuma.utils.isLocalMediaId
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Uma faixa baixada do Qobuz (FLAC ou MP3 320) que existe de verdade no aparelho. */
data class QobuzDownloadedItem(
    val songId: String,
    val title: String,
    val artist: String,
    val album: String,
    val thumbnailUrl: String?,
    val badge: String,
    val sizeBytes: Long,
    /** Arquivo no aparelho: de onde sai a capa embutida quando não há uma no banco. */
    val fileUri: Uri? = null,
    /** Duração em segundos (0 = desconhecida), para não fundir versões diferentes com o mesmo nome. */
    val durationSec: Int = 0,
    /** [LibraryCheck.qualityRank] do arquivo: entre cópias da mesma faixa fica a de maior valor. */
    val qualityRank: Int = 0,
    /** Instante aproximado do download (ms desde epoch) para listar mais recentes primeiro. */
    val downloadedAtMs: Long = 0L,
    /** Especificações reais do arquivo para o diálogo "Detalhes do arquivo". */
    val codec: String? = null,
    val sampleRateHz: Int? = null,
    val bitsPerSample: Int? = null,
    val bitrateBps: Int? = null,
)

/** Resultado real da exclusão de downloads Qobuz, preservando integridade sob Scoped Storage. */
data class QobuzRemovalResult(
    val removedIds: List<String> = emptyList(),
    val pendingDeleteUris: List<Uri> = emptyList(),
    val pendingItems: List<QobuzDownloadedItem> = emptyList(),
    val failedIds: List<String> = emptyList(),
) {
    val hasPendingSystemDelete: Boolean get() = pendingDeleteUris.isNotEmpty()
}

internal interface QobuzFileOps {
    suspend fun deleteTrack(item: QobuzDownloadedItem): FlacDownloader.DeleteFlacOutcome
    suspend fun stillExists(item: QobuzDownloadedItem): Boolean
    fun createDeleteRequest(uris: List<Uri>): IntentSender?
}

private class AndroidQobuzFileOps(private val context: Context) : QobuzFileOps {
    override suspend fun deleteTrack(item: QobuzDownloadedItem): FlacDownloader.DeleteFlacOutcome =
        FlacDownloader.deleteFlacResult(
            context = context,
            songId = item.songId,
            title = item.title,
            artist = item.artist,
            album = item.album,
            fileUri = item.fileUri,
        )

    override suspend fun stillExists(item: QobuzDownloadedItem): Boolean =
        withContext(Dispatchers.IO) {
            if (item.fileUri != null && FlacDownloader.uriExists(context, item.fileUri)) {
                return@withContext true
            }
            FlacDownloader.findHealthyLocalAudio(context, item.title, item.artist, item.album) != null
        }

    override fun createDeleteRequest(uris: List<Uri>): IntentSender? {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return MediaStore.createDeleteRequest(
            context.contentResolver,
            uris.distinct().take(MAX_PER_REQUEST),
        ).intentSender
    }

    private companion object {
        const val MAX_PER_REQUEST = 2_000
    }
}

/** Selo de qualidade do arquivo offline: "FLAC 24-bit · Offline", "FLAC 16-bit · Offline", "FLAC Offline", "MP3 320 · Offline" ou codec local. */
fun qobuzBadge(codec: String, bitsPerSample: Int?): String =
    when {
        codec.equals("flac", ignoreCase = true) && bitsPerSample != null -> "FLAC $bitsPerSample-bit · Offline"
        codec.equals("flac", ignoreCase = true) -> "FLAC Offline"
        codec.equals("mp3", ignoreCase = true) -> "MP3 320 · Offline"
        codec.equals("alac", ignoreCase = true) -> "ALAC Offline"
        codec.equals("wav", ignoreCase = true) -> "WAV Offline"
        codec.equals("opus", ignoreCase = true) -> "OPUS Offline"
        codec.equals("aac", ignoreCase = true) || codec.equals("m4a", ignoreCase = true) -> "AAC · Offline"
        codec.equals("ogg", ignoreCase = true) -> "OGG Offline"
        else -> "Offline"
    }

internal fun mimeForCodec(codec: String): String =
    when (codec.lowercase(Locale.ROOT)) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        "m4a", "aac", "alac" -> "audio/mp4"
        "opus" -> "audio/opus"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        else -> "audio/*"
    }

/**
 * Uma entrada por faixa na tela Downloads. O mesmo arquivo com URI `external` e `external_primary`
 * conta uma vez ([LibraryCheck.canonicalMediaKey]); a mesma música em pastas diferentes
 * (Music/ZeroPlayer, Music/YumaPlayer, Download/Zeroplayer) também, ficando a cópia de melhor
 * qualidade (FLAC 24-bit > FLAC 16-bit > MP3 320). Durações muito diferentes são versões distintas.
 */
internal fun dedupeDownloadedItems(items: List<QobuzDownloadedItem>): List<QobuzDownloadedItem> {
    val seenFiles = HashSet<String>()
    val kept = ArrayList<QobuzDownloadedItem?>()
    val byTrack = HashMap<String, MutableList<Int>>()
    for (item in items) {
        val fileKey = item.fileUri?.toString()?.let(LibraryCheck::canonicalMediaKey)
        if (fileKey != null && !seenFiles.add(fileKey)) continue
        val trackKey =
            LibraryCheck.trackIdentity(item.title, item.artist)
                ?: item.title.trim().lowercase().takeIf(String::isNotEmpty)?.let { it + "|" + item.artist.trim().lowercase() }
        if (trackKey == null) {
            kept += item
            continue
        }
        val slots = byTrack.getOrPut(trackKey) { ArrayList() }
        val same = slots.firstOrNull { idx -> kept[idx]?.let { LibraryCheck.durationsMatch(it.durationSec, item.durationSec) } == true }
        if (same == null) {
            slots += kept.size
            kept += item
        } else {
            val prev = kept[same]
            val newestAt = maxOf(prev?.downloadedAtMs ?: 0L, item.downloadedAtMs)
            if (item.qualityRank > (prev?.qualityRank ?: 0)) {
                kept[same] = item.copy(downloadedAtMs = newestAt)
            } else if (prev != null && newestAt > prev.downloadedAtMs) {
                kept[same] = prev.copy(downloadedAtMs = newestAt)
            }
        }
    }
    return kept.filterNotNull()
}

/**
 * Downloads FLAC/MP3 e arquivos offline para a tela Downloads.
 *
 * Otimizado para abertura instantânea:
 * - Usa 1 única consulta em lote ao MediaStore (`_ID`, `SIZE`, `DATE_MODIFIED`) + catálogo em memória
 *   ([DownloadedTrackCatalog]), eliminando milhares de IPCs/leituras SAF por música;
 * - Mantém cache de cabeçalhos FLAC indexado por `(canonicalUri|size|mtime)` que nunca é limpo à toa;
 * - Grava [FormatEntity] faltantes em 1 única transação assíncrona fora do `mapLatest`, impedindo que
 *   invalidações do Room cancelem e reiniciem o carregamento da lista;
 * - Compartilha o último snapshot em memória no singleton para que reabrir Downloads seja 0 ms.
 */
@Singleton
class QobuzDownloadLibrary internal constructor(
    private val context: Context,
    private val database: MusicDatabase,
    private val downloadUtil: DownloadUtil,
    private val fileOps: QobuzFileOps,
    private val fileChanges: Flow<Long> = flowOf(0L),
    private val catalogTracks: Flow<DownloadedTracks?> = flowOf(null),
    private val shareWarmStream: Boolean = false,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        database: MusicDatabase,
        downloadUtil: DownloadUtil,
        catalog: DownloadedTrackCatalog,
    ) : this(context, database, downloadUtil, AndroidQobuzFileOps(context), catalog.changes, catalog.tracks, shareWarmStream = true)

    private data class MediaFileStat(
        val sizeBytes: Long,
        val dateModifiedMs: Long,
        val mimeType: String? = null,
        val displayName: String? = null,
    )

    private data class CachedFlacHeader(
        val healthy: Boolean,
        val bitsPerSample: Int?,
        val sampleRateHz: Int?,
    )

    private data class PendingFormatWrite(
        val songId: String,
        val fingerprint: String,
        val baseFormat: FormatEntity,
        val scopedFormat: FormatEntity?,
    )

    private val libraryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Cache estável de cabeçalho FLAC por `(canonicalUri|size|mtime)`: sobrevive a refreshes enquanto o arquivo não mudar. */
    private val flacHeaderCache = ConcurrentHashMap<String, CachedFlacHeader>()

    /** Evita regravar o mesmo FormatEntity no Room em laço. */
    private val persistedFormatFingerprints = ConcurrentHashMap<String, String>()

    private val sharedObservedItems: Flow<List<QobuzDownloadedItem>> by lazy {
        buildObserveFlow().shareIn(libraryScope, SharingStarted.Lazily, replay = 1)
    }

    fun observe(): Flow<List<QobuzDownloadedItem>> =
        if (shareWarmStream) sharedObservedItems else buildObserveFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun buildObserveFlow(): Flow<List<QobuzDownloadedItem>> =
        combine(
            database.downloadedSongs().distinctUntilChanged(::sameSongStructure),
            database.localSongs().distinctUntilChanged(::sameSongStructure),
            downloadUtil.completedDownloadIds,
            fileChanges.distinctUntilChanged(),
            catalogTracks,
        ) { songs, localSongs, _, tick, catalog ->
            val downloadedIds = songs.mapTo(HashSet(songs.size)) { it.song.id }
            Triple(songs + localSongs.filter { it.song.id !in downloadedIds }, tick, catalog)
        }.mapLatest { (songs, _, catalog) ->
            resolveAllFast(songs, catalog)
        }.distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    private fun resolveAllFast(
        songs: List<Song>,
        catalog: DownloadedTracks?,
    ): List<QobuzDownloadedItem> {
        val mediaStats = queryMediaStoreAudioStats()
        val catalogLocalFiles = catalog?.localFiles.orEmpty()
        val catalogByCanonicalUri = HashMap<String, DownloadedTrack>(catalogLocalFiles.size * 2)
        for (track in catalogLocalFiles) {
            val uri = track.uri ?: continue
            catalogByCanonicalUri.putIfAbsent(LibraryCheck.canonicalMediaKey(uri.toString()), track)
        }

        val ordered = songs.sortedBy { if (it.song.isLocal) 0 else 1 }
        val pendingFormats = ArrayList<PendingFormatWrite>()
        val fromDb = ArrayList<QobuzDownloadedItem>(ordered.size)

        for (song in ordered) {
            resolveSongFast(
                song = song,
                mediaStats = mediaStats,
                catalog = catalog,
                catalogByCanonicalUri = catalogByCanonicalUri,
                pendingFormats = pendingFormats,
            )?.let { fromDb += it }
        }

        val knownUris = fromDb.mapNotNullTo(HashSet(fromDb.size * 2)) { it.fileUri?.toString()?.let(LibraryCheck::canonicalMediaKey) }
        val fromCatalog = ArrayList<QobuzDownloadedItem>()
        for (track in catalogLocalFiles) {
            val uri = track.uri ?: continue
            val codec = track.codec?.lowercase(Locale.ROOT) ?: continue
            if (codec !in SUPPORTED_OFFLINE_CODECS) continue
            val canonical = LibraryCheck.canonicalMediaKey(uri.toString())
            if (canonical in knownUris) continue
            resolveCatalogTrackFast(track, uri, canonical, codec, mediaStats)?.let { fromCatalog += it }
        }

        if (pendingFormats.isNotEmpty()) {
            scheduleFormatBatchWrite(pendingFormats)
        }

        return dedupeDownloadedItems(fromDb + fromCatalog)
            .sortedByDescending { it.downloadedAtMs }
    }

    private fun resolveSongFast(
        song: Song,
        mediaStats: Map<Long, MediaFileStat>?,
        catalog: DownloadedTracks?,
        catalogByCanonicalUri: Map<String, DownloadedTrack>,
        pendingFormats: MutableList<PendingFormatWrite>,
    ): QobuzDownloadedItem? {
        val key = song.song.id
        val artist = song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
        val album = song.song.albumName.orEmpty()
        val local =
            if (song.song.isLocal && key.startsWith("content://")) {
                resolveDirectLocalUriFast(song, mediaStats, catalogByCanonicalUri)
            } else {
                resolveDownloadedSongFast(song, artist, album, mediaStats, catalog, catalogByCanonicalUri)
            } ?: return null

        collectFormatUpdateIfNeeded(song, local, pendingFormats)

        val downloadedAtMs =
            song.song.dateDownload
                ?.atZone(ZoneId.systemDefault())
                ?.toInstant()
                ?.toEpochMilli()
                ?: song.song.dateModified
                    ?.atZone(ZoneId.systemDefault())
                    ?.toInstant()
                    ?.toEpochMilli()
                ?: song.song.inLibrary
                    ?.atZone(ZoneId.systemDefault())
                    ?.toInstant()
                    ?.toEpochMilli()
                ?: 0L

        val estimatedBitrateBps =
            song.format?.bitrate?.takeIf { it > 0 }
                ?: if (song.song.duration > 0 && local.sizeBytes > 0L) {
                    ((local.sizeBytes * 8L) / song.song.duration).toInt().takeIf { it > 0 }
                } else {
                    null
                }

        return QobuzDownloadedItem(
            songId = key,
            title = song.song.title,
            artist = artist,
            album = album,
            thumbnailUrl = song.song.thumbnailUrl,
            badge = qobuzBadge(local.codec, local.bitsPerSample),
            sizeBytes = local.sizeBytes,
            fileUri = local.uri,
            durationSec = song.song.duration.coerceAtLeast(0),
            qualityRank = LibraryCheck.qualityRank(local.codec, local.bitsPerSample),
            downloadedAtMs = downloadedAtMs,
            codec = local.codec,
            sampleRateHz = local.sampleRateHz?.takeIf { it > 0 },
            bitsPerSample = local.bitsPerSample,
            bitrateBps = estimatedBitrateBps,
        )
    }

    private fun resolveDirectLocalUriFast(
        song: Song,
        mediaStats: Map<Long, MediaFileStat>?,
        catalogByCanonicalUri: Map<String, DownloadedTrack>,
    ): FlacDownloader.LocalAudioMatch? {
        val uri = runCatching { Uri.parse(song.song.id) }.getOrNull() ?: return null
        val canonical = LibraryCheck.canonicalMediaKey(song.song.id)
        val stat = lookupMediaStat(uri, mediaStats)
        if (mediaStats != null && uri.authority == MediaStore.AUTHORITY) {
            if (stat == null) return null
        } else if (canonical !in catalogByCanonicalUri && !FlacDownloader.uriExists(context, uri)) {
            return null
        }

        val fmt = song.format
        val catalogEntry = catalogByCanonicalUri[canonical]
        val codec =
            resolveCodec(fmt?.mimeType, fmt?.codecs, catalogEntry?.codec, stat?.mimeType, stat?.displayName)
                ?: return null
        val sizeBytes = stat?.sizeBytes?.takeIf { it > 0L } ?: fmt?.contentLength?.takeIf { it > 0L } ?: catalogEntry?.sizeBytes ?: 0L
        val dateModifiedMs = stat?.dateModifiedMs ?: catalogEntry?.dateModifiedMs ?: 0L

        val bitsPerSample: Int?
        val sampleRateHz: Int
        if (codec == "flac") {
            if (fmt?.bitsPerSample != null && fmt.bitsPerSample!! > 0) {
                bitsPerSample = fmt.bitsPerSample
                sampleRateHz = fmt.sampleRate ?: 44_100
            } else {
                val header = readCachedFlacHeader(uri, canonical, sizeBytes, dateModifiedMs)
                bitsPerSample = header.bitsPerSample
                sampleRateHz = header.sampleRateHz ?: fmt?.sampleRate ?: 44_100
            }
        } else {
            bitsPerSample = fmt?.bitsPerSample
            sampleRateHz = fmt?.sampleRate ?: 44_100
        }

        return FlacDownloader.LocalAudioMatch(
            uri = uri,
            codec = codec,
            bitsPerSample = bitsPerSample,
            sampleRateHz = sampleRateHz,
            sizeBytes = sizeBytes,
        )
    }

    private fun resolveDownloadedSongFast(
        song: Song,
        artist: String,
        album: String,
        mediaStats: Map<Long, MediaFileStat>?,
        catalog: DownloadedTracks?,
        catalogByCanonicalUri: Map<String, DownloadedTrack>,
    ): FlacDownloader.LocalAudioMatch? {
        // 1) Índice Local-First (O(1) em memória/prefs, validado em O(1) contra MediaStore/catálogo).
        val stored = LocalAudioIndex.peekStored(context, song.song.id)
        if (stored != null && isUriAliveFast(stored.uri, mediaStats, catalogByCanonicalUri)) {
            return stored
        }
        // 2) Catálogo em memória (O(1) por título/artista/duração/álbum — cobre MediaStore + SAF sem IPC por música).
        val track =
            catalog?.find(
                title = song.song.title,
                artist = artist,
                durationSec = song.song.duration.takeIf { it > 0 },
                album = album.takeIf(String::isNotBlank),
                accept = { it.uri != null },
            ) ?: return null
        val uri = track.uri ?: return null
        val canonical = LibraryCheck.canonicalMediaKey(uri.toString())
        val codec = track.codec?.lowercase(Locale.ROOT)?.takeIf { it in SUPPORTED_OFFLINE_CODECS } ?: return null
        val stat = lookupMediaStat(uri, mediaStats)
        val sizeBytes = stat?.sizeBytes?.takeIf { it > 0L } ?: track.sizeBytes
        val dateModifiedMs = stat?.dateModifiedMs ?: track.dateModifiedMs

        return if (codec == "flac") {
            val fmt = song.format
            if (fmt != null && fmt.bitsPerSample != null && fmt.bitsPerSample!! > 0 && fmt.contentLength == sizeBytes && sizeBytes >= 64 * 1024L) {
                FlacDownloader.LocalAudioMatch(uri, "flac", fmt.bitsPerSample, fmt.sampleRate ?: 44_100, sizeBytes)
            } else {
                val header = readCachedFlacHeader(uri, canonical, sizeBytes, dateModifiedMs)
                if (!header.healthy) return null
                FlacDownloader.LocalAudioMatch(uri, "flac", header.bitsPerSample, header.sampleRateHz ?: 44_100, sizeBytes)
            }
        } else {
            if (sizeBytes < LibraryCheck.MIN_AUDIO_BYTES) return null
            FlacDownloader.LocalAudioMatch(uri, codec, null, 44_100, sizeBytes)
        }
    }

    private fun resolveCatalogTrackFast(
        track: DownloadedTrack,
        uri: Uri,
        canonical: String,
        codec: String,
        mediaStats: Map<Long, MediaFileStat>?,
    ): QobuzDownloadedItem? {
        val stat = lookupMediaStat(uri, mediaStats)
        if (mediaStats != null && uri.authority == MediaStore.AUTHORITY && stat == null) {
            return null
        }
        val sizeBytes = stat?.sizeBytes?.takeIf { it > 0L } ?: track.sizeBytes
        val dateModifiedMs = stat?.dateModifiedMs?.takeIf { it > 0L } ?: track.dateModifiedMs

        var bitsPerSample: Int? = null
        var sampleRateHz: Int? = null
        if (codec == "flac") {
            val header = readCachedFlacHeader(uri, canonical, sizeBytes, dateModifiedMs)
            if (!header.healthy) return null
            bitsPerSample = header.bitsPerSample
            sampleRateHz = header.sampleRateHz
        } else {
            if (sizeBytes < LibraryCheck.MIN_AUDIO_BYTES) return null
        }

        val durationSec = (track.durationSec ?: 0).coerceAtLeast(0)
        val estimatedBitrateBps =
            if (durationSec > 0 && sizeBytes > 0L) {
                ((sizeBytes * 8L) / durationSec).toInt().takeIf { it > 0 }
            } else {
                null
            }

        return QobuzDownloadedItem(
            songId = uri.toString(),
            title = track.title,
            artist = track.artist,
            album = track.album,
            thumbnailUrl = null,
            badge = qobuzBadge(codec, bitsPerSample),
            sizeBytes = sizeBytes,
            fileUri = uri,
            durationSec = durationSec,
            qualityRank = LibraryCheck.qualityRank(codec, bitsPerSample),
            downloadedAtMs = dateModifiedMs,
            codec = codec,
            sampleRateHz = sampleRateHz,
            bitsPerSample = bitsPerSample,
            bitrateBps = estimatedBitrateBps,
        )
    }

    private fun readCachedFlacHeader(
        uri: Uri,
        canonical: String,
        sizeBytes: Long,
        dateModifiedMs: Long,
    ): CachedFlacHeader {
        val cacheKey = "$canonical|$sizeBytes|$dateModifiedMs"
        flacHeaderCache[cacheKey]?.let { return it }
        val header =
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val buf = ByteArray(42)
                    var read = 0
                    while (read < buf.size) {
                        val n = stream.read(buf, read, buf.size - read)
                        if (n <= 0) break
                        read += n
                    }
                    if (read == buf.size) buf else buf.copyOf(read)
                }
            }.getOrNull() ?: ByteArray(0)
        val healthy = LibraryCheck.isHealthy(sizeBytes, header)
        val info = if (healthy) LibraryCheck.parseStreamInfo(header) else null
        return CachedFlacHeader(
            healthy = healthy,
            bitsPerSample = info?.bitsPerSample,
            sampleRateHz = info?.sampleRate,
        ).also { flacHeaderCache[cacheKey] = it }
    }

    private fun isUriAliveFast(
        uri: Uri,
        mediaStats: Map<Long, MediaFileStat>?,
        catalogByCanonicalUri: Map<String, DownloadedTrack>,
    ): Boolean {
        if (mediaStats != null && uri.authority == MediaStore.AUTHORITY) {
            return lookupMediaStat(uri, mediaStats) != null
        }
        val canonical = LibraryCheck.canonicalMediaKey(uri.toString())
        if (canonical in catalogByCanonicalUri) return true
        return FlacDownloader.uriExists(context, uri)
    }

    private fun lookupMediaStat(
        uri: Uri,
        mediaStats: Map<Long, MediaFileStat>?,
    ): MediaFileStat? {
        if (mediaStats == null || uri.authority != MediaStore.AUTHORITY) return null
        val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return null
        return mediaStats[id]
    }

    /** Uma única consulta leve ao MediaStore para validar existência/tamanho/data de milhares de faixas em ~10 ms. */
    private fun queryMediaStoreAudioStats(): Map<Long, MediaFileStat>? =
        runCatching {
            val collection =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                } else {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                }
            val map = HashMap<Long, MediaFileStat>(512)
            context.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val size = cursor.getLong(1).coerceAtLeast(0L)
                    val mtimeMs = cursor.getLong(2).takeIf { it > 0L }?.times(1000L) ?: 0L
                    val mime = if (cursor.isNull(3)) null else cursor.getString(3)
                    val displayName = if (cursor.isNull(4)) null else cursor.getString(4)
                    map[id] = MediaFileStat(size, mtimeMs, mime, displayName)
                }
            } ?: return@runCatching null
            map
        }.getOrNull()

    private fun resolveCodec(
        mimeType: String?,
        codecs: String?,
        catalogCodec: String?,
        mediaStoreMime: String? = null,
        displayName: String? = null,
    ): String? {
        val ext = displayName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        val raw = "${mimeType.orEmpty()} ${codecs.orEmpty()} ${catalogCodec.orEmpty()} ${mediaStoreMime.orEmpty()} $ext".lowercase(Locale.ROOT)
        return when {
            "flac" in raw -> "flac"
            "alac" in raw -> "alac"
            "mp3" in raw || "mpeg" in raw -> "mp3"
            "opus" in raw -> "opus"
            "wav" in raw || "x-wav" in raw -> "wav"
            "aac" in raw || "mp4" in raw || "m4a" in raw -> "m4a"
            "ogg" in raw || "vorbis" in raw -> "ogg"
            else -> null
        }
    }

    private fun collectFormatUpdateIfNeeded(
        song: Song,
        local: FlacDownloader.LocalAudioMatch,
        out: MutableList<PendingFormatWrite>,
    ) {
        val targetMime = mimeForCodec(local.codec)
        val targetCodec = local.codec.lowercase(Locale.ROOT)
        val existing = song.format
        val localRate = local.sampleRateHz?.takeIf { it > 0 }
        val needsUpdate =
            existing == null ||
                !existing.mimeType.equals(targetMime, ignoreCase = true) ||
                existing.playbackUrl != LOCAL_FILE_PLAYBACK_URL ||
                (local.bitsPerSample != null && existing.bitsPerSample != local.bitsPerSample) ||
                (localRate != null && existing.sampleRate != localRate)
        if (!needsUpdate) return

        val fingerprint = "$targetMime|$targetCodec|${local.bitsPerSample}|$localRate|${local.sizeBytes}"
        if (persistedFormatFingerprints[song.song.id] == fingerprint) return

        val estimatedBitrate =
            if (local.sizeBytes > 0L && song.song.duration > 0) {
                ((local.sizeBytes * 8L) / song.song.duration).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                existing?.bitrate ?: 0
            }
        val baseFormat =
            FormatEntity(
                id = song.song.id,
                itag = existing?.itag ?: -1,
                mimeType = targetMime,
                codecs = targetCodec,
                bitrate = estimatedBitrate,
                sampleRate = localRate ?: existing?.sampleRate,
                contentLength = local.sizeBytes.takeIf { it > 0L } ?: existing?.contentLength ?: 0L,
                loudnessDb = existing?.loudnessDb,
                perceptualLoudnessDb = existing?.perceptualLoudnessDb,
                playbackUrl = LOCAL_FILE_PLAYBACK_URL,
                bitsPerSample = local.bitsPerSample ?: existing?.bitsPerSample,
            )
        val scopedFormat =
            if (!song.song.id.isLocalMediaId() && (targetCodec == "flac" || targetCodec == "mp3")) {
                baseFormat.copy(id = formatIdForSource(song.song.id, PlaybackSource.FLAC), itag = 0)
            } else {
                null
            }
        out += PendingFormatWrite(song.song.id, fingerprint, baseFormat, scopedFormat)
    }

    /** Grava todos os FormatEntity faltantes em uma única transação fora do mapLatest (zero loop de cancelamento). */
    private fun scheduleFormatBatchWrite(writes: List<PendingFormatWrite>) {
        val batch =
            writes.filter { write ->
                persistedFormatFingerprints.put(write.songId, write.fingerprint) != write.fingerprint
            }
        if (batch.isEmpty()) return
        libraryScope.launch {
            runCatching {
                database.withTransaction {
                    for (write in batch) {
                        upsert(write.baseFormat)
                        write.scopedFormat?.let { upsert(it) }
                    }
                }
            }
        }
    }

    private fun sameSongStructure(old: List<Song>, new: List<Song>): Boolean {
        if (old.size != new.size) return false
        for (i in old.indices) {
            val a = old[i]
            val b = new[i]
            if (a.song.id != b.song.id ||
                a.song.title != b.song.title ||
                a.song.albumName != b.song.albumName ||
                a.song.thumbnailUrl != b.song.thumbnailUrl ||
                a.song.duration != b.song.duration ||
                a.song.dateDownload != b.song.dateDownload ||
                a.song.dateModified != b.song.dateModified ||
                a.song.isLocal != b.song.isLocal ||
                a.format?.mimeType != b.format?.mimeType ||
                a.format?.codecs != b.format?.codecs ||
                a.format?.bitsPerSample != b.format?.bitsPerSample ||
                a.format?.sampleRate != b.format?.sampleRate ||
                a.format?.contentLength != b.format?.contentLength ||
                a.format?.playbackUrl != b.format?.playbackUrl
            ) {
                return false
            }
        }
        return true
    }

    /**
     * Apaga os arquivos verificando a remoção real. Só limpa `dateDownload = null` no banco para
     * faixas efetivamente removidas; arquivos recusados por Scoped Storage (Android 11+) voltam em
     * [QobuzRemovalResult.pendingDeleteUris] para solicitar exclusão via `MediaStore.createDeleteRequest`.
     */
    suspend fun remove(items: Collection<QobuzDownloadedItem>): QobuzRemovalResult {
        if (items.isEmpty()) return QobuzRemovalResult()
        val removed = ArrayList<QobuzDownloadedItem>()
        val pendingItems = ArrayList<QobuzDownloadedItem>()
        val pendingUris = ArrayList<Uri>()
        val failedIds = ArrayList<String>()

        for (item in items) {
            when (val outcome = fileOps.deleteTrack(item)) {
                is FlacDownloader.DeleteFlacOutcome.Deleted -> {
                    removed += item
                    evictCachedItem(item)
                }
                is FlacDownloader.DeleteFlacOutcome.PendingSystemDelete -> {
                    pendingItems += item
                    pendingUris += outcome.uris
                }
                FlacDownloader.DeleteFlacOutcome.Failed -> {
                    failedIds += item.songId
                }
            }
        }

        if (removed.isNotEmpty()) {
            InFlightDownloads.shared.clear()
            clearDownloadFlag(removed.map { it.songId })
        }

        return QobuzRemovalResult(
            removedIds = removed.map { it.songId },
            pendingDeleteUris = pendingUris.distinct(),
            pendingItems = pendingItems,
            failedIds = failedIds,
        )
    }

    /** Pedido do sistema (Android 11+) para apagar arquivos de instalações anteriores. */
    fun createDeleteRequest(uris: List<Uri>): IntentSender? = fileOps.createDeleteRequest(uris)

    /**
     * Conclui a limpeza no banco após o diálogo do sistema (`MediaStore.createDeleteRequest`),
     * limpando `dateDownload` somente das faixas cujo arquivo não existe mais.
     */
    suspend fun finalizeRemoved(items: Collection<QobuzDownloadedItem>): List<String> {
        if (items.isEmpty()) return emptyList()
        val confirmedRemovedIds = ArrayList<String>()
        for (item in items) {
            if (!fileOps.stillExists(item)) {
                evictCachedItem(item)
                confirmedRemovedIds += item.songId
            }
        }
        if (confirmedRemovedIds.isNotEmpty()) {
            InFlightDownloads.shared.clear()
            clearDownloadFlag(confirmedRemovedIds)
        }
        return confirmedRemovedIds
    }

    private fun evictCachedItem(item: QobuzDownloadedItem) {
        persistedFormatFingerprints.remove(item.songId)
        val canonicalPrefix = item.fileUri?.toString()?.let { "${LibraryCheck.canonicalMediaKey(it)}|" } ?: return
        flacHeaderCache.keys.removeIf { it.startsWith(canonicalPrefix) }
    }

    private suspend fun clearDownloadFlag(songIds: Collection<String>) {
        database.withTransaction {
            for (songId in songIds) {
                getSongByIdBlocking(songId)?.song?.let { update(it.copy(dateDownload = null)) }
            }
        }
    }

    private companion object {
        val SUPPORTED_OFFLINE_CODECS = setOf("flac", "mp3", "m4a", "aac", "opus", "ogg", "wav", "alac")
    }
}
