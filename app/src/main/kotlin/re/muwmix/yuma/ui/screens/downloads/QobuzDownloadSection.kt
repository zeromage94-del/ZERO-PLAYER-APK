package re.muwmix.yuma.ui.screens.downloads

import re.muwmix.yuma.download.FlacDownloader.FlacFailureReason
import re.muwmix.yuma.downloads.QobuzFailedItem
import re.muwmix.yuma.ui.theme.yumaSegmentPosition
import re.muwmix.yuma.ui.theme.yumaGlassCard
import re.muwmix.yuma.ui.theme.YumaSegmentPosition
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.settings.SettingsAnimations
import re.muwmix.yuma.app.init.EmbeddedCover
import coil3.request.ImageRequest
import coil3.compose.AsyncImage
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.size
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.QobuzDownloadedItem
import re.muwmix.yuma.downloads.QobuzQueueUiModel
import re.muwmix.yuma.downloads.QobuzQueuedTrack
import re.muwmix.yuma.ui.component.YumaDropdownMenu
import re.muwmix.yuma.ui.component.YumaDropdownMenuItem
import re.muwmix.yuma.ui.screens.settings.components.segmentedSettingsItemShape
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.utils.formatFileSize
import re.muwmix.yuma.viewmodels.QobuzAlbumGroup
import re.muwmix.yuma.viewmodels.QobuzGroupMode
import kotlin.math.roundToInt

private const val CONTENT_TYPE_QOBUZ_HEADER = "qobuz_header"
private const val CONTENT_TYPE_QOBUZ_ENTRY = "qobuz_entry"
private const val CONTENT_TYPE_QOBUZ_ALBUM = "qobuz_album"
private const val CONTENT_TYPE_QOBUZ_QUEUE = "qobuz_queue"
private const val CONTENT_TYPE_QOBUZ_FAILED = "qobuz_failed"
private val DownloadCoverSize = 56.dp

