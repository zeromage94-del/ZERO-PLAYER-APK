package re.muwmix.yuma.ui.player.player_0.sett

import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkInfo
import androidx.work.WorkManager
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.R
import re.muwmix.yuma.download.DownloadDestinationTracker
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.trackLink
import re.muwmix.yuma.utils.rememberCanDownloadFlac

@Composable
fun DownloadMenuContent(
    state: PlayerUiState,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val download by LocalDownloadUtil.current
        .getDownload(state.trackUrl)
        .collectAsStateWithLifecycle(initialValue = null)

    val trackLink = trackLink(state.trackUrl)
    val (externalDownloaderPref) = re.muwmix.yuma.utils.rememberPreference(
        re.muwmix.yuma.constants.ExternalDownloaderEnabledKey,
        defaultValue = false
    )
    val (externalDownloaderPackage) = re.muwmix.yuma.utils.rememberPreference(
        re.muwmix.yuma.constants.ExternalDownloaderPackageKey,
        defaultValue = ""
    )

    // um arquivo do aparelho não tem endereço para passar ao outro app
    val externalDownloaderEnabled = externalDownloaderPref && trackLink != null

    val hasFlac = rememberCanDownloadFlac()
    val flacWorkInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow("flac_download_${state.trackUrl}")
        .collectAsStateWithLifecycle(emptyList())
    val flacWorkState = flacWorkInfos.firstOrNull()?.state
    val hasLocalFlac by androidx.compose.runtime.produceState(
        initialValue = false,
        key1 = state.trackUrl,
        key2 = flacWorkState,
    ) {
        value = flacWorkState == WorkInfo.State.SUCCEEDED ||
            FlacDownloader.hasHealthyLocalFile(
                context = context,
                title = state.title,
                artist = state.artist,
                album = "",
                wantsMp3 = false,
                songId = state.trackUrl,
            )
    }
    val showMp3Row = hasFlac && flacWorkState != WorkInfo.State.RUNNING && flacWorkState != WorkInfo.State.ENQUEUED && !hasLocalFlac
    val totalRows = 1 + (if (hasFlac) 1 else 0) + (if (showMp3Row) 1 else 0) + (if (externalDownloaderEnabled) 1 else 0)
    var currentRow = 0

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.download),
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LocalArchiveTuneFontFamily.current,
            modifier = Modifier.padding(start = 4.dp, bottom = 16.dp)
        )

        when (download?.state) {
            Download.STATE_COMPLETED -> {
                CompactMenuRow(
                    title = stringResource(R.string.filter_downloaded),
                    subtitle = stringResource(R.string.tap_to_delete_offline_cache),
                    iconResId = R.drawable.offline,
                    isActive = true,
                    activeIconTint = Color(0xFFFF5252),
                    onClick = {
                        DownloadService.sendRemoveDownload(
                            context,
                            ExoDownloadService::class.java,
                            state.trackUrl,
                            false,
                        )
                    },
                    index = currentRow++,
                    count = totalRows,
                )
            }
            Download.STATE_QUEUED, Download.STATE_DOWNLOADING -> {
                CompactMenuRow(
                    title = stringResource(R.string.downloading_ellipsis),
                    subtitle = stringResource(R.string.tap_to_cancel),
                    leadingContent = {
                        CircularWavyProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White
                        )
                    },
                    onClick = {
                        DownloadService.sendRemoveDownload(
                            context,
                            ExoDownloadService::class.java,
                            state.trackUrl,
                            false,
                        )
                    },
                    index = currentRow++,
                    count = totalRows,
                )
            }
            else -> {
                CompactMenuRow(
                    title = stringResource(R.string.standard_download),
                    subtitle = stringResource(R.string.standard_download_desc),
                    iconResId = R.drawable.download,
                    onClick = {
                        DownloadDestinationTracker.recordSingleTrack(
                            songId = state.trackUrl,
                            title = state.title,
                            artist = state.artist,
                            thumbnailUrl = state.coverUrl,
                        )
                        val downloadRequest = DownloadRequest
                            .Builder(state.trackUrl, state.trackUrl.toUri())
                            .setCustomCacheKey(state.trackUrl)
                            .setData(state.title.toByteArray())
                            .build()
                        DownloadService.sendAddDownload(
                            context,
                            ExoDownloadService::class.java,
                            downloadRequest,
                            false,
                        )
                    },
                    index = currentRow++,
                    count = totalRows,
                )
            }
        }

        if (hasFlac) {
            Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))

            when {
                flacWorkState == WorkInfo.State.RUNNING || flacWorkState == WorkInfo.State.ENQUEUED -> {
                    CompactMenuRow(
                        title = stringResource(R.string.downloading_flac_ellipsis),
                        subtitle = stringResource(R.string.tap_to_cancel),
                        leadingContent = {
                            CircularWavyProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White
                            )
                        },
                        onClick = {
                            WorkManager.getInstance(context).cancelUniqueWork("flac_download_${state.trackUrl}")
                        },
                        index = currentRow++,
                        count = totalRows,
                    )
                }
                hasLocalFlac -> {
                    CompactMenuRow(
                        title = stringResource(R.string.flac_downloaded),
                        subtitle = stringResource(R.string.flac_downloaded_desc),
                        iconResId = R.drawable.offline,
                        isActive = true,
                        activeIconTint = Color(0xFFFF5252),
                        onClick = {
                            FlacDownloader.deleteFlac(
                                context,
                                state.trackUrl,
                                state.title,
                                state.artist,
                                "",
                            )
                        },
                        index = currentRow++,
                        count = totalRows,
                    )
                }
                else -> {
                    CompactMenuRow(
                        title = stringResource(R.string.lossless_flac),
                        subtitle = stringResource(R.string.lossless_flac_desc),
                        iconResId = R.drawable.download,
                        onClick = {
                            FlacDownloader.downloadFlac(
                                context,
                                state.trackUrl,
                                state.title,
                                state.artist,
                                "",
                            )
                        },
                        index = currentRow++,
                        count = totalRows,
                    )
                }
            }

            if (showMp3Row) {
                Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))
                CompactMenuRow(
                    title = stringResource(R.string.playlist_format_mp3_title),
                    subtitle = "MP3 320 kbps direto do Qobuz",
                    iconResId = R.drawable.download,
                    onClick = {
                        FlacDownloader.downloadFlac(
                            context = context,
                            songId = state.trackUrl,
                            title = state.title,
                            artist = state.artist,
                            album = "",
                            formatId = FlacDownloader.FORMAT_MP3_320,
                            replacePending = true,
                        )
                    },
                    index = currentRow++,
                    count = totalRows,
                )
            }
        }

        if (externalDownloaderEnabled) {
            Spacer(modifier = Modifier.height(SettingsDimensions.SegmentedItemGap))
            CompactMenuRow(
                title = stringResource(R.string.external_downloader),
                subtitle = stringResource(R.string.external_downloader_row_desc),
                iconResId = R.drawable.download,
                onClick = {
                    onDismissRequest()
                    if (externalDownloaderPackage.isBlank()) {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.external_downloader_not_configured),
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                        return@CompactMenuRow
                    }
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                        setPackage(externalDownloaderPackage)
                        data = android.net.Uri.parse(trackLink)
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        context.startActivity(intent)
                    } catch (e: android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.external_downloader_not_installed),
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
                index = currentRow++,
                count = totalRows,
            )
        }
    }
}
