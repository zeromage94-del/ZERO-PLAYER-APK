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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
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

/** Selo de qualidade do arquivo: "FLAC 24-bit", "FLAC 16-bit" ou "MP3 320". */
fun qobuzBadge(codec: String, bitsPerSample: Int?): String =
    when {
        codec.equals("flac", ignoreCase = true) && bitsPerSample != null -> "FLAC $bitsPerSample-bit"
        codec.equals("flac", ignoreCase = true) -> "FLAC"
        else -> "MP3 320"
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
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        database: MusicDatabase,
        downloadUtil: DownloadUtil,
    ) : this(context, database, downloadUtil, AndroidQobuzFileOps(context))

    private val cache = ConcurrentHashMap<String, Pair<LocalDateTime?, QobuzDownloadedItem?>>()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observe(): Flow<List<QobuzDownloadedItem>> =
        combine(database.downloadedSongs(), database.localSongs(), downloadUtil.completedDownloadIds) { songs, localSongs, youtubeIds ->
            // Arquivos FLAC/MP3 do aparelho entram também, mesmo sem a marca de baixado (pastas de
            // downloads antigos ou de outro app), para a seção listar tudo que Arquivos locais lista.
            val downloadedIds = songs.mapTo(HashSet()) { it.song.id }
            songs.filter { it.song.id !in youtubeIds } + localSongs.filter { it.song.id !in downloadedIds }
        }.distinctUntilChanged()
            .mapLatest { songs ->
                // Arquivos locais primeiro: a entrada sincronizada acha o arquivo por outro caminho (pasta,
                // não content://), então o URI não a casa com o arquivo local e a faixa aparecia duas vezes.
                val ordered = songs.sortedBy { if (it.song.isLocal) 0 else 1 }
                val seenUris = HashSet<String>()
                val seenTracks = HashSet<String>()
                ordered.mapNotNull { song ->
                    val resolved = resolve(song) ?: return@mapNotNull null
                    val uriKey = resolved.fileUri?.toString()
                    val trackKey = "${resolved.title.trim().lowercase()}|${resolved.artist.trim().lowercase()}"
                    if (uriKey != null && !seenUris.add(uriKey)) return@mapNotNull null
                    // Cópias locais da mesma faixa em pastas diferentes continuam visíveis: são arquivos
                    // distintos e o botão de duplicatas é quem decide qual apagar. A entrada sincronizada
                    // some quando já há um arquivo local com o mesmo título e artista.
                    if (song.song.isLocal) {
                        seenTracks.add(trackKey)
                    } else if (resolved.title.isNotBlank() && !seenTracks.add(trackKey)) {
                        return@mapNotNull null
                    }
                    resolved
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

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
                (local.bitsPerSample != null && existing.bitsPerSample != local.bitsPerSample) ||
                (localRate != null && existing.sampleRate != localRate)
        if (!needsUpdate) return
        val estimatedBitrate =
            if (local.sizeBytes > 0L && song.song.duration > 0) {
                ((local.sizeBytes * 8L) / song.song.duration).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else {
                existing?.bitrate ?: 0
            }
        runCatching {
            database.withTransaction {
                upsert(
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
                        playbackUrl = existing?.playbackUrl,
                        bitsPerSample = local.bitsPerSample ?: existing?.bitsPerSample,
                    ),
                )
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
                confirmedRemovedIds += item.songId
            }
        }
        if (confirmedRemovedIds.isNotEmpty()) {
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
