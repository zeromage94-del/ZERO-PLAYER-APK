/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu.song

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import re.muwmix.yuma.download.DownloadDestinationTracker
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.trackLink
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkInfo
import androidx.work.WorkManager
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.ui.component.NewMenuItem

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SongMenuDownloadItems(
    song: Song,
    download: Download?,
    canDownloadFlac: Boolean,
    externalDownloaderEnabled: Boolean,
    externalDownloaderPackage: String,
    downloadIndex: Int,
    flacIndex: Int,
    externalDownloaderIndex: Int,
    mutationItemCount: Int,
    context: Context,
    onDismiss: () -> Unit,
) {
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    var showFormatDialog by remember { mutableStateOf(false) }

    if (showFormatDialog) {
        re.muwmix.yuma.ui.screens.playlist.download.SingleTrackFormatDialog(
            trackTitle = song.song.title,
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

    when (download?.state) {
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
                        tint = MaterialTheme.colorScheme.error,
                        contentDescription = null,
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
                index = downloadIndex,
                count = mutationItemCount,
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
                onClick = {
                    DownloadService.sendRemoveDownload(
                        context,
                        ExoDownloadService::class.java,
                        song.id,
                        false,
                    )
                },
                index = downloadIndex,
                count = mutationItemCount,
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
                    if (canDownloadFlac) {
                        showFormatDialog = true
                    } else {
                        DownloadDestinationTracker.recordSingleTrack(
                            songId = song.id,
                            title = song.song.title,
                            artist = song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", "),
                            album = song.song.albumName.orEmpty(),
                            thumbnailUrl = song.song.thumbnailUrl,
                        )
                        val downloadRequest =
                            DownloadRequest
                                .Builder(song.id, song.id.toUri())
                                .setCustomCacheKey(song.id)
                                .setData(song.song.title.toByteArray())
                                .build()
                        DownloadService.sendAddDownload(
                            context,
                            ExoDownloadService::class.java,
                            downloadRequest,
                            false,
                        )
                    }
                },
                index = downloadIndex,
                count = mutationItemCount,
            )
        }
    }

    if (canDownloadFlac) {
        val flacWorkInfos by WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkFlow("flac_download_${song.id}")
            .collectAsStateWithLifecycle(emptyList())
        val flacWorkState = flacWorkInfos.firstOrNull()?.state
        val artistStr = song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
        val hasLocalFlac by androidx.compose.runtime.produceState(
            initialValue = false,
            key1 = song.id,
            key2 = flacWorkState,
        ) {
            value = flacWorkState == WorkInfo.State.SUCCEEDED ||
                FlacDownloader.hasHealthyLocalFile(
                    context = context,
                    title = song.song.title,
                    artist = artistStr,
                    album = song.song.albumName.orEmpty(),
                    wantsMp3 = false,
                    songId = song.id,
                    durationSec = song.song.duration.takeIf { it > 0 },
                )
        }

        when {
            flacWorkState == WorkInfo.State.RUNNING || flacWorkState == WorkInfo.State.ENQUEUED -> {
                NewMenuItem(
                    headlineContent = { Text(text = stringResource(R.string.downloading)) },
                    leadingContent = {
                        CircularWavyProgressIndicator(
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    onClick = {
                        WorkManager.getInstance(context).cancelUniqueWork("flac_download_${song.id}")
                    },
                    index = flacIndex,
                    count = mutationItemCount,
                )
            }
            hasLocalFlac -> {
                NewMenuItem(
                    headlineContent = { Text(text = stringResource(R.string.remove_download)) },
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.offline),
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        FlacDownloader.deleteFlac(
                            context,
                            song.id,
                            song.song.title,
                            artistStr,
                            song.song.albumName.orEmpty(),
                        )
                    },
                    index = flacIndex,
                    count = mutationItemCount,
                )
            }
            else -> {
                NewMenuItem(
                    headlineContent = { Text(text = stringResource(R.string.download_flac)) },
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.download),
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        FlacDownloader.downloadFlac(
                            context,
                            song.id,
                            song.song.title,
                            artistStr,
                            song.song.albumName.orEmpty(),
                        )
                    },
                    index = flacIndex,
                    count = mutationItemCount,
                )
            }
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
                        data = Uri.parse(url)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                try {
                    context.startActivity(intent)
                } catch (e: ActivityNotFoundException) {
                    Toast
                        .makeText(
                            context,
                            context.getString(R.string.external_downloader_not_installed),
                            Toast.LENGTH_SHORT,
                        ).show()
                }
            },
            index = externalDownloaderIndex,
            count = mutationItemCount,
        )
    }
}
