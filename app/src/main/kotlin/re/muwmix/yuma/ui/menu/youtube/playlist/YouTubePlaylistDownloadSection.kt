/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.menu.youtube.playlist

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.CoroutineScope
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.loadFullYoutubePlaylistSeeds
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.screens.playlist.download.youtubePlaylistDownloadJobId

@Composable
internal fun YouTubePlaylistDownloadSection(
    downloadState: Int,
    songs: List<SongItem>,
    playlist: PlaylistItem,
    downloads: Map<String, Download>,
    coroutineScope: CoroutineScope,
    context: Context,
    onShowRemoveDownloadDialog: () -> Unit,
    onDownloadStarted: () -> Unit = {},
) {
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    val launcherScope = rememberCoroutineScope()
    PlaylistDownloadLauncherDialogs(downloadLauncher, onStarted = onDownloadStarted)
    MenuSurfaceSection {
        when (downloadState) {
            Download.STATE_COMPLETED -> {
                NewMenuItem(
                    headlineContent = {
                        Text(
                            text = stringResource(R.string.remove_download),
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.offline),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    onClick = onShowRemoveDownloadDialog,
                    index = 0,
                    count = 1,
                )
            }

            Download.STATE_QUEUED, Download.STATE_DOWNLOADING -> {
                NewMenuItem(
                    headlineContent = { Text(text = stringResource(R.string.downloading)) },
                    leadingContent = {
                        CircularWavyProgressIndicator(
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    onClick = onShowRemoveDownloadDialog,
                    index = 0,
                    count = 1,
                )
            }

            else -> {
                NewMenuItem(
                    headlineContent = { Text(text = stringResource(R.string.action_download)) },
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.download),
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        // Mesmo seletor das playlists do Spotify: FLAC Qobuz, MP3 320 Qobuz ou YouTube Music.
                        downloadLauncher.open(
                            scope = launcherScope,
                            jobId = youtubePlaylistDownloadJobId(playlist.id),
                            name = playlist.title,
                            loadSeeds = { loadFullYoutubePlaylistSeeds(playlist.id, songs) },
                            onLoadFailed = {
                                Toast.makeText(context, "Não foi possível carregar a playlist", Toast.LENGTH_SHORT).show()
                            },
                        )
                    },
                    index = 0,
                    count = 1,
                )
            }
        }
    }
}
