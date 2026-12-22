package re.muwmix.yuma.ui.screens.playlist.download

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.settings.SettingsAnimations
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.theme.yumaGlassCard

/** Prefixo dos pedidos que são uma lista de músicas, e não uma playlist ou um álbum. */
internal const val SONG_LIST_JOB_PREFIX = "songs:"

/** Pedido com todas as músicas de um artista. */
fun artistSongsDownloadJobId(artistId: String): String = "${SONG_LIST_JOB_PREFIX}artist:$artistId"

/** Pedido só com as músicas que aparecem na página do artista. */
fun artistTopSongsDownloadJobId(artistId: String): String = "${SONG_LIST_JOB_PREFIX}artist_top:$artistId"

/** Pedido das músicas de uma tela sem página própria (histórico, mais tocadas). */
fun songListDownloadJobId(name: String): String = "${SONG_LIST_JOB_PREFIX}list:$name"

/**
 * Botão "baixar todas" padrão de uma lista de músicas: abre o mesmo seletor de formato das playlists e acompanha
 * o pedido. [shownIds] são as músicas na tela; quando todas já estão baixadas o ícone muda.
 *
 * [glass] usa o botão redondo dos cabeçalhos grandes; sem ele, é um ícone comum de barra ou de título.
 */
@Composable
fun DownloadAllButton(
    jobId: String,
    name: String,
    shownIds: List<String>,
    loadSeeds: suspend () -> List<DownloadTrackSeed>,
    modifier: Modifier = Modifier,
    glass: Boolean = false,
    /** Falso quando a tela mostra só o começo da lista: aí ter baixado o que se vê não é ter baixado tudo. */
    showsWholeList: Boolean = true,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val launcher = rememberPlaylistDownloadLauncher()
    val allDownloaded by remember(database, shownIds, showsWholeList) {
        database
            .downloadedSongIds()
            .map { ids -> showsWholeList && shownIds.isNotEmpty() && ids.toHashSet().containsAll(shownIds) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(initialValue = false)
    val label = stringResource(if (allDownloaded) R.string.download_all_done else R.string.download_all_songs)
    val failed = stringResource(R.string.download_all_failed)
    val icon = painterResource(if (allDownloaded) R.drawable.offline else R.drawable.download)

    val open = {
        PlaylistDownloadCoordinator.ensureLoaded(context)
        launcher.open(
            scope = scope,
            jobId = jobId,
            name = name,
            loadSeeds = loadSeeds,
            onLoadFailed = { Toast.makeText(context, failed, Toast.LENGTH_SHORT).show() },
        )
    }

    if (glass) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                modifier
                    .size(48.dp)
                    .yumaClickable(pressedScale = SettingsAnimations.PressScale, onClick = open)
                    .yumaGlassCard(
                        shape = CircleShape,
                        backgroundColor =
                            if (allDownloaded) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                LocalYumaColors.current.glassBackground
                            },
                    ).clip(CircleShape)
                    .semantics(mergeDescendants = true) {
                        contentDescription = label
                        role = Role.Button
                    },
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = if (allDownloaded) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(SettingsDimensions.RowIconInnerSize),
            )
        }
    } else {
        IconButton(onClick = open, modifier = modifier) {
            Icon(
                painter = icon,
                contentDescription = label,
                tint = if (allDownloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
    PlaylistDownloadLauncherDialogs(launcher)
}

/** Progresso de um pedido do [DownloadAllButton]. Sem pedido não coleta nada. */
@Composable
fun DownloadAllPanel(
    jobId: String,
    modifier: Modifier = Modifier,
) {
    val hasJob by remember(jobId) {
        PlaylistDownloadCoordinator.jobs.map { jobId in it }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = jobId in PlaylistDownloadCoordinator.jobs.value)
    if (hasJob) {
        PlaylistDownloadPanelHost(
            playlistId = jobId,
            downloadUtil = LocalDownloadUtil.current,
            onResume = null,
            modifier = modifier,
        )
    }
}
