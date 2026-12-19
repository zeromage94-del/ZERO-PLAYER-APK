package moe.rukamori.archivetune.ui.screens.playlist.download

import android.content.Context
import android.widget.Toast
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.PlaylistDownloadFormatKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.download.DownloadDestinationTracker
import moe.rukamori.archivetune.download.DownloadTrackSeed
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.innertube.utils.completed
import moe.rukamori.archivetune.download.PlaylistDownloadCoordinator
import moe.rukamori.archivetune.download.PlaylistDownloadFormat
import moe.rukamori.archivetune.download.PlaylistDownloadFormatOptions
import moe.rukamori.archivetune.download.shortBadgeLabel
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.ExoDownloadService
import moe.rukamori.archivetune.spotify.Spotify
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.spotify.toPlaceholderMetadata
import moe.rukamori.archivetune.ui.main.LocalDatabase
import moe.rukamori.archivetune.ui.main.LocalDownloadUtil
import moe.rukamori.archivetune.ui.screens.playlist.spotify.PlaylistDownloadFormatDialog
import moe.rukamori.archivetune.utils.rememberCanDownloadFlac
import moe.rukamori.archivetune.utils.rememberPreference
import timber.log.Timber

/** Pedido pronto para o seletor de formato: lista completa já carregada. */
data class PlaylistDownloadRequest(
    val jobId: String,
    val name: String,
    val seeds: List<DownloadTrackSeed>,
)

/**
 * Estado do "Baixar playlist/álbum" para fontes do YouTube Music: carrega a lista completa
 * (todas as páginas), abre o MESMO seletor das playlists do Spotify (FLAC Qobuz, MP3 320 Qobuz e
 * YouTube Music Opus/AAC) e entrega o pedido ao [PlaylistDownloadCoordinator].
 */
@Stable
class PlaylistDownloadLauncherState internal constructor() {
    var request by mutableStateOf<PlaylistDownloadRequest?>(null)
        internal set
    var loadingName by mutableStateOf<String?>(null)
        internal set
    private var loadJob: Job? = null

    fun open(
        scope: CoroutineScope,
        jobId: String,
        name: String,
        loadSeeds: suspend () -> List<DownloadTrackSeed>,
        onLoadFailed: () -> Unit = {},
    ) {
        if (loadJob?.isActive == true) return
        loadingName = name
        loadJob = scope.launch {
            val seeds = try {
                loadSeeds()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Timber.w(error, "Falha ao carregar a lista completa para download")
                emptyList()
            } finally {
                loadingName = null
            }
            if (seeds.isEmpty()) {
                onLoadFailed()
            } else {
                request = PlaylistDownloadRequest(jobId, name, seeds)
            }
        }
    }

    internal fun cancelLoading() {
        loadJob?.cancel()
        loadJob = null
        loadingName = null
    }

    internal fun clear() {
        request = null
    }
}

@Composable
fun rememberPlaylistDownloadLauncher(): PlaylistDownloadLauncherState = remember { PlaylistDownloadLauncherState() }

/** Diálogos do launcher: "carregando lista completa" e o seletor de 3 formatos. */
@Composable
fun PlaylistDownloadLauncherDialogs(
    state: PlaylistDownloadLauncherState,
    onStarted: () -> Unit = {},
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val downloadUtil = LocalDownloadUtil.current
    val canDownloadQobuz = rememberCanDownloadFlac()
    val (savedFormatName, setSavedFormatName) = rememberPreference(
        PlaylistDownloadFormatKey,
        defaultValue = if (canDownloadQobuz) PlaylistDownloadFormat.FLAC.name else PlaylistDownloadFormat.YOUTUBE.name,
    )

    state.loadingName?.let { name ->
        AlertDialog(
            onDismissRequest = state::cancelLoading,
            title = { Text(name) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text("Carregando playlist completa…")
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = state::cancelLoading) { Text(context.getString(android.R.string.cancel)) }
            },
        )
    }

    val request = state.request ?: return
    PlaylistDownloadFormatDialog(
        playlistName = request.name,
        trackCount = request.seeds.distinctBy { it.key }.size,
        canDownloadQobuz = canDownloadQobuz,
        initialFormat = PlaylistDownloadFormatOptions.fromSavedName(savedFormatName, canDownloadQobuz),
        isAlbum = request.jobId.startsWith("album:") || request.jobId.startsWith("spotify_album:"),
        onDismiss = state::clear,
        onConfirm = { format ->
            state.clear()
            setSavedFormatName(format.name)
            PlaylistDownloadCoordinator.ensureLoaded(context)
            val started = PlaylistDownloadCoordinator.startSeeds(
                context = context,
                database = database,
                playlistId = request.jobId,
                seeds = request.seeds,
                alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                format = format,
                pendingYoutubeIds = downloadUtil.pendingYoutubeIds(),
                playlistTitle = request.name,
            )
            if (!started) {
                Toast.makeText(context, "Este download já está sendo preparado", Toast.LENGTH_SHORT).show()
            }
            onStarted()
        },
    )
}

