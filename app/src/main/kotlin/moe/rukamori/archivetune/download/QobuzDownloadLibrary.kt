package moe.rukamori.archivetune.download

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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Song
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
        combine(database.downloadedSongs(), downloadUtil.completedDownloadIds) { songs, youtubeIds ->
            songs.filter { it.song.id !in youtubeIds }
        }.distinctUntilChanged()
            .mapLatest { songs -> songs.mapNotNull { resolve(it) } }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    private suspend fun resolve(song: Song): QobuzDownloadedItem? {
        val key = song.song.id
        val stamp = song.song.dateDownload
        cache[key]?.let { (cachedStamp, item) -> if (cachedStamp == stamp) return item }
        val artist = song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
        val album = song.song.albumName.orEmpty()
        val local = FlacDownloader.findHealthyLocalAudio(context, song.song.title, artist, album)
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
