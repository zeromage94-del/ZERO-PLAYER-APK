package moe.rukamori.archivetune.ui.screens.playlist.spotify

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.download.PlaylistDownloadFormat
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.spotify.MatchPriority
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Resultado de "Baixar playlist" numa playlist do Spotify. */
data class SpotifyPlaylistDownloadResult(
    val queued: Int,
    val notFound: Int,
    val alreadyDownloaded: Int = 0,
    /** Já estavam na fila de downloads antes deste pedido (não foram enfileiradas de novo). */
    val alreadyQueued: Int = 0,
)

/** O que aconteceu com cada faixa, na hora em que acontece (para o painel de progresso). */
sealed interface PlaylistTrackEvent {
    data class Queued(val songId: String) : PlaylistTrackEvent
    data class AlreadyQueued(val songId: String) : PlaylistTrackEvent
    data class AlreadyDownloaded(val songId: String) : PlaylistTrackEvent
    data class NotFound(val title: String) : PlaylistTrackEvent
}

/**
 * Baixa uma playlist do Spotify.
 *
 * Cada faixa é identificada com o mesmo casamento usado para tocar (título, artista, duração e
 * versão explícita; resultados ficam salvos no banco, então a segunda vez é instantânea) e vai
 * para a fila assim que é encontrada — o download da primeira começa enquanto as outras ainda estão
 * sendo identificadas. Faixas sem correspondência confiável contam como "não encontradas", nunca
 * são trocadas por outra música; faixas já baixadas ou já na fila não entram de novo.
 */
object SpotifyPlaylistDownload {
    suspend fun start(
        context: Context,
        database: MusicDatabase,
        tracks: List<SpotifyTrack>,
        alreadyDownloadedIds: Set<String> = emptySet(),
        format: PlaylistDownloadFormat = PlaylistDownloadFormat.YOUTUBE,
        onEvent: (PlaylistTrackEvent) -> Unit = {},
    ): SpotifyPlaylistDownloadResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val unique = tracks.distinctBy { it.id }
        val queued = AtomicInteger(0)
        val notFound = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val alreadyQueued = AtomicInteger(0)
        val queuedIds = ConcurrentHashMap.newKeySet<String>()
        val qobuz = format != PlaylistDownloadFormat.YOUTUBE
        // Downloads Qobuz já pendentes (de um pedido anterior ou do player): não entram de novo.
        val pendingQobuz: Set<String> =
            if (qobuz) {
                runCatching {
                    WorkManager.getInstance(appContext).getWorkInfosByTag(FlacDownloader.TAG).get()
                        .filter { !it.state.isFinished }
                        .flatMap { info -> info.tags.mapNotNull { it.removePrefix(FlacDownloader.SONG_TAG_PREFIX).takeIf { id -> id != it } } }
                        .toSet()
                }.getOrElse { error ->
                    Timber.w(error, "Não deu para ler a fila de downloads; seguindo sem deduplicar a fila")
                    emptySet()
                }
            } else {
                emptySet()
            }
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
                    val event: PlaylistTrackEvent = when {
                        metadata == null -> {
                            notFound.incrementAndGet()
                            PlaylistTrackEvent.NotFound(track.name)
                        }
                        // Duas faixas do Spotify que apontam para a mesma música: baixa uma vez.
                        !queuedIds.add(metadata.id) -> {
                            skipped.incrementAndGet()
                            PlaylistTrackEvent.AlreadyDownloaded(metadata.id)
                        }
                        qobuz && metadata.id in pendingQobuz -> {
                            alreadyQueued.incrementAndGet()
                            PlaylistTrackEvent.AlreadyQueued(metadata.id)
                        }
                        qobuz -> {
                            database.transaction { insert(metadata) }
                            // O worker confere a pasta antes de ir à rede: o que já está baixado com
                            // qualidade suficiente termina na hora, sem baixar de novo.
                            FlacDownloader.downloadFlac(
                                appContext,
                                metadata.id,
                                metadata.title,
                                metadata.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", "),
                                metadata.album?.title.orEmpty(),
                                formatId = format.qobuzFormatId,
                            )
                            queued.incrementAndGet()
                            PlaylistTrackEvent.Queued(metadata.id)
                        }
                        metadata.id in alreadyDownloadedIds -> {
                            skipped.incrementAndGet()
                            PlaylistTrackEvent.AlreadyDownloaded(metadata.id)
                        }
                        else -> {
                            database.transaction { insert(metadata) }
                            val request = DownloadRequest
                                .Builder(metadata.id, metadata.id.toUri())
                                .setCustomCacheKey(metadata.id)
                                .setData(metadata.title.toByteArray())
                                .build()
                            DownloadService.sendAddDownload(appContext, ExoDownloadService::class.java, request, false)
                            queued.incrementAndGet()
                            PlaylistTrackEvent.Queued(metadata.id)
                        }
                    }
                    withContext(Dispatchers.Main) { onEvent(event) }
                }
            }.awaitAll()
        }
        SpotifyPlaylistDownloadResult(
            queued = queued.get(),
            notFound = notFound.get(),
            alreadyDownloaded = skipped.get(),
            alreadyQueued = alreadyQueued.get(),
        )
    }

    /** Estado de cada download Qobuz desta lista, pelo tag da música. */
    fun qobuzStates(infos: List<WorkInfo>): Map<String, WorkInfo> =
        buildMap {
            for (info in infos) {
                val id = info.tags.firstNotNullOfOrNull { tag ->
                    tag.removePrefix(FlacDownloader.SONG_TAG_PREFIX).takeIf { it != tag }
                } ?: continue
                // Um "Tentar de novo" cria outro pedido com o mesmo tag: vale o mais recente não terminado.
                val previous = get(id)
                if (previous == null || previous.state.isFinished) put(id, info)
            }
        }
}