/** Id do pedido de download (painel/coordenador) de uma playlist do YouTube Music. */
fun youtubePlaylistDownloadJobId(playlistId: String): String = "ytm_playlist:$playlistId"

/** Id do pedido de download (painel/coordenador) de um álbum do YouTube Music. */
fun albumDownloadJobId(browseId: String): String = "album:$browseId"

/** Id do pedido de download (painel/coordenador) de um álbum do Spotify. */
fun spotifyAlbumDownloadJobId(albumId: String): String = "spotify_album:$albumId"

/** Id do pedido de download de uma seção de faixas da Home (ex.: Tocadas recentemente). */
fun spotifyTrackSectionDownloadJobId(sectionKey: String): String = "spotify_tracks:$sectionKey"

/** Id do pedido de download das faixas mais tocadas de um artista do Spotify. */
fun spotifyArtistTopTracksDownloadJobId(artistId: String): String = "spotify_artist_top:$artistId"

/** Carrega TODAS as páginas de uma playlist do Spotify para download completo. */
suspend fun loadFullSpotifyPlaylistSeeds(playlistId: String): List<DownloadTrackSeed> =
    withContext(Dispatchers.IO) {
        val collected = mutableListOf<SpotifyTrack>()
        var offset = 0
        val pageSize = 100
        while (true) {
            val page = Spotify.playlistTracks(playlistId = playlistId, limit = pageSize, offset = offset).getOrNull()
                ?: break
            val pageTracks = page.items.mapNotNull { it.track }
            collected += pageTracks
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total || page.items.size < pageSize) break
        }
        collected.distinctBy { it.id }.map(DownloadTrackSeed::of)
    }

/** Converte [SpotifyAlbum] completo em [SpotifySimpleAlbum] para preservar capa/nome em faixas de álbum. */
fun moe.rukamori.archivetune.spotify.models.SpotifyAlbum.toSimpleAlbum():
    moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum =
    moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum(
        id = id,
        name = name,
        images = images,
        releaseDate = releaseDate,
        albumType = albumType,
        artists = artists,
        uri = uri,
    )

/** Carrega todas as faixas de um álbum do Spotify para download completo. */
suspend fun loadFullSpotifyAlbumSeeds(albumId: String): List<DownloadTrackSeed> =
    withContext(Dispatchers.IO) {
        val album = Spotify.album(albumId).getOrNull() ?: return@withContext emptyList()
        val simpleAlbum = album.toSimpleAlbum()
        album.tracks?.items.orEmpty().mapIndexed { index, track ->
            val enriched = if (track.album == null) track.copy(album = simpleAlbum) else track
            DownloadTrackSeed.of(enriched.copy(trackNumber = enriched.trackNumber ?: (index + 1)))
        }
    }

/** Carrega as faixas mais tocadas de um artista do Spotify para download. */
suspend fun loadSpotifyArtistTopSeeds(artistId: String): List<DownloadTrackSeed> =
    withContext(Dispatchers.IO) {
        val tracks = Spotify.artistTopTracks(artistId).getOrNull()?.tracks.orEmpty()
        tracks.distinctBy { it.id }.map(DownloadTrackSeed::of)
    }

/**
 * Baixa uma única faixa no formato escolhido (FLAC Qobuz, MP3 320 Qobuz ou YouTube Opus/AAC)
 * e registra o destino para que clicar em "Abrir" na barra superior toque a faixa imediatamente.
 */
suspend fun enqueueSingleTrackDownload(
    context: Context,
    database: MusicDatabase,
    metadata: MediaMetadata,
    format: PlaylistDownloadFormat,
    trackNumber: Int? = null,
) = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val artistStr = metadata.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
    val albumStr = metadata.album?.title.orEmpty()
    database.withTransaction { insert(metadata) }
    DownloadDestinationTracker.recordSingleTrack(
        songId = metadata.id,
        title = metadata.title,
        artist = artistStr,
        album = albumStr,
        thumbnailUrl = metadata.thumbnailUrl,
        formatLabel = format.shortBadgeLabel(),
    )
    if (format == PlaylistDownloadFormat.YOUTUBE) {
        val request =
            DownloadRequest
                .Builder(metadata.id, metadata.id.toUri())
                .setCustomCacheKey(metadata.id)
                .setData(metadata.title.toByteArray())
                .build()
        DownloadService.sendAddDownload(appContext, ExoDownloadService::class.java, request, false)
    } else {
        FlacDownloader.downloadFlac(
            context = appContext,
            songId = metadata.id,
            title = metadata.title,
            artist = artistStr,
            album = albumStr,
            formatId = format.qobuzFormatId,
            trackNumber = trackNumber,
            replacePending = true,
            fromBatch = false,
        )
    }
}

