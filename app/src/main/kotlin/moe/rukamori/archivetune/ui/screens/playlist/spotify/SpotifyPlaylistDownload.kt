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
import moe.rukamori.archivetune.db.entities.SpotifyMatchEntity
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.download.PlaylistDownloadFormat
import moe.rukamori.archivetune.download.SafDirectoryManager
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.spotify.MatchPriority
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.spotify.mapping.SpotifyEntityMapper
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.spotify.toPlaceholderMetadata
import moe.rukamori.archivetune.utils.LikeSourceResolver
import timber.log.Timber
import java.time.LocalDateTime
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
    data class Queued(val songId: String, val title: String = "", val artist: String = "", val album: String = "") : PlaylistTrackEvent
    data class AlreadyQueued(val songId: String, val title: String = "", val artist: String = "", val album: String = "") : PlaylistTrackEvent
    data class AlreadyDownloaded(val songId: String, val title: String = "") : PlaylistTrackEvent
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
        val directQobuz = qobuz && !SpotifyPlaybackResolver.legacyBatchForBenchmark
        val wantsMp3 = format == PlaylistDownloadFormat.MP3_320
        val safManager = if (qobuz) SafDirectoryManager(appContext) else null
        // Carrega em lote todos os casamentos Spotify→YouTube já salvos no banco (1 consulta por bloco de 500)
        // para reutilizar o mesmo ID de biblioteca sem fazer busca no YouTube.
        val storedMatches: Map<String, SpotifyMatchEntity> =
            if (directQobuz) {
                val keys = unique.flatMap { t ->
                    listOfNotNull(LikeSourceResolver.extractCleanSpotifyId(t.id), t.id.takeIf(String::isNotBlank))
                }.distinct()
                keys.chunked(500).flatMap { chunk -> database.getSpotifyMatches(chunk) }
                    .associateBy { it.spotifyId }
            } else {
                emptyMap()
            }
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
        try {
            coroutineScope {
                unique.map { track ->
                    async {
                        val metadata =
                            if (directQobuz) {
                                buildDirectQobuzMetadata(track, storedMatches)
                            } else {
                                try {
                                    SpotifyPlaybackResolver.resolveToMetadata(track, database, MatchPriority.USER_BATCH)
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (error: Exception) {
                                    Timber.w(error, "Falha ao procurar faixa do Spotify para download")
                                    null
                                }
                            }
                        val artistStr = metadata?.artists?.mapNotNull { it.name.takeIf(String::isNotBlank) }?.joinToString(", ").orEmpty()
                        val albumStr = metadata?.album?.title.orEmpty()
                        val event: PlaylistTrackEvent = when {
                            metadata == null -> {
                                notFound.incrementAndGet()
                                PlaylistTrackEvent.NotFound(track.name)
                            }
                            // Duas faixas do Spotify que apontam para a mesma música: baixa uma vez.
                            !queuedIds.add(metadata.id) -> {
                                skipped.incrementAndGet()
                                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
                            }
                            qobuz && metadata.id in pendingQobuz -> {
                                alreadyQueued.incrementAndGet()
                                PlaylistTrackEvent.AlreadyQueued(metadata.id, metadata.title, artistStr, albumStr)
                            }
                            qobuz && FlacDownloader.hasHealthyLocalFile(
                                context = appContext,
                                title = metadata.title,
                                artist = artistStr,
                                album = albumStr,
                                wantsMp3 = wantsMp3,
                                safDirectoryManager = safManager,
                            ) -> {
                                database.transaction { insert(metadata) }
                                database.getSongByIdBlocking(metadata.id)?.song?.let { existingSong ->
                                    if (existingSong.dateDownload == null) {
                                        database.update(existingSong.copy(dateDownload = LocalDateTime.now()))
                                    }
                                }
                                skipped.incrementAndGet()
                                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
                            }
                            qobuz -> {
                                database.transaction { insert(metadata) }
                                FlacDownloader.downloadFlac(
                                    appContext,
                                    metadata.id,
                                    metadata.title,
                                    artistStr,
                                    albumStr,
                                    formatId = format.qobuzFormatId,
                                )
                                queued.incrementAndGet()
                                PlaylistTrackEvent.Queued(metadata.id, metadata.title, artistStr, albumStr)
                            }
                            metadata.id in alreadyDownloadedIds -> {
                                skipped.incrementAndGet()
                                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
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
                                PlaylistTrackEvent.Queued(metadata.id, metadata.title, artistStr, albumStr)
                            }
                        }
                        withContext(Dispatchers.Main) { onEvent(event) }
                    }
                }.awaitAll()
            }
        } finally {
            safManager?.clearCache()
        }
        SpotifyPlaylistDownloadResult(
            queued = queued.get(),
            notFound = notFound.get(),
            alreadyDownloaded = skipped.get(),
            alreadyQueued = alreadyQueued.get(),
        )
    }

    /**
     * Atalho Spotify → Qobuz (sem busca no YouTube): usa o youtubeId já salvo no banco quando existir,
     * ou cria o registro com placeholder `spotify:<id>` preservando ISRC, duração, capa e artistas.
     * O Qobuz busca primeiro por ISRC, eliminando centenas de requisições desnecessárias ao YouTube.
     */
    internal fun buildDirectQobuzMetadata(
        track: SpotifyTrack,
        storedMatches: Map<String, SpotifyMatchEntity>,
    ): MediaMetadata? {
        val cleanId = LikeSourceResolver.extractCleanSpotifyId(track.id)
        val cachedMatch = (cleanId?.let { storedMatches[it] } ?: storedMatches[track.id])
        if (cachedMatch != null) {
            return MediaMetadata(
                id = cachedMatch.youtubeId,
                title = track.name,
                artists = track.artists.map { MediaMetadata.Artist(id = it.id ?: "spotify:artist:${it.name}", name = it.name) },
                duration = if (track.durationMs > 0) track.durationMs / 1000 else -1,
                thumbnailUrl = SpotifyEntityMapper.getTrackThumbnail(track),
                album = track.album?.takeIf { it.name.isNotBlank() }?.let {
                    MediaMetadata.Album(id = it.id.ifBlank { "spotify:album:${cachedMatch.youtubeId}" }, title = it.name)
                },
                explicit = track.explicit,
                spotifyTrackId = track.id.takeIf(String::isNotBlank),
                isrc = track.externalIds?.isrc?.takeIf { it.isNotBlank() } ?: cachedMatch.isrc,
            )
        }
        return track.toPlaceholderMetadata()?.copy(
            spotifyTrackId = track.id.takeIf(String::isNotBlank),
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
