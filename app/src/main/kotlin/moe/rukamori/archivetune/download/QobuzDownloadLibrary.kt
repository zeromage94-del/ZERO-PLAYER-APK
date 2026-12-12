package moe.rukamori.archivetune.download

import android.net.Uri
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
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
class QobuzDownloadLibrary @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MusicDatabase,
    private val downloadUtil: DownloadUtil,
) {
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

    /** Apaga os arquivos e tira a marca de "baixada" (some da seção). */
    suspend fun remove(items: Collection<QobuzDownloadedItem>) {
        for (item in items) {
            FlacDownloader.deleteFlac(context, item.songId, item.title, item.artist, item.album)
            cache.remove(item.songId)
        }
        database.withTransaction {
            for (item in items) {
                getSongByIdBlocking(item.songId)?.song?.let { update(it.copy(dateDownload = null)) }
            }
        }
    }
}
