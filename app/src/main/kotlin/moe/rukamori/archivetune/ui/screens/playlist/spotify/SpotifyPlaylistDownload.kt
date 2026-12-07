package moe.rukamori.archivetune.ui.screens.playlist.spotify

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.spotify.MatchPriority
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import timber.log.Timber

/** Resultado de "Baixar playlist" numa playlist do Spotify. */
data class SpotifyPlaylistDownloadResult(val queued: Int, val notFound: Int)

/**
 * Baixa uma playlist do Spotify direto da tela dela.
 *
 * Cada faixa é procurada no YouTube Music com o mesmo casamento usado para tocar (título, artista,
 * duração e versão explícita), salva na biblioteca e enviada para a fila de downloads. Faixas sem
 * correspondência confiável são contadas como "não encontradas", nunca trocadas por outra música.
 */
object SpotifyPlaylistDownload {
    suspend fun start(
        context: Context,
        database: MusicDatabase,
        tracks: List<SpotifyTrack>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): SpotifyPlaylistDownloadResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val unique = tracks.distinctBy { it.id }
        var queued = 0
        var notFound = 0
        unique.forEachIndexed { index, track ->
            val metadata = try {
                SpotifyPlaybackResolver.resolveToMetadata(track, database, MatchPriority.BACKGROUND)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Timber.w(error, "Falha ao procurar faixa do Spotify para download")
                null
            }
            if (metadata == null) {
                notFound++
            } else {
                database.transaction { insert(metadata) }
                val request = DownloadRequest
                    .Builder(metadata.id, metadata.id.toUri())
                    .setCustomCacheKey(metadata.id)
                    .setData(metadata.title.toByteArray())
                    .build()
                DownloadService.sendAddDownload(appContext, ExoDownloadService::class.java, request, false)
                queued++
            }
            withContext(Dispatchers.Main) { onProgress(index + 1, unique.size) }
        }
        SpotifyPlaylistDownloadResult(queued = queued, notFound = notFound)
    }
}
