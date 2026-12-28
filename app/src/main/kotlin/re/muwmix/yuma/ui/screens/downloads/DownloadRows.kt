/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.app.init.EmbeddedCover
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.QobuzDownloadedItem
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.QobuzFailedItem
import re.muwmix.yuma.downloads.QobuzQueuedTrack
import re.muwmix.yuma.ui.component.YumaDropdownMenu
import re.muwmix.yuma.ui.component.YumaDropdownMenuItem
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.ZeroQualityBadge
import re.muwmix.yuma.ui.component.quality.audioQualityOf
import re.muwmix.yuma.ui.screens.library.LibraryToolButton
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.utils.formatFileSize
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.viewmodels.DownloadLibraryViewModel
import re.muwmix.yuma.viewmodels.DownloadedItem
import re.muwmix.yuma.viewmodels.QobuzAlbumGroup

private val RowMinHeight = 64.dp
private val CoverSize = 48.dp
private val RingSize = 36.dp
private const val LARGE_FONT_SCALE = 1.3f
private const val NARROW_WIDTH_DP = 360

/** Id do MP3 na API do Qobuz; os outros formatos são FLAC. */
private const val MP3_FORMAT_ID = 5

/** Com letra grande ou tela estreita os botões descem para baixo do texto, que ganha outra linha. */
@Composable
private fun isTightRow(): Boolean {
    val density = LocalDensity.current
    val widthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    return density.fontScale > LARGE_FONT_SCALE || widthDp < NARROW_WIDTH_DP.dp
}

/** Linha de Downloads: capa, nome, selo do formato com texto de apoio e as ações. Em dourado, a que toca. */
@Composable
internal fun DownloadRow(
    title: String,
    detail: String,
    margin: Dp,
    modifier: Modifier = Modifier,
    thumbnailUrl: String? = null,
    fileUri: Uri? = null,
    @DrawableRes iconRes: Int = R.drawable.music_note,
    quality: AudioQuality? = null,
    isActive: Boolean = false,
    isError: Boolean = false,
    isNested: Boolean = false,
    detailMaxLines: Int = 1,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val isLargeFont = LocalDensity.current.fontScale > LARGE_FONT_SCALE
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RowMinHeight)
            .then(if (onClick != null) Modifier.yumaClickable(onLongClick = onLongClick, onClick = onClick) else Modifier)
            .semantics { selected = isActive }
            // O botão tem folga própria em volta do ícone: com 4 dp o desenho fica alinhado à margem.
            .padding(start = if (isNested) margin + 16.dp else margin, end = margin - 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        DownloadCover(thumbnailUrl, fileUri, iconRes)
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) colors.primary else colors.onSurface,
                maxLines = if (isLargeFont) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            val badge = @Composable {
                quality?.let {
                    ZeroQualityBadge(
                        quality = it,
                        palette = if (colors.surface.luminance() > 0.5f) ZeroPalette.Light else ZeroPalette.Dark,
                    )
                }
            }
            if (isLargeFont) badge()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isLargeFont) badge()
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) colors.error else colors.onSurfaceVariant,
                    maxLines = if (isLargeFont) 3 else detailMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            below?.invoke()
        }
        trailing()
    }
}