/**
 * Resolve e baixa uma única faixa do Spotify no formato escolhido (FLAC Qobuz, MP3 320 Qobuz ou YouTube Opus/AAC).
 */
suspend fun enqueueSingleSpotifyTrackDownload(
    context: Context,
    database: MusicDatabase,
    track: SpotifyTrack,
    format: PlaylistDownloadFormat,
): Boolean = withContext(Dispatchers.IO) {
    val metadata =
        if (format == PlaylistDownloadFormat.YOUTUBE) {
            SpotifyPlaybackResolver.resolveToMetadata(track, database)
        } else {
            val cleanId = moe.rukamori.archivetune.utils.LikeSourceResolver.extractCleanSpotifyId(track.id)
            val cached =
                listOfNotNull(cleanId, track.id.takeIf(String::isNotBlank))
                    .distinct()
                    .takeIf { it.isNotEmpty() }
                    ?.let { database.getSpotifyMatches(it).firstOrNull() }
            if (cached != null) {
                MediaMetadata(
                    id = cached.youtubeId,
                    title = track.name,
                    artists = track.artists.map { MediaMetadata.Artist(id = it.id ?: "spotify:artist:${it.name}", name = it.name) },
                    duration = if (track.durationMs > 0) track.durationMs / 1000 else -1,
                    thumbnailUrl = moe.rukamori.archivetune.spotify.mapping.SpotifyEntityMapper.getTrackThumbnail(track),
                    album = track.album?.takeIf { it.name.isNotBlank() }?.let {
                        MediaMetadata.Album(id = it.id.ifBlank { "spotify:album:${cached.youtubeId}" }, title = it.name)
                    },
                    explicit = track.explicit,
                    spotifyTrackId = track.id.takeIf(String::isNotBlank),
                    isrc = track.externalIds?.isrc?.takeIf { it.isNotBlank() } ?: cached.isrc,
                )
            } else {
                track.toPlaceholderMetadata()?.copy(spotifyTrackId = track.id.takeIf(String::isNotBlank))
            }
        }
    if (metadata == null) return@withContext false
    enqueueSingleTrackDownload(
        context = context,
        database = database,
        metadata = metadata,
        format = format,
        trackNumber = track.trackNumber,
    )
    true
}

/** Seletor de 3 formatos (FLAC / MP3 320 / YouTube Opus) para baixar uma única faixa. */
@Composable
fun SingleTrackFormatDialog(
    trackTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (PlaylistDownloadFormat) -> Unit,
) {
    val canDownloadQobuz = rememberCanDownloadFlac()
    val (savedFormatName, setSavedFormatName) = rememberPreference(
        PlaylistDownloadFormatKey,
        defaultValue = if (canDownloadQobuz) PlaylistDownloadFormat.FLAC.name else PlaylistDownloadFormat.YOUTUBE.name,
    )
    PlaylistDownloadFormatDialog(
        playlistName = trackTitle,
        trackCount = 1,
        canDownloadQobuz = canDownloadQobuz,
        initialFormat = PlaylistDownloadFormatOptions.fromSavedName(savedFormatName, canDownloadQobuz),
        isSingleTrack = true,
        onDismiss = onDismiss,
        onConfirm = { format ->
            setSavedFormatName(format.name)
            onConfirm(format)
        },
    )
}

/** Confirmação antes de apagar os downloads de uma playlist/álbum inteiro. */
@Composable
fun ConfirmRemoveCollectionDownloadsDialog(
    trackCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidx.compose.ui.res.stringResource(moe.rukamori.archivetune.R.string.remove_download)) },
        text = { Text(if (trackCount == 1) "Apagar o download da faixa desta lista? O arquivo baixado será removido do aparelho." else "Apagar os downloads das $trackCount faixas desta lista? Os arquivos baixados serão removidos do aparelho.") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(androidx.compose.ui.res.stringResource(moe.rukamori.archivetune.R.string.delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(androidx.compose.ui.res.stringResource(android.R.string.cancel)) }
        },
    )
}

/** Carrega TODAS as páginas de uma playlist do YouTube Music; sem rede, usa o que já foi carregado. */
suspend fun loadFullYoutubePlaylistSeeds(
    playlistId: String,
    loadedSongs: List<moe.rukamori.archivetune.innertube.models.SongItem>,
): List<DownloadTrackSeed> {
    val full = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        moe.rukamori.archivetune.innertube.YouTube.playlist(playlistId).completed()
    }
    val songs = full.getOrNull()?.songs?.takeIf { it.size >= loadedSongs.size } ?: loadedSongs
    return songs.map { DownloadTrackSeed.of(it) }
}
