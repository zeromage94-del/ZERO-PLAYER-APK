package moe.rukamori.archivetune.ui.screens.playlist.spotify

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.spotify.MatchPriority
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import timber.log.Timber
import java.util.concurrent.atomic.AtomicInteger

/** Resultado de "Baixar playlist" numa playlist do Spotify. */
data class SpotifyPlaylistDownloadResult(
    val queued: Int,
    val notFound: Int,
    val alreadyDownloaded: Int = 0,
)

/**
 * Baixa uma playlist do Spotify direto da tela dela.
 *
 * Cada faixa é procurada no YouTube Music com o mesmo casamento usado para tocar (título, artista,
 * duração e versão explícita), salva na biblioteca e enviada para a fila de downloads assim que é
 * encontrada. As buscas rodam em paralelo (limitadas pelo [SpotifyPlaybackResolver]); faixas sem
 * correspondência confiável são contadas como "não encontradas", nunca trocadas por outra música, e
 * faixas que já estão baixadas não são baixadas de novo.
 */
object SpotifyPlaylistDownload {
    suspend fun start(
        context: Context,
        database: MusicDatabase,
        tracks: List<SpotifyTrack>,
        alreadyDownloadedIds: Set<String> = emptySet(),
        // Com a fonte FLAC e o Qobuz configurados, cada faixa vai para o download FLAC (Qobuz);
        // o worker FLAC pula sozinho o que já está baixado com qualidade suficiente.
        asFlac: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): SpotifyPlaylistDownloadResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val unique = tracks.distinctBy { it.id }
        val queued = AtomicInteger(0)
        val notFound = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val done = AtomicInteger(0)
        val queuedIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        coroutineScope {
            unique.map { track ->
                async {
                    val metadata = try {
                        SpotifyPlaybackResolver.resolveToMetadata(track, database, MatchPriority.USER_BATCH)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        Timber.w(error, "Falha ao procurar faixa do Spotify para download")
                        null
                    }
                    when {
                        metadata == null -> notFound.incrementAndGet()
                        !queuedIds.add(metadata.id) -> skipped.incrementAndGet()
                        asFlac -> {
                            database.transaction { insert(metadata) }
                            FlacDownloader.downloadFlac(
                                appContext,
                                metadata.id,
                                metadata.title,
                                metadata.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", "),
                                metadata.album?.title.orEmpty(),
                            )
                            queued.incrementAndGet()
                        }
                        metadata.id in alreadyDownloadedIds -> skipped.incrementAndGet()
                        else -> {
                            database.transaction { insert(metadata) }
                            val request = DownloadRequest
                                .Builder(metadata.id, metadata.id.toUri())
                                .setCustomCacheKey(metadata.id)
                                .setData(metadata.title.toByteArray())
                                .build()
                            DownloadService.sendAddDownload(appContext, ExoDownloadService::class.java, request, false)
                            queued.incrementAndGet()
                        }
                    }
                    val finished = done.incrementAndGet()
                    withContext(Dispatchers.Main) { onProgress(finished, unique.size) }
                }
            }.awaitAll()
        }
        SpotifyPlaylistDownloadResult(
            queued = queued.get(),
            notFound = notFound.get(),
            alreadyDownloaded = skipped.get(),
        )
    }
}