/** Seção "FLAC/MP3 (Qobuz)" da aba Baixados: arquivos reais, agrupáveis por faixas ou álbuns. */
internal fun LazyListScope.qobuzDownloadSection(
    items: List<QobuzDownloadedItem>,
    albumGroups: List<QobuzAlbumGroup>,
    groupMode: QobuzGroupMode,
    expandedAlbumKeys: Set<String>,
    onToggleGroupMode: () -> Unit,
    onToggleExpandAlbum: (String) -> Unit,
    onPlayAlbum: (QobuzAlbumGroup) -> Unit,
    onPlay: (QobuzDownloadedItem) -> Unit,
    onPlayNext: (QobuzDownloadedItem) -> Unit = {},
    onAddToQueue: (QobuzDownloadedItem) -> Unit = {},
    onAddToPlaylist: (QobuzDownloadedItem) -> Unit = {},
    onGoToAlbum: (QobuzDownloadedItem) -> Unit = {},
    onGoToArtist: (QobuzDownloadedItem) -> Unit = {},
    onShare: (QobuzDownloadedItem) -> Unit = {},
    onShowDetails: (QobuzDownloadedItem) -> Unit = {},
    onRemoveAll: () -> Unit,
    onRemove: (QobuzDownloadedItem) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "qobuz_header", contentType = CONTENT_TYPE_QOBUZ_HEADER) {
        Row(
            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.downloads_qobuz_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                val subtitle =
                    if (groupMode == QobuzGroupMode.ALBUMS) {
                        stringResource(
                            R.string.downloads_qobuz_albums_summary,
                            albumGroups.size,
                            items.size,
                        )
                    } else {
                        pluralStringResource(R.plurals.n_song, items.size, items.size)
                    }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            YdsHeaderActionButton(
                icon = if (groupMode == QobuzGroupMode.ALBUMS) R.drawable.music_note else R.drawable.album,
                contentDescription =
                    stringResource(
                        if (groupMode == QobuzGroupMode.ALBUMS) {
                            R.string.downloads_group_by_tracks
                        } else {
                            R.string.downloads_group_by_albums
                        },
                    ),
                onClick = onToggleGroupMode,
            )
            YdsHeaderActionButton(
                icon = R.drawable.delete,
                contentDescription = stringResource(R.string.downloads_qobuz_remove_all),
                onClick = onRemoveAll,
            )
        }
    }
    item(key = "qobuz_header_gap") { Spacer(Modifier.height(6.dp)) }
    if (groupMode == QobuzGroupMode.ALBUMS) {
        val hasExpanded = expandedAlbumKeys.isNotEmpty() && albumGroups.any { it.key in expandedAlbumKeys }
        if (!hasExpanded) {
            itemsIndexed(
                items = albumGroups,
                key = { _, group -> "qobuz_album:${group.key}" },
                contentType = { _, _ -> CONTENT_TYPE_QOBUZ_ALBUM },
            ) { index, group ->
                QobuzAlbumRow(
                    group = group,
                    expanded = false,
                    shape = segmentedSettingsItemShape(index, albumGroups.size),
                    position = yumaSegmentPosition(index, albumGroups.size),
                    onToggleExpand = { onToggleExpandAlbum(group.key) },
                    onPlayAlbum = { onPlayAlbum(group) },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                )
            }
        } else {
            albumGroups.forEach { group ->
                val isExpanded = group.key in expandedAlbumKeys
                val groupCount = if (isExpanded) 1 + group.tracks.size else 1
                item(
                    key = "qobuz_album:${group.key}",
                    contentType = CONTENT_TYPE_QOBUZ_ALBUM,
                ) {
                    QobuzAlbumRow(
                        group = group,
                        expanded = isExpanded,
                        shape = segmentedSettingsItemShape(0, groupCount),
                        position = yumaSegmentPosition(0, groupCount),
                        onToggleExpand = { onToggleExpandAlbum(group.key) },
                        onPlayAlbum = { onPlayAlbum(group) },
                        modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                    )
                }
                if (isExpanded) {
                    group.tracks.forEachIndexed { trackIndex, track ->
                        item(
                            key = "qobuz_album_track:${group.key}:${track.songId}",
                            contentType = CONTENT_TYPE_QOBUZ_ENTRY,
                        ) {
                            QobuzDownloadRow(
                                item = track,
                                shape = segmentedSettingsItemShape(1 + trackIndex, groupCount),
                                position = yumaSegmentPosition(1 + trackIndex, groupCount),
                                onPlay = { onPlay(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onGoToAlbum = { onGoToAlbum(track) },
                                onGoToArtist = { onGoToArtist(track) },
                                onShare = { onShare(track) },
                                onShowDetails = { onShowDetails(track) },
                                onRemove = { onRemove(track) },
                                modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
                            )
                        }
                    }
                }
            }
        }
    } else {
        itemsIndexed(
            items = items,
            key = { _, item -> "qobuz:${item.songId}" },
            contentType = { _, _ -> CONTENT_TYPE_QOBUZ_ENTRY },
        ) { index, item ->
            QobuzDownloadRow(
                item = item,
                shape = segmentedSettingsItemShape(index, items.size),
                position = yumaSegmentPosition(index, items.size),
                onPlay = { onPlay(item) },
                onPlayNext = { onPlayNext(item) },
                onAddToQueue = { onAddToQueue(item) },
                onAddToPlaylist = { onAddToPlaylist(item) },
                onGoToAlbum = { onGoToAlbum(item) },
                onGoToArtist = { onGoToArtist(item) },
                onShare = { onShare(item) },
                onShowDetails = { onShowDetails(item) },
                onRemove = { onRemove(item) },
                modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
            )
        }
    }
    item(key = "qobuz_spacer") { Spacer(Modifier.height(SettingsDimensions.SectionSpacing)) }
}

@Composable
private fun QobuzAlbumRow(
    group: QobuzAlbumGroup,
    expanded: Boolean,
    shape: Shape,
    position: YumaSegmentPosition,
    onToggleExpand: () -> Unit,
    onPlayAlbum: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYumaColors.current
    val coverItem = group.tracks.firstOrNull()
    Row(
        modifier =
            modifier
                .yumaClickable(pressedScale = SettingsAnimations.PressScale, onClick = onToggleExpand)
                .yumaGlassCard(
                    shape = shape,
                    backgroundColor = colors.glassBackground,
                    borderColor = colors.glassBorder,
                    position = position,
                    strokeWidth = SettingsDimensions.GlassBorderThickness,
                ).clip(shape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DownloadedCover(thumbnailUrl = coverItem?.thumbnailUrl, fileUri = coverItem?.fileUri)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = group.album,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val tracksLabel = pluralStringResource(R.plurals.n_song, group.tracks.size, group.tracks.size)
            val subtitle = listOf(group.artist, tracksLabel).filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DownloadFormatLine(badge = group.topBadge, sizeBytes = group.totalBytes)
        }
        YdsHeaderActionButton(
            icon = R.drawable.play,
            contentDescription = stringResource(R.string.play_all),
            onClick = onPlayAlbum,
        )
        YdsHeaderActionButton(
            icon = if (expanded) R.drawable.expand_less else R.drawable.expand_more,
            contentDescription = group.album,
            onClick = onToggleExpand,
        )
    }
}

@Composable
private fun QobuzDownloadRow(
    item: QobuzDownloadedItem,
    shape: Shape,
    position: YumaSegmentPosition,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onGoToAlbum: () -> Unit,
    onGoToArtist: () -> Unit,
    onShare: () -> Unit,
    onShowDetails: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYumaColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier =
            modifier
                .yumaClickable(pressedScale = SettingsAnimations.PressScale, onClick = onPlay)
                .yumaGlassCard(
                    shape = shape,
                    backgroundColor = colors.glassBackground,
                    borderColor = colors.glassBorder,
                    position = position,
                    strokeWidth = SettingsDimensions.GlassBorderThickness,
                ).clip(shape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DownloadedCover(thumbnailUrl = item.thumbnailUrl, fileUri = item.fileUri)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOf(item.artist, item.album).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DownloadFormatLine(badge = item.badge, sizeBytes = item.sizeBytes)
        }
        Box {
            YdsHeaderActionButton(
                icon = R.drawable.more_vert,
                contentDescription = stringResource(R.string.more_options),
                onClick = { menuExpanded = true },
            )
            YumaDropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                YumaDropdownMenuItem(
                    text = stringResource(R.string.play),
                    selected = false,
                    onClick = {
                        menuExpanded = false
                        onPlay()
                    },
                )
                YumaDropdownMenuItem(
                    text = stringResource(R.string.play_next),
                    selected = false,
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    },
                )
                YumaDropdownMenuItem(
                    text = stringResource(R.string.add_to_queue),
                    selected = false,
                    onClick = {
                        menuExpanded = false
                        onAddToQueue()
                    },
                )
                YumaDropdownMenuItem(
                    text = stringResource(R.string.add_to_playlist),
                    selected = false,
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist()
                    },
                )
                if (item.album.isNotBlank()) {
                    YumaDropdownMenuItem(
                        text = stringResource(R.string.downloads_go_to_album),
                        selected = false,
                        onClick = {
                            menuExpanded = false
                            onGoToAlbum()
                        },
                    )
                }
                if (item.artist.isNotBlank()) {
                    YumaDropdownMenuItem(
                        text = stringResource(R.string.downloads_go_to_artist),
                        selected = false,
                        onClick = {
                            menuExpanded = false
                            onGoToArtist()
                        },
                    )
                }
                if (item.fileUri != null) {
                    YumaDropdownMenuItem(
                        text = stringResource(R.string.share),
                        selected = false,
                        onClick = {
                            menuExpanded = false
                            onShare()
                        },
                    )
                }
                YumaDropdownMenuItem(
                    text = stringResource(R.string.downloads_file_details_title),
                    selected = false,
                    onClick = {
                        menuExpanded = false
                        onShowDetails()
                    },
                )
                YumaDropdownMenuItem(
                    text = stringResource(R.string.remove_download),
                    selected = false,
                    onClick = {
                        menuExpanded = false
                        onRemove()
                    },
                )
            }
        }
    }
}

