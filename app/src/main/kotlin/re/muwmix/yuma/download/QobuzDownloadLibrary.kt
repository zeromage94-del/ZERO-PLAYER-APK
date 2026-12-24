package re.muwmix.yuma.download

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.playback.resolvers.LOCAL_FILE_PLAYBACK_URL
import re.muwmix.yuma.playback.resolvers.formatIdForSource
import re.muwmix.yuma.utils.isLocalMediaId
import java.time.LocalDateTime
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

/** Selo de qualidade do arquivo offline: "FLAC 24-bit · Offline", "FLAC 16-bit · Offline", "FLAC Offline" ou "MP3 320 · Offline". */
fun qobuzBadge(codec: String, bitsPerSample: Int?): String =
    when {
        codec.equals("flac", ignoreCase = true) && bitsPerSample != null -> "FLAC $bitsPerSample-bit · Offline"
        codec.equals("flac", ignoreCase = true) -> "FLAC Offline"
        else -> "MP3 320 · Offline"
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
 * Downloads FLAC/MP3 do Qobuz para a tela Downloads: músicas marcadas como baixadas que não são
 * downloads do YouTube Music e cujo arquivo existe (pasta padrão, legada ou SAF). O arquivo é lido
 * uma vez por faixa (cache por id + data do download).
 */
@Singleton
class QobuzDownloadLibrary internal constructor(
    private val context: Context,
    private val database: MusicDatabase,
    private val downloadUtil: DownloadUtil,
    private val fileOps: QobuzFileOps,
    private val fileChanges: Flow<Long> = flowOf(0L),
    private val catalogTracks: Flow<DownloadedTracks?> = flowOf(null),
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        database: MusicDatabase,
        downloadUtil: DownloadUtil,
        catalog: DownloadedTrackCatalog,
    ) : this(context, database, downloadUtil, AndroidQobuzFileOps(context), catalog.changes, catalog.tracks)

    private val cache = ConcurrentHashMap<String, Pair<LocalDateTime?, QobuzDownloadedItem?>>()
    private val catalogCache = ConcurrentHashMap<String, QobuzDownloadedItem?>()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observe(): Flow<List<QobuzDownloadedItem>> =
        combine(
            database.downloadedSongs(),
            database.localSongs(),
            downloadUtil.completedDownloadIds,
            // Arquivo apagado fora do app não muda o banco: sem descartar o cache, a faixa morta continuava clicável.
            fileChanges.distinctUntilChanged().onEach {
                cache.clear()
                catalogCache.clear()
            },
            catalogTracks,
        ) { songs, localSongs, _, tick, catalog ->
            // Inclui todas as faixas com download registrado (mesmo que também tenham cópia antiga no
            // YouTube) + arquivos locais + catálogo em disco para manter contagem 100% unificada.
            val downloadedIds = songs.mapTo(HashSet()) { it.song.id }
            Triple(songs + localSongs.filter { it.song.id !in downloadedIds }, tick, catalog)
        }.distinctUntilChanged()
            .mapLatest { (songs, _, catalog) ->
                // Arquivos locais primeiro na deduplicação, depois inclui arquivos órfãos do disco,
                // e ordena do download mais recente ao mais antigo.
                val ordered = songs.sortedBy { if (it.song.isLocal) 0 else 1 }
                val fromDb = ordered.mapNotNull { resolve(it) }
                val knownUris = fromDb.mapNotNullTo(HashSet()) { it.fileUri?.toString()?.let(LibraryCheck::canonicalMediaKey) }
                val fromCatalog =
                    catalog?.localFiles.orEmpty().mapNotNull { track ->
                        val uri = track.uri ?: return@mapNotNull null
                        val codec = track.codec?.lowercase() ?: return@mapNotNull null
                        if (codec != "flac" && codec != "mp3") return@mapNotNull null
                        if (LibraryCheck.canonicalMediaKey(uri.toString()) in knownUris) return@mapNotNull null
                        resolveCatalogTrack(track, uri, codec)
                    }
                dedupeDownloadedItems(fromDb + fromCatalog)
                    .sortedByDescending { it.downloadedAtMs }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    private fun resolveCatalogTrack(
        track: DownloadedTrack,
        uri: Uri,
        codec: String,
    ): QobuzDownloadedItem? {
        val key = uri.toString()
        if (catalogCache.containsKey(key)) return catalogCache[key]
        val bitsPerSample: Int? =
            if (codec == "flac") {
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
                if (!LibraryCheck.isHealthy(track.sizeBytes, header)) {
                    catalogCache[key] = null
                    return null
                }
                LibraryCheck.parseStreamInfo(header)?.bitsPerSample
            } else {
                if (track.sizeBytes < LibraryCheck.MIN_AUDIO_BYTES) {
                    catalogCache[key] = null
                    return null
                }
                null
            }
        val item =
            QobuzDownloadedItem(
                songId = key,
                title = track.title,
                artist = track.artist,
                album = track.album,
                thumbnailUrl = null,
                badge = qobuzBadge(codec, bitsPerSample),
                sizeBytes = track.sizeBytes,
                fileUri = uri,
                durationSec = (track.durationSec ?: 0).coerceAtLeast(0),
                qualityRank = LibraryCheck.qualityRank(codec, bitsPerSample),
                downloadedAtMs = track.dateModifiedMs,
            )
        catalogCache[key] = item
        return item
    }

    private suspend fun resolve(song: Song): QobuzDownloadedItem? {
        val key = song.song.id
        val stamp = song.song.dateDownload
        cache[key]?.let { (cachedStamp, item) -> if (cachedStamp == stamp) return item }
        val artist = song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
        val album = song.song.albumName.orEmpty()
        val local =
            if (song.song.isLocal && song.song.dateDownload == null) {
                // Arquivo do aparelho sem marca de baixado: só o próprio URI, sem busca por título.
                resolveDirectLocalUri(song)
            } else if (song.song.isLocal && song.song.id.startsWith("content://")) {
                resolveDirectLocalUri(song)
                    ?: FlacDownloader.findHealthyLocalAudio(context, song.song.title, artist, album)
            } else {
                FlacDownloader.findHealthyLocalAudio(context, song.song.title, artist, album)
                    ?: resolveDirectLocalUri(song)
            }
        if (local != null) {
            persistLocalFormatIfNeeded(song, local)
        }
        val downloadedAtMs =
            song.song.dateDownload
                ?.atZone(java.time.ZoneId.systemDefault())
                ?.toInstant()
                ?.toEpochMilli()
                ?: song.song.inLibrary
                    ?.atZone(java.time.ZoneId.systemDefault())
                    ?.toInstant()
                    ?.toEpochMilli()
                ?: 0L
        val item = local?.let {
            QobuzDownloadedItem(
                songId = key,
                title = song.song.title,
                artist = artist,
                album = album,
                thumbnailUrl = song.song.thumbnailUrl,
                badge = qobuzBadge(it.codec, it.bitsPerSample),
                sizeBytes = it.sizeBytes,
                fileUri = it.uri,
                durationSec = song.song.duration.coerceAtLeast(0),
                qualityRank = LibraryCheck.qualityRank(it.codec, it.bitsPerSample),
                downloadedAtMs = downloadedAtMs,
            )
        }
        cache[key] = stamp to item
        return item
    }

    private fun resolveDirectLocalUri(song: Song): FlacDownloader.LocalAudioMatch? {
        if (!song.song.isLocal || !song.song.id.startsWith("content://")) return null
        val uri = runCatching { Uri.parse(song.song.id) }.getOrNull() ?: return null
        val fmt = song.format ?: return null
        val isFlac = fmt.mimeType.contains("flac", ignoreCase = true) || fmt.codecs.contains("flac", ignoreCase = true)
        val isMp3 = fmt.mimeType.contains("mpeg", ignoreCase = true) || fmt.codecs.equals("mp3", ignoreCase = true)
        if (!isFlac && !isMp3) return null
        if (!FlacDownloader.uriExists(context, uri)) return null
        return FlacDownloader.LocalAudioMatch(
            uri = uri,
            codec = if (isFlac) "flac" else "mp3",
            bitsPerSample = fmt.bitsPerSample,
            sampleRateHz = fmt.sampleRate ?: 44100,
            sizeBytes = fmt.contentLength,
        )
    }

    /**
     * Garante que cada faixa FLAC/MP3 baixada tenha FormatEntity real no Room (sampleRate,
     * bitsPerSample, mimeType) para que Playlists Inteligentes (Hi-Res / FLAC Offline) e badges
     * reconheçam imediatamente todas as faixas.
     */
    private suspend fun persistLocalFormatIfNeeded(
        song: Song,
        local: FlacDownloader.LocalAudioMatch,
    ) {
        val targetMime = if (local.codec.equals("flac", ignoreCase = true)) "audio/flac" else "audio/mpeg"
        val targetCodec = if (local.codec.equals("flac", ignoreCase = true)) "flac" else "mp3"
        val existing = song.format ?: runCatching { database.format(song.song.id).first() }.getOrNull()
        val localRate = local.sampleRateHz?.takeIf { it > 0 }
        val needsUpdate =
            existing == null ||
                !existing.mimeType.equals(targetMime, ignoreCase = true) ||
                existing.playbackUrl != LOCAL_FILE_PLAYBACK_URL ||
                (local.bitsPerSample != null && existing.bitsPerSample != local.bitsPerSample) ||
                (localRate != null && existing.sampleRate != localRate)
        if (!needsUpdate) return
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
        runCatching {
            database.withTransaction {
                upsert(baseFormat)
                if (!song.song.id.isLocalMediaId()) {
                    upsert(baseFormat.copy(id = formatIdForSource(song.song.id, PlaybackSource.FLAC), itag = 0))
                }
            }
        }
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
                    cache.remove(item.songId)
                    item.fileUri?.toString()?.let { catalogCache.remove(it) }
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
                cache.remove(item.songId)
                item.fileUri?.toString()?.let { catalogCache.remove(it) }
                confirmedRemovedIds += item.songId
            }
        }
        if (confirmedRemovedIds.isNotEmpty()) {
            InFlightDownloads.shared.clear()
            clearDownloadFlag(confirmedRemovedIds)
        }
        return confirmedRemovedIds
    }

    private suspend fun clearDownloadFlag(songIds: Collection<String>) {
        database.withTransaction {
            for (songId in songIds) {
                getSongByIdBlocking(songId)?.song?.let { update(it.copy(dateDownload = null)) }
            }
        }
    }
}
