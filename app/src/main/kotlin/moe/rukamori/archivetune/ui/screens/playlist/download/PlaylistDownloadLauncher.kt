package moe.rukamori.archivetune.ui.screens.playlist.download

import android.widget.Toast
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.PlaylistDownloadFormatKey
import moe.rukamori.archivetune.download.DownloadTrackSeed
import moe.rukamori.archivetune.innertube.utils.completed
import moe.rukamori.archivetune.download.PlaylistDownloadCoordinator
import moe.rukamori.archivetune.download.PlaylistDownloadFormat
import moe.rukamori.archivetune.download.PlaylistDownloadFormatOptions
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
        isAlbum = request.jobId.startsWith("album:"),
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

/** Id do pedido de download (painel/coordenador) de um álbum. */
fun albumDownloadJobId(browseId: String): String = "album:$browseId"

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
        text = { Text("Apagar os downloads das $trackCount faixas desta lista? Os arquivos baixados serão removidos do aparelho.") },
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