@Composable
internal fun QobuzFileDetailsDialog(
    item: QobuzDownloadedItem,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.downloads_file_details_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (item.artist.isNotBlank()) {
                    Text(
                        text = listOf(item.artist, item.album).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                FileDetailLine(stringResource(R.string.downloads_file_details_codec), item.codec?.uppercase() ?: item.badge)
                item.sampleRateHz?.let { hz ->
                    val khz = if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(java.util.Locale.US, "%.1f kHz", hz / 1000.0)
                    FileDetailLine(stringResource(R.string.downloads_file_details_sample_rate), khz)
                }
                item.bitsPerSample?.let { bits ->
                    FileDetailLine(stringResource(R.string.downloads_file_details_bit_depth), "$bits-bit")
                }
                item.bitrateBps?.let { bps ->
                    FileDetailLine(stringResource(R.string.downloads_file_details_bitrate), "${bps / 1000} kbps")
                }
                if (item.sizeBytes > 0L) {
                    FileDetailLine(stringResource(R.string.downloads_file_details_size), formatFileSize(item.sizeBytes))
                }
                item.fileUri?.let { uri ->
                    FileDetailLine(stringResource(R.string.downloads_file_details_path), Uri.decode(uri.toString()))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
    )
}

@Composable
private fun FileDetailLine(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Capa do banco; sem ela (ou sem rede para buscá-la), a que está gravada no próprio arquivo. */
@Composable
private fun DownloadedCover(
    thumbnailUrl: String?,
    fileUri: Uri?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { DownloadCoverSize.roundToPx() }
    var useFile by remember(thumbnailUrl, fileUri) { mutableStateOf(thumbnailUrl == null) }
    val source: Any? = if (useFile) fileUri?.let(::EmbeddedCover) else thumbnailUrl
    val request =
        remember(source, sizePx) {
            ImageRequest.Builder(context).data(source).size(sizePx).build()
        }
    val placeholder = painterResource(R.drawable.music_note)
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        placeholder = placeholder,
        error = placeholder,
        fallback = placeholder,
        onError = { if (!useFile && fileUri != null) useFile = true },
        modifier = modifier.size(DownloadCoverSize).clip(RoundedCornerShape(SettingsDimensions.LibrarySmallRadius)),
    )
}

/** Selo de formato e tamanho do arquivo, embaixo do nome da faixa. */
@Composable
internal fun DownloadFormatLine(
    badge: String,
    sizeBytes: Long,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CodecBadge(badge)
        if (sizeBytes > 0L) {
            Text(
                text = formatFileSize(sizeBytes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** Fila expansível do Qobuz na aba "Em andamento": faixa atual, velocidade/ETA, lista de próximas, pausar/retomar e cancelar faixa individual. */
internal fun LazyListScope.qobuzQueueItem(
    queue: QobuzQueueUiModel,
    expanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
    onPauseQueue: () -> Unit = {},
    onResumeQueue: () -> Unit = {},
    onCancelTrack: (String) -> Unit = {},
    onCancel: () -> Unit,
) {
    if (queue.count == 0) return
    item(key = "qobuz_queue", contentType = CONTENT_TYPE_QOBUZ_QUEUE) {
        Surface(
            shape = segmentedSettingsItemShape(0, 1),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .yumaClickable(onClick = onToggleExpand),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = stringResource(R.string.downloads_qobuz_title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        val songs = pluralStringResource(R.plurals.n_song, queue.count, queue.count)
                        val speed = stringResource(R.string.download_speed, formatFileSize(queue.speedBytesPerSecond))
                        val pctText = queue.progress?.let { "${(it * 100f).roundToInt()}%" }
                        val etaText = queue.estimatedRemainingSeconds?.let { sec ->
                            PlaylistDownloadProgressCalculator.formatEta(sec)
                                ?.takeIf(String::isNotBlank)
                                ?.let { formatted -> stringResource(R.string.downloads_queue_eta, formatted) }
                        }
                        val statusDetail =
                            when {
                                queue.isPaused -> "$songs · ${stringResource(R.string.downloads_queue_paused)}"
                                queue.progress != null ->
                                    listOfNotNull(songs, pctText, speed.takeIf { queue.speedBytesPerSecond > 0L }, etaText)
                                        .joinToString(" · ")
                                queue.retryingCount > 0 -> "$songs · ${stringResource(R.string.qobuz_queue_retrying)}"
                                queue.waitingCount == queue.count && queue.count > 0 ->
                                    "$songs · ${stringResource(R.string.qobuz_queue_waiting)}"
                                else -> songs
                            }
                        Text(
                            text = statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val activeTrack = queue.items.firstOrNull { it.isRunning }
                        if (!expanded && activeTrack != null) {
                            Text(
                                text = listOf(activeTrack.title, activeTrack.artist).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (queue.fallbackCount > 0) {
                            Text(
                                text = stringResource(R.string.qobuz_queue_fallback_summary, queue.fallbackCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                    YdsHeaderActionButton(
                        icon = if (queue.isPaused) R.drawable.play else R.drawable.pause,
                        contentDescription =
                            stringResource(
                                if (queue.isPaused) R.string.downloads_queue_resume else R.string.downloads_queue_pause,
                            ),
                        onClick = if (queue.isPaused) onResumeQueue else onPauseQueue,
                    )
                    if (queue.items.isNotEmpty()) {
                        YdsHeaderActionButton(
                            icon = if (expanded) R.drawable.expand_less else R.drawable.expand_more,
                            contentDescription =
                                stringResource(
                                    if (expanded) R.string.downloads_queue_collapse else R.string.downloads_queue_expand,
                                ),
                            onClick = onToggleExpand,
                        )
                    }
                    YdsHeaderActionButton(
                        icon = R.drawable.close,
                        contentDescription = stringResource(android.R.string.cancel),
                        onClick = onCancel,
                    )
                }
                queue.progress?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
                if (expanded && queue.items.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        queue.items.forEach { track ->
                            QobuzQueueTrackRow(
                                track = track,
                                onCancel = { onCancelTrack(track.songId) },
                            )
                        }
                    }
                }
            }
        }
    }
    item(key = "qobuz_queue_gap") { Spacer(Modifier.height(6.dp)) }
}

@Composable
private fun QobuzQueueTrackRow(
    track: QobuzQueuedTrack,
    onCancel: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (track.isRunning) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val statusSub =
                when {
                    track.isPaused -> stringResource(R.string.downloads_queue_paused)
                    track.isRunning && track.progress != null -> {
                        val pct = "${(track.progress!! * 100f).roundToInt()}%"
                        val speed =
                            if (track.speedBytesPerSecond > 0L) {
                                stringResource(R.string.download_speed, formatFileSize(track.speedBytesPerSecond))
                            } else {
                                null
                            }
                        val eta =
                            track.estimatedRemainingSeconds?.let { sec ->
                                PlaylistDownloadProgressCalculator.formatEta(sec)
                                    ?.takeIf(String::isNotBlank)
                                    ?.let { f -> stringResource(R.string.downloads_queue_eta, f) }
                            }
                        listOfNotNull(track.artist.takeIf(String::isNotBlank), pct, speed, eta).joinToString(" · ")
                    }
                    track.isRetrying -> listOfNotNull(track.artist.takeIf(String::isNotBlank), stringResource(R.string.qobuz_queue_retrying)).joinToString(" · ")
                    else -> listOfNotNull(track.artist.takeIf(String::isNotBlank), stringResource(R.string.qobuz_queue_waiting)).joinToString(" · ")
                }
            if (statusSub.isNotBlank()) {
                Text(
                    text = statusSub,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (track.isRunning) {
                val p = track.progress
                if (p != null) {
                    LinearProgressIndicator(
                        progress = { p },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
        YdsHeaderActionButton(
            icon = R.drawable.close,
            contentDescription = stringResource(R.string.downloads_queue_cancel_track),
            onClick = onCancel,
        )
    }
}

/** Faixas do Qobuz que falharam, cada uma com ações individuais: tentar novamente, baixar pelo YouTube e dispensar. */
internal fun LazyListScope.qobuzFailedItems(
    items: List<QobuzFailedItem>,
    onRetryItem: (QobuzFailedItem) -> Unit = {},
    onFallbackToYouTube: (QobuzFailedItem) -> Unit = {},
    onDismissItem: (QobuzFailedItem) -> Unit = {},
) {
    if (items.isEmpty()) return
    itemsIndexed(
        items = items,
        key = { _, item -> "qobuz_failed:${item.songId}" },
        contentType = { _, _ -> CONTENT_TYPE_QOBUZ_FAILED },
    ) { index, item ->
        Surface(
            shape = segmentedSettingsItemShape(index, items.size),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.artist.isNotBlank()) {
                        Text(
                            text = item.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = item.reasonText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                YdsHeaderActionButton(
                    icon = R.drawable.replay,
                    contentDescription = stringResource(R.string.downloads_failed_retry_track),
                    onClick = { onRetryItem(item) },
                )
                YdsHeaderActionButton(
                    icon = R.drawable.download,
                    contentDescription = stringResource(R.string.downloads_failed_fallback_yt),
                    onClick = { onFallbackToYouTube(item) },
                )
                YdsHeaderActionButton(
                    icon = R.drawable.close,
                    contentDescription = stringResource(R.string.downloads_failed_dismiss),
                    onClick = { onDismissItem(item) },
                )
            }
        }
    }
    item(key = "qobuz_failed_gap") { Spacer(Modifier.height(6.dp)) }
}

@Composable
private fun QobuzFailedItem.reasonText(): String =
    when {
        httpCode == 429 -> stringResource(R.string.qobuz_failed_rate_limited)
        httpCode != null && reason == FlacFailureReason.NETWORK_ERROR -> stringResource(R.string.qobuz_failed_http, httpCode)
        else ->
            stringResource(
                when (reason) {
                    FlacFailureReason.MISSING_INPUT -> R.string.qobuz_failed_missing_input
                    FlacFailureReason.STORAGE_UNAVAILABLE -> R.string.qobuz_failed_storage
                    FlacFailureReason.SOURCE_UNAVAILABLE -> R.string.qobuz_failed_source
                    FlacFailureReason.NETWORK_ERROR -> R.string.qobuz_failed_network
                    FlacFailureReason.TIMEOUT -> R.string.qobuz_failed_timeout
                    FlacFailureReason.INVALID_FORMAT -> R.string.qobuz_failed_invalid_format
                    FlacFailureReason.CORRUPT_FILE -> R.string.qobuz_failed_corrupt_file
                    FlacFailureReason.WRITE_ERROR -> R.string.qobuz_failed_write
                    FlacFailureReason.STORAGE_FULL -> R.string.qobuz_failed_storage_full
                    FlacFailureReason.UNKNOWN -> R.string.qobuz_failed_unknown
                    null -> R.string.download_failed_reason_not_saved
                },
            )
    }

/** Selo de codec/qualidade: FLAC 24-bit, FLAC 16-bit, MP3 320, YT, YT OPUS ou YT AAC. */
@Composable
internal fun CodecBadge(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Codec (OPUS/AAC) de cada download do YouTube Music, carregado de uma vez no [DownloadLibraryViewModel].
 * Antes cada linha visível abria o seu próprio Flow do Room durante o scroll.
 */
internal val LocalYoutubeCodecLabels = androidx.compose.runtime.compositionLocalOf<Map<String, String>> { emptyMap() }

/** IDs de downloads do YouTube Music originados de fallback do Qobuz (expostos de forma reativa pelo ViewModel). */
internal val LocalFallbackBadgeIds = androidx.compose.runtime.compositionLocalOf<Set<String>> { emptySet() }

/** Selo de um download do YouTube Music: "YT", codec real (OPUS/AAC) e "· Fallback" quando veio do Qobuz. */
@Composable
internal fun youtubeBadge(songId: String): String {
    val codec = LocalYoutubeCodecLabels.current[songId]
    val isFallback = songId in LocalFallbackBadgeIds.current
    val base = listOfNotNull("YT", codec).joinToString(" ")
    return if (isFallback) "$base · ${stringResource(R.string.download_badge_fallback)}" else base
}

internal fun youtubeCodecLabel(mimeType: String?, codecs: String?): String? {
    val all = "${mimeType.orEmpty()} ${codecs.orEmpty()}".lowercase()
    return when {
        "opus" in all || "webm" in all -> "OPUS"
        "mp4a" in all || "aac" in all || "audio/mp4" in all -> "AAC"
        else -> null
    }
}
