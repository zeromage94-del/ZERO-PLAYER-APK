/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.menu.youtube.song

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.navigation.NavController
import re.muwmix.yuma.R
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.download.DownloadedTrack
import re.muwmix.yuma.download.ExistingDownloadLookup
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.innertube.models.Album
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.ui.trackLink
import re.muwmix.yuma.utils.rememberCanDownloadFlac

@Composable
internal fun YouTubeSongDownloadSection(
    song: SongItem,
    download: Download?,
    externalDownloaderEnabled: Boolean,
    externalDownloaderPackage: String,
    database: MusicDatabase,
    context: Context,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var showFormatDialog by remember { mutableStateOf(false) }
    val canDownloadFlac = rememberCanDownloadFlac()
    val artistStr = remember(song.artists) { song.artists.joinToString(", ") { it.name } }
    val albumStr = song.album?.name.orEmpty()
    val flacWorks by remember(song.id) {
        WorkManager.getInstance(context).getWorkInfosByTagFlow(FlacDownloader.SONG_TAG_PREFIX + song.id)
    }.collectAsState(initial = emptyList())
    val flacActive = flacWorks.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
    val localAudio by produceState<DownloadedTrack?>(initialValue = null, song.id, song.title, artistStr, flacWorks) {
        value = ExistingDownloadLookup.findLocalAudioForUi(
            context = context,
            title = song.title,
            artist = artistStr,
            durationSec = song.duration?.takeIf { it > 0 },
            album = albumStr.takeIf { it.isNotBlank() },
        )
    }
    val showUpgradeToFlac = localAudio == null && !flacActive && download?.state == Download.STATE_COMPLETED && canDownloadFlac
    val downloadItemCount = 1 + (if (showUpgradeToFlac) 1 else 0) + (if (externalDownloaderEnabled) 1 else 0)

    if (showFormatDialog) {
        re.muwmix.yuma.ui.screens.playlist.download.SingleTrackFormatDialog(
            trackTitle = song.title,
            onDismiss = { showFormatDialog = false },
            onConfirm = { chosenFormat ->
                showFormatDialog = false
                onDismiss()
                val appContext = context.applicationContext
                scope.launch {
                    re.muwmix.yuma.ui.screens.playlist.download.enqueueSingleTrackDownload(
                        context = appContext,
                        database = database,
                        metadata = song.toMediaMetadata(),
                        format = chosenFormat,
                    )
                }
            },
        )
    }
    MenuSurfaceSection {
        var nextIndex = 0
        when {
            localAudio != null -> {
                val codecLabel = localAudio?.codec?.uppercase().orEmpty()
                NewMenuItem(
                    headlineContent = {
                        Text(
                            text = if (codecLabel.isNotBlank()) {
                                "${stringResource(R.string.remove_download)} ($codecLabel)"
                            } else {
                                stringResource(R.string.remove_download)
                            },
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
                    onClick = {
                        onDismiss()
                        FlacDownloader.deleteFlac(
                            context = context,
                            songId = song.id,
                            title = localAudio?.title ?: song.title,
                            artist = localAudio?.artist?.ifBlank { artistStr } ?: artistStr,
                            album = localAudio?.album?.ifBlank { albumStr } ?: albumStr,
                        )
                        if (download?.state == Download.STATE_COMPLETED) {
                            DownloadService.sendRemoveDownload(
                                context,
                                ExoDownloadService::class.java,
                                song.id,
                                false,
                            )
                        }
                    },
                    index = nextIndex++,
                    count = downloadItemCount,
                )
            }

            flacActive || download?.state == Download.STATE_QUEUED || download?.state == Download.STATE_DOWNLOADING -> {
                NewMenuItem(
                    headlineContent = { Text(text = stringResource(R.string.downloading)) },
                    leadingContent = {
                        CircularWavyProgressIndicator(
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    onClick = {
                        if (flacActive) {
                            FlacDownloader.cancelTrack(context, song.id)
                        } else {
                            DownloadService.sendRemoveDownload(
                                context,
                                ExoDownloadService::class.java,
                                song.id,
                                false,
                            )
                        }
                    },
                    index = nextIndex++,
                    count = downloadItemCount,
                )
            }

            download?.state == Download.STATE_COMPLETED -> {
                if (showUpgradeToFlac) {
                    NewMenuItem(
                        headlineContent = { Text(text = stringResource(R.string.download_flac)) },
                        leadingContent = {
                            Icon(
                                painter = painterResource(R.drawable.download),
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            onDismiss()
                            val appContext = context.applicationContext
                            scope.launch {
                                re.muwmix.yuma.ui.screens.playlist.download.enqueueSingleTrackDownload(
                                    context = appContext,
                                    database = database,
                                    metadata = song.toMediaMetadata(),
                                    format = PlaylistDownloadFormat.FLAC,
                                )
                            }
                        },
                        index = nextIndex++,
                        count = downloadItemCount,
                    )
                }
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
                    onClick = {
                        DownloadService.sendRemoveDownload(
                            context,
                            ExoDownloadService::class.java,
                            song.id,
                            false,
                        )
                    },
                    index = nextIndex++,
                    count = downloadItemCount,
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
                    onClick = { showFormatDialog = true },
                    index = nextIndex++,
                    count = downloadItemCount,
                )
            }
        }

        if (externalDownloaderEnabled) {
            NewMenuItem(
                headlineContent = { Text(text = stringResource(R.string.open_with_downloader)) },
                leadingContent = {
                    Icon(
                        painter = painterResource(R.drawable.download),
                        contentDescription = null,
                    )
                },
                onClick = {
                    onDismiss()
                    val url = trackLink(song.id) ?: return@NewMenuItem
                    if (externalDownloaderPackage.isBlank()) {
                        Toast
                            .makeText(
                                context,
                                context.getString(R.string.external_downloader_not_configured),
                                Toast.LENGTH_LONG,
                            ).show()
                        return@NewMenuItem
                    }
                    val intent =
                        Intent(Intent.ACTION_VIEW).apply {
                            setPackage(externalDownloaderPackage)
                            data = android.net.Uri.parse(url)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    try {
                        context.startActivity(intent)
                    } catch (e: android.content.ActivityNotFoundException) {
                        Toast
                            .makeText(
                                context,
                                context.getString(R.string.external_downloader_not_installed),
                                Toast.LENGTH_SHORT,
                            ).show()
                    }
                },
                index = nextIndex,
                count = downloadItemCount,
            )
        }
    }
}

@Composable
internal fun YouTubeSongArtistAndAlbumSection(
    splitArtists: List<YouTubeSongSplitArtist>,
    album: Album?,
    navController: NavController,
    onDismiss: () -> Unit,
    onShowSelectArtistDialog: () -> Unit,
) {
    val artistAlbumCount = (if (splitArtists.isNotEmpty()) 1 else 0) + (if (album != null) 1 else 0)
    MenuSurfaceSection {
        if (splitArtists.isNotEmpty()) {
            NewMenuItem(
                headlineContent = { Text(text = stringResource(R.string.view_artist)) },
                leadingContent = {
                    Icon(
                        painter = painterResource(R.drawable.artist),
                        contentDescription = null,
                    )
                },
                onClick = {
                    val singleArtist = splitArtists.singleOrNull()?.originalArtist
                    if (singleArtist != null) {
                        navController.navigate("artist/${singleArtist.id}")
                        onDismiss()
                    } else {
                        onShowSelectArtistDialog()
                    }
                },
                index = 0,
                count = artistAlbumCount,
            )
        }

        album?.let { alb ->
            NewMenuItem(
                headlineContent = { Text(text = stringResource(R.string.view_album)) },
                leadingContent = {
                    Icon(
                        painter = painterResource(R.drawable.album),
                        contentDescription = null,
                    )
                },
                onClick = {
                    navController.navigate("album/${alb.id}")
                    onDismiss()
                },
                index = if (splitArtists.isNotEmpty()) 1 else 0,
                count = artistAlbumCount,
            )
        }
    }
}