/** Capa do banco; sem ela (ou sem rede para buscá-la), a que está gravada no próprio arquivo. */
@Composable
private fun DownloadCover(
    thumbnailUrl: String?,
    fileUri: Uri?,
    @DrawableRes iconRes: Int,
) {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { CoverSize.roundToPx() }
    var useFile by remember(thumbnailUrl, fileUri) { mutableStateOf(thumbnailUrl == null) }
    var isMissing by remember(thumbnailUrl, fileUri) { mutableStateOf(false) }
    val source: Any? = if (useFile) fileUri?.let(::EmbeddedCover) else thumbnailUrl
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(CoverSize)
            .clip(RoundedCornerShape(ZeroRadius.Small))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        // Só quando não há mesmo capa: enquanto ela carrega, o ícone piscava em todas as linhas.
        if (source == null || isMissing) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
        if (source != null) {
            AsyncImage(
                model = remember(source, sizePx) { ImageRequest.Builder(context).data(source).size(sizePx).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { if (!useFile && fileUri != null) useFile = true else isMissing = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Anel de progresso com o X que cancela. Sem [progress] conhecido, gira; parado, mostra só o trilho. */
@Composable
private fun CancelRing(
    progress: Float?,
    isRunning: Boolean,
    onCancel: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // O anel, mais largo que um ícone, termina na margem da tela.
    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(end = 6.dp).size(48.dp)) {
        if (isRunning && progress == null && !LocalAnimationsDisabled.current) {
            CircularProgressIndicator(
                color = colors.onSurface,
                trackColor = colors.surfaceContainerHighest,
                strokeWidth = 3.dp,
                modifier = Modifier.size(RingSize),
            )
        } else {
            CircularProgressIndicator(
                progress = { progress ?: 0f },
                color = colors.onSurface,
                trackColor = colors.surfaceContainerHighest,
                strokeWidth = 3.dp,
                gapSize = 0.dp,
                modifier = Modifier.size(RingSize),
            )
        }
        IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.close),
                contentDescription = stringResource(R.string.downloads_queue_cancel_track),
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
internal fun ActiveDownloadRow(
    active: ActiveDownload,
    coverUrls: Map<String, String>,
    margin: Dp,
    viewModel: DownloadLibraryViewModel,
) {
    when (active) {
        is ActiveDownload.Flac -> FlacQueueRow(active.track, coverUrls[active.track.songId], margin, viewModel)
        is ActiveDownload.FlacFailed -> FlacFailedRow(active.item, coverUrls[active.item.songId], margin, viewModel)
        is ActiveDownload.YouTube -> YouTubeActiveRow(active.entry, margin, viewModel)
    }
}

@Composable
private fun FlacQueueRow(
    track: QobuzQueuedTrack,
    coverUrl: String?,
    margin: Dp,
    viewModel: DownloadLibraryViewModel,
) {
    val detail =
        when {
            track.isPaused -> joinByBullet(track.artist, stringResource(R.string.downloads_queue_paused))
            track.isRunning ->
                transferText(track.progress, track.speedBytesPerSecond, track.estimatedRemainingSeconds)
                    .ifEmpty { track.artist }
            track.isRetrying -> joinByBullet(track.artist, stringResource(R.string.qobuz_queue_retrying))
            else -> joinByBullet(track.artist, stringResource(R.string.downloads_in_queue))
        }
    DownloadRow(
        title = track.title,
        detail = detail,
        margin = margin,
        thumbnailUrl = coverUrl,
        // Na fila só se sabe o formato pedido; a profundidade real aparece quando o arquivo chega.
        quality = track.formatId?.let { audioQualityOf(codec = if (it == MP3_FORMAT_ID) "mp3" else "flac") },
        trailing = {
            CancelRing(track.progress, track.isRunning) { viewModel.cancelQobuzTrack(track.songId) }
        },
    )
}

@Composable
private fun transferText(progress: Float?, speedBytesPerSecond: Long, remainingSeconds: Long?): String =
    joinByBullet(
        progress?.let { stringResource(R.string.download_progress_percent, (it * 100f).roundToInt()) },
        if (speedBytesPerSecond > 0L) stringResource(R.string.download_speed, formatFileSize(speedBytesPerSecond)) else null,
        PlaylistDownloadProgressCalculator.formatEta(remainingSeconds),
    )

@Composable
private fun FlacFailedRow(
    item: QobuzFailedItem,
    coverUrl: String?,
    margin: Dp,
    viewModel: DownloadLibraryViewModel,
) {
    val isTight = isTightRow()
    val youTubeButton = @Composable {
        FilledTonalButton(
            onClick = { viewModel.fallbackQobuzTrackToYouTube(item) },
            colors =
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) {
            Text(stringResource(R.string.downloads_use_youtube), maxLines = 1)
        }
    }
    DownloadRow(
        title = item.title,
        detail = item.reasonText(),
        margin = margin,
        thumbnailUrl = coverUrl,
        isError = true,
        detailMaxLines = 3,
        below = if (isTight) youTubeButton else null,
        trailing = {
            if (!isTight) youTubeButton()
            RowMenu { close ->
                RowMenuItem(R.string.downloads_failed_retry_track, close) { viewModel.retryFailedQobuzTrack(item.songId) }
                RowMenuItem(R.string.downloads_failed_dismiss, close) { viewModel.dismissFailedQobuzTrack(item.songId) }
            }
        },
    )
}

@Composable
private fun YouTubeActiveRow(
    entry: DownloadEntryUiModel,
    margin: Dp,
    viewModel: DownloadLibraryViewModel,
) {
    val isQueued = entry.downloadState == Download.STATE_QUEUED
    val isRunning = !entry.paused && !entry.failed && !isQueued
    // Numa coleção em que tudo já terminou (certo ou com erro) não há o que pausar, só tentar de novo.
    val hasPendingWork =
        if (entry.isCollection) entry.completedCount + entry.failedCount < entry.totalCount else !entry.failed
    val count =
        when {
            !entry.isCollection -> null
            entry.failed -> stringResource(R.string.download_batch_mixed_counts, entry.completedCount, entry.failedCount)
            entry.failedCount > 0 ->
                stringResource(
                    R.string.download_collection_progress_with_failures,
                    entry.completedCount,
                    entry.totalCount,
                    entry.failedCount,
                )
            else -> stringResource(R.string.download_collection_progress, entry.completedCount, entry.totalCount)
        }
    val detail =
        when {
            entry.isCollection && entry.paused -> joinByBullet(count, stringResource(R.string.downloads_queue_paused))
            entry.isCollection -> joinByBullet(count, transferText(null, entry.speedBytesPerSecond, null))
            entry.failed -> stringResource(entry.failureReason.labelRes())
            entry.paused -> joinByBullet(entry.supportingText, stringResource(R.string.downloads_queue_paused))
            isQueued -> joinByBullet(entry.supportingText, stringResource(R.string.downloads_in_queue))
            else -> joinByBullet(YOUTUBE_LABEL, transferText(entry.progress, entry.speedBytesPerSecond, null))
        }
    DownloadRow(
        title = entry.title,
        detail = detail,
        margin = margin,
        thumbnailUrl = entry.thumbnailUrl,
        iconRes = entry.iconRes(),
        isError = entry.failed,
        detailMaxLines = 2,
        onClick = { viewModel.open(entry) },
        trailing = {
            if (entry.failed || entry.failedCount > 0) {
                LibraryToolButton(
                    iconRes = R.drawable.replay,
                    label = stringResource(R.string.retry_failed_downloads),
                    onClick = { viewModel.retryFailed(entry) },
                )
            }
            if (hasPendingWork) {
                LibraryToolButton(
                    iconRes = if (entry.paused) R.drawable.play else R.drawable.pause,
                    label = stringResource(if (entry.paused) R.string.resume_download else R.string.pause_download),
                    onClick = { if (entry.paused) viewModel.resume(entry) else viewModel.pause(entry) },
                )
            }
            CancelRing(entry.progress, isRunning) { viewModel.cancel(entry) }
        },
    )
}

/** Ações de uma música baixada que abrem algo fora do ViewModel. */
@Stable
internal class DownloadItemActions(
    val onAddToPlaylist: (DownloadedItem) -> Unit,
    val onShare: (QobuzDownloadedItem) -> Unit,
    val onShowDetails: (QobuzDownloadedItem) -> Unit,
)

@Composable
internal fun DownloadedItemRow(
    item: DownloadedItem,
    quality: AudioQuality?,
    isFallback: Boolean,
    isActive: Boolean,
    margin: Dp,
    viewModel: DownloadLibraryViewModel,
    actions: DownloadItemActions,
    isNested: Boolean = false,
) {
    val file = (item as? DownloadedItem.File)?.item
    val metadata = (item as? DownloadedItem.YouTube)?.entry?.playbackMetadata
    var isMenuOpen by remember { mutableStateOf(false) }
    DownloadRow(
        title = item.title,
        detail =
            joinByBullet(
                item.artist,
                if (item.sizeBytes > 0L) formatFileSize(item.sizeBytes) else null,
                if (isFallback) stringResource(R.string.downloads_instead_of_flac) else null,
            ),
        margin = margin,
        thumbnailUrl = file?.thumbnailUrl ?: (item as? DownloadedItem.YouTube)?.entry?.thumbnailUrl,
        fileUri = file?.fileUri,
        quality = quality,
        isActive = isActive,
        isNested = isNested,
        onClick = { viewModel.play(item) },
        onLongClick = { isMenuOpen = true },
        trailing = {
            RowMenu(isOpen = isMenuOpen, onOpenChange = { isMenuOpen = it }) { close ->
                RowMenuItem(R.string.play, close) { viewModel.play(item) }
                RowMenuItem(R.string.play_next, close) { viewModel.playNext(item) }
                RowMenuItem(R.string.add_to_queue, close) { viewModel.addToQueue(item) }
                RowMenuItem(R.string.add_to_playlist, close) { actions.onAddToPlaylist(item) }
                if (!file?.album.isNullOrBlank() || metadata?.album != null) {
                    RowMenuItem(R.string.downloads_go_to_album, close) { viewModel.openAlbum(item.songId) }
                }
                if (!file?.artist.isNullOrBlank() || metadata?.artists.orEmpty().any { it.id != null }) {
                    RowMenuItem(R.string.downloads_go_to_artist, close) { viewModel.openArtist(item.songId) }
                }
                if (file != null) {
                    if (file.fileUri != null) RowMenuItem(R.string.share, close) { actions.onShare(file) }
                    RowMenuItem(R.string.downloads_file_details_title, close) { actions.onShowDetails(file) }
                }
                RowMenuItem(R.string.remove_download, close, destructive = true) {
                    when (item) {
                        is DownloadedItem.File -> viewModel.requestRemoveQobuz(listOf(item.item))
                        is DownloadedItem.YouTube -> viewModel.requestRemove(item.entry)
                    }
                }
            }
        },
    )
}

/** Álbum de arquivos FLAC/MP3: tocar o abre para mostrar as faixas. */
@Composable
internal fun FileAlbumRow(
    group: QobuzAlbumGroup,
    isExpanded: Boolean,
    margin: Dp,
    onToggle: () -> Unit,
    viewModel: DownloadLibraryViewModel,
) {
    val cover = group.tracks.firstOrNull()
    val best = group.tracks.maxByOrNull { it.qualityRank }
    DownloadRow(
        title = group.album,
        detail =
            joinByBullet(
                group.artist,
                pluralStringResource(R.plurals.n_song, group.tracks.size, group.tracks.size),
                if (group.totalBytes > 0L) formatFileSize(group.totalBytes) else null,
            ),
        margin = margin,
        thumbnailUrl = cover?.thumbnailUrl,
        fileUri = cover?.fileUri,
        iconRes = R.drawable.album,
        quality = best?.audioQuality(),
        onClick = onToggle,
        trailing = {
            LibraryToolButton(R.drawable.play, stringResource(R.string.play_all), onClick = { viewModel.playQobuzAlbum(group) })
            ExpandButton(isExpanded, onToggle)
        },
    )
}

/** Álbum ou playlist baixada do YouTube Music. */
@Composable
internal fun YouTubeCollectionRow(
    entry: DownloadEntryUiModel,
    isExpanded: Boolean,
    margin: Dp,
    onToggle: () -> Unit,
    viewModel: DownloadLibraryViewModel,
) {
    DownloadRow(
        title = entry.title,
        detail =
            joinByBullet(
                entry.supportingText,
                pluralStringResource(R.plurals.n_song, entry.totalCount, entry.totalCount),
                if (entry.sizeBytes > 0L) formatFileSize(entry.sizeBytes) else null,
            ),
        margin = margin,
        thumbnailUrl = entry.thumbnailUrl,
        iconRes = entry.iconRes(),
        onClick = if (entry.children.isEmpty()) ({ viewModel.open(entry) }) else onToggle,
        trailing = {
            if (entry.children.isNotEmpty()) ExpandButton(isExpanded, onToggle)
            RowMenu { close ->
                RowMenuItem(R.string.download_batch_open, close) { viewModel.open(entry) }
                RowMenuItem(R.string.remove_download, close, destructive = true) { viewModel.requestRemove(entry) }
            }
        },
    )
}

@Composable
private fun ExpandButton(isExpanded: Boolean, onToggle: () -> Unit) {
    LibraryToolButton(
        iconRes = if (isExpanded) R.drawable.expand_less else R.drawable.expand_more,
        label = stringResource(if (isExpanded) R.string.content_desc_collapse else R.string.content_desc_expand),
        onClick = onToggle,
    )
}

/** Botão ⋮ de 48 dp com o próprio menu. */
@Composable
private fun RowMenu(content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    RowMenu(isOpen = isOpen, onOpenChange = { isOpen = it }, content = content)
}

@Composable
private fun RowMenu(
    isOpen: Boolean,
    onOpenChange: (Boolean) -> Unit,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    Box {
        LibraryToolButton(
            iconRes = R.drawable.more_vert,
            label = stringResource(R.string.more_options),
            onClick = { onOpenChange(true) },
        )
        YumaDropdownMenu(expanded = isOpen, onDismissRequest = { onOpenChange(false) }) {
            content { onOpenChange(false) }
        }
    }
}

@Composable
private fun RowMenuItem(@StringRes labelRes: Int, close: () -> Unit, destructive: Boolean = false, onClick: () -> Unit) {
    YumaDropdownMenuItem(
        text = stringResource(labelRes),
        selected = false,
        destructive = destructive,
        onClick = {
            close()
            onClick()
        },
    )
}

internal const val YOUTUBE_LABEL = "YouTube"

private fun DownloadEntryUiModel.iconRes(): Int =
    when {
        destinationRoute?.startsWith("album/") == true -> R.drawable.album
        destinationRoute != null -> R.drawable.queue_music
        else -> R.drawable.music_note
    }

/** Formato lido do arquivo. Do MP3 o bitrate só aparece quando foi medido. */
internal fun QobuzDownloadedItem.audioQuality(): AudioQuality? =
    audioQualityOf(
        codec = codec ?: badge.substringBefore(' '),
        bits = bitsPerSample ?: 0,
        sampleRateHz = sampleRateHz ?: 0,
        bitrateBps = bitrateBps ?: 0,
    )

