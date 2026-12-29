package re.muwmix.yuma.ui.player.player_0.sett

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.download.DownloadDestinationTracker
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.loadFlacBytesPerSecond
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.ui.component.rememberHasLocalFlac
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalOpenRoute
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.player.player_0.PlayerMenuTitle
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.utils.rememberCanDownloadFlac
import re.muwmix.yuma.utils.rememberEnumPreference

/**
 * Os dois formatos do download, sempre à vista, com os nomes e tamanhos da folha de formato.
 * Aqui cada linha também cancela ou apaga o que já existe naquele formato.
 */
@Composable
fun DownloadMenuContent(
    state: PlayerUiState,
    onDismissRequest: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(SettingsDimensions.SegmentedItemGap),
        modifier = Modifier.fillMaxWidth(),
    ) {
        PlayerMenuTitle(stringResource(R.string.download))
        FlacDownloadRow(state, onDismissRequest)
        YoutubeDownloadRow(state)
    }
}

@Composable
private fun FlacDownloadRow(
    state: PlayerUiState,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val openRoute = LocalOpenRoute.current
    val hasFlac = rememberCanDownloadFlac()
    val quality by rememberEnumPreference(FlacDownloadQualityKey, FlacQuality.HI_RES)
    val flacBytesPerSecond by produceState<Long?>(initialValue = null, quality) {
        value = withContext(Dispatchers.IO) { loadFlacBytesPerSecond(context, quality) }
    }
    val workInfos by remember(state.trackUrl) {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow("flac_download_${state.trackUrl}")
    }.collectAsStateWithLifecycle(emptyList())
    val workState = workInfos.firstOrNull()?.state
    val hasLocalFlac =
        rememberHasLocalFlac(
            songId = state.trackUrl,
            title = state.title,
            artist = state.artist,
            album = "",
            workState = workState,
        )

    when {
        workState == WorkInfo.State.RUNNING || workState == WorkInfo.State.ENQUEUED ->
            CompactMenuRow(
                title = stringResource(R.string.downloading_flac_ellipsis),
                subtitle = stringResource(R.string.tap_to_cancel),
                leadingContent = { DownloadProgress() },
                onClick = {
                    WorkManager.getInstance(context).cancelUniqueWork("flac_download_${state.trackUrl}")
                },
                index = 0,
                count = 2,
            )

        hasLocalFlac ->
            CompactMenuRow(
                title = stringResource(R.string.flac_downloaded),
                subtitle = stringResource(R.string.flac_downloaded_desc),
                iconResId = R.drawable.offline,
                isActive = true,
                activeIconTint = PlayerColors.Palette.success,
                onClick = {
                    FlacDownloader.deleteFlac(
                        context,
                        state.trackUrl,
                        state.title,
                        state.artist,
                        "",
                    )
                },
                index = 0,
                count = 2,
            )

        hasFlac ->
            CompactMenuRow(
                title = stringResource(R.string.playlist_format_flac_title),
                subtitle = stringResource(R.string.playlist_format_flac_desc, estimatedSize(PlaylistDownloadFormat.FLAC, state.durationMs, quality, flacBytesPerSecond)),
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
                index = 0,
                count = 2,
            )

        else ->
            CompactMenuRow(
                title = stringResource(R.string.playlist_format_flac_title),
                subtitle = stringResource(R.string.playlist_format_flac_needs_source),
                iconResId = R.drawable.download,
                showArrow = true,
                onClick = {
                    onDismissRequest()
                    openRoute(SettingsRoutes.AUDIO_LAB_QUALITY)
                },
                index = 0,
                count = 2,
            )
    }
}

@Composable
private fun YoutubeDownloadRow(state: PlayerUiState) {
    val context = LocalContext.current
    val downloadUtil = LocalDownloadUtil.current
    val download by remember(state.trackUrl) { downloadUtil.getDownload(state.trackUrl) }
        .collectAsStateWithLifecycle(initialValue = null)
    val remove = {
        DownloadService.sendRemoveDownload(
            context,
            ExoDownloadService::class.java,
            state.trackUrl,
            false,
        )
    }

    when (download?.state) {
        Download.STATE_COMPLETED ->
            CompactMenuRow(
                title = stringResource(R.string.playlist_format_youtube_title),
                subtitle = stringResource(R.string.tap_to_delete_offline_cache),
                iconResId = R.drawable.offline,
                isActive = true,
                activeIconTint = PlayerColors.Palette.success,
                onClick = remove,
                index = 1,
                count = 2,
            )

        Download.STATE_QUEUED, Download.STATE_DOWNLOADING ->
            CompactMenuRow(
                title = stringResource(R.string.downloading_ellipsis),
                subtitle = stringResource(R.string.tap_to_cancel),
                leadingContent = { DownloadProgress() },
                onClick = remove,
                index = 1,
                count = 2,
            )

        else ->
            CompactMenuRow(
                title = stringResource(R.string.playlist_format_youtube_title),
                subtitle = stringResource(R.string.playlist_format_youtube_desc, estimatedSize(PlaylistDownloadFormat.YOUTUBE, state.durationMs)),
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
                index = 1,
                count = 2,
            )
    }
}

@Composable
private fun DownloadProgress() {
    CircularWavyProgressIndicator(
        modifier = Modifier.size(20.dp),
        color = Color.White
    )
}

private fun estimatedSize(
    format: PlaylistDownloadFormat,
    durationMs: Long,
    quality: FlacQuality = FlacQuality.CD,
    flacBytesPerSecond: Long? = null,
): String =
    PlaylistDownloadProgressCalculator.formatBytes(
        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(
            trackCount = 1,
            format = format,
            flacQuality = quality,
            totalSeconds = PlaylistDownloadProgressCalculator.totalSeconds(listOf((durationMs / 1000).toInt())),
            flacBytesPerSecond = flacBytesPerSecond,
        ),
    )
