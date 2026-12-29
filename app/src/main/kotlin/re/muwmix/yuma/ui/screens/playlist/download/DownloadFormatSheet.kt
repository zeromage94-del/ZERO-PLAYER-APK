/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.playlist.download

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.FlacDownloadQualityKey
import re.muwmix.yuma.constants.FlacQuality
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadFormatOptions
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.loadFlacBytesPerSecond
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.ui.component.YumaSheetTokens
import re.muwmix.yuma.ui.main.LocalOpenRoute
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.ui.screens.playlist.spotify.availableDownloadBytes
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.zeroPillShape
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.ui.theme.zeroShape
import re.muwmix.yuma.ui.theme.zeroGroupShape

/** O que está sendo baixado: muda só o título e se há um nome para citar. */
internal enum class DownloadFormatTarget { Track, Album, Playlist, Selection, SongList }

/** Folha que pergunta o formato antes de baixar. A mesma para música, álbum, playlist e seleção. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadFormatSheet(
    name: String,
    trackCount: Int,
    totalSeconds: Long,
    target: DownloadFormatTarget,
    canDownloadFlac: Boolean,
    initialFormat: PlaylistDownloadFormat,
    onDismiss: () -> Unit,
    onConfirm: (PlaylistDownloadFormat) -> Unit,
) {
    val safeInitial = PlaylistDownloadFormatOptions.initialSelection(initialFormat, canDownloadFlac)
    var selected by remember(safeInitial) { mutableStateOf(safeInitial) }
    val context = LocalContext.current
    val openRoute = LocalOpenRoute.current
    val freeBytes by produceState<Long?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { availableDownloadBytes(context.applicationContext) }
    }
    val flacQuality by produceState(initialValue = FlacQuality.HI_RES) {
        value = withContext(Dispatchers.IO) {
            context.applicationContext.dataStore
                .getAsync(FlacDownloadQualityKey, FlacQuality.HI_RES.name)
                .toEnum(FlacQuality.HI_RES)
        }
    }

    val flacBytesPerSecond by produceState<Long?>(initialValue = null, flacQuality) {
        value = withContext(Dispatchers.IO) { loadFlacBytesPerSecond(context, flacQuality) }
    }

    fun estimatedBytes(format: PlaylistDownloadFormat): Long =
        PlaylistDownloadProgressCalculator.estimatePlaylistBytes(trackCount, format, flacQuality, totalSeconds, flacBytesPerSecond)

    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = zeroGroupShape(ZeroRadius.Sheet, 0.dp),
        containerColor = colors.surfaceContainerHigh,
        scrimColor = Color.Black.copy(alpha = YumaSheetTokens.ScrimMaxAlpha),
    ) {
        // O conteúdo rola e o botão fica sempre à vista, mesmo com a tela deitada.
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = YumaSheetTokens.ContentHorizontalPadding),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(target.titleRes()),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text =
                        joinByBullet(
                            name.takeIf { target != DownloadFormatTarget.Selection },
                            pluralStringResource(R.plurals.n_song, trackCount, trackCount)
                                .takeIf { target != DownloadFormatTarget.Track },
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                freeBytes?.let {
                    Text(
                        text =
                            stringResource(
                                R.string.playlist_download_free_space,
                                PlaylistDownloadProgressCalculator.formatBytes(it),
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.selectableGroup(),
            ) {
                // FLAC, 320 kbps e YouTube Music aparecem SEMPRE; sem fonte lossless, explica o que falta.
                for (option in PlaylistDownloadFormatOptions.options(canDownloadFlac)) {
                    val size = PlaylistDownloadProgressCalculator.formatBytes(estimatedBytes(option.format))
                    val titleRes = when (option.format) {
                        PlaylistDownloadFormat.FLAC -> R.string.playlist_format_flac_title
                        PlaylistDownloadFormat.MP3_320 -> R.string.playlist_format_mp3_320_title
                        PlaylistDownloadFormat.YOUTUBE -> R.string.playlist_format_youtube_title
                    }
                    val detailText = when (option.format) {
                        PlaylistDownloadFormat.YOUTUBE -> stringResource(R.string.playlist_format_youtube_desc, size)
                        PlaylistDownloadFormat.FLAC ->
                            if (option.enabled) {
                                stringResource(R.string.playlist_format_flac_desc, size)
                            } else {
                                stringResource(R.string.playlist_format_flac_needs_source)
                            }
                        PlaylistDownloadFormat.MP3_320 ->
                            if (option.enabled) {
                                stringResource(R.string.playlist_format_mp3_320_desc, size)
                            } else {
                                stringResource(R.string.playlist_format_mp3_320_needs_source)
                            }
                    }
                    FormatOption(
                        title = stringResource(titleRes),
                        detail = detailText,
                        isSelected = selected == option.format,
                        isEnabled = option.enabled,
                        showSetUpButton = !option.enabled && option.format == PlaylistDownloadFormat.FLAC,
                        onClick = { selected = option.format },
                        onSetUp = {
                            onDismiss()
                            openRoute(SettingsRoutes.AUDIO_LAB_QUALITY)
                        },
                    )
                }
            }

            freeBytes?.takeIf { estimatedBytes(selected) > it }?.let { free ->
                Text(
                    text =
                        stringResource(
                            R.string.playlist_download_low_space,
                            PlaylistDownloadProgressCalculator.formatBytes(estimatedBytes(selected)),
                            PlaylistDownloadProgressCalculator.formatBytes(free),
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onErrorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(zeroShape(ZeroRadius.Medium))
                        .background(colors.errorContainer)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            val notes =
                listOfNotNull(
                    if (canDownloadFlac) stringResource(R.string.download_flac_missing_note) else null,
                    if (target != DownloadFormatTarget.Track) stringResource(R.string.download_skips_existing) else null,
                )
            if (notes.isNotEmpty()) {
                Text(
                    text = notes.joinToString(" "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Button(
            onClick = { onConfirm(selected) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YumaSheetTokens.ContentHorizontalPadding, vertical = 16.dp)
                .heightIn(min = 48.dp),
            shape = zeroPillShape(),
        ) {
            Text(
                stringResource(
                    when (selected) {
                        PlaylistDownloadFormat.FLAC -> R.string.download_in_flac
                        PlaylistDownloadFormat.MP3_320 -> R.string.download_in_mp3_320
                        PlaylistDownloadFormat.YOUTUBE -> R.string.download_from_youtube_music
                    },
                ),
            )
        }
    }
}

private fun DownloadFormatTarget.titleRes(): Int =
    when (this) {
        DownloadFormatTarget.Track -> R.string.action_download
        DownloadFormatTarget.Album -> R.string.album_download_title
        DownloadFormatTarget.Playlist -> R.string.playlist_download_title
        DownloadFormatTarget.Selection -> R.string.selection_download_title
        DownloadFormatTarget.SongList -> R.string.download_all_songs
    }

/** O cartão inteiro escolhe o formato. Sem fonte pronta, oferece o caminho para configurar uma. */
@Composable
private fun FormatOption(
    title: String,
    detail: String,
    isSelected: Boolean,
    isEnabled: Boolean,
    showSetUpButton: Boolean = !isEnabled,
    onClick: () -> Unit,
    onSetUp: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(zeroShape(ZeroRadius.Medium))
            .background(if (isSelected) colors.primaryContainer else colors.surfaceContainerHighest)
            .selectable(selected = isSelected, enabled = isEnabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        RadioButton(selected = isSelected, onClick = null, enabled = isEnabled)
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color =
                    when {
                        isSelected -> colors.onPrimaryContainer
                        isEnabled -> colors.onSurface
                        else -> colors.onSurfaceVariant
                    },
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (showSetUpButton) {
                FilledTonalButton(
                    onClick = onSetUp,
                    colors =
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurface,
                        ),
                    modifier = Modifier.padding(top = 4.dp),
                    shape = zeroPillShape(),
                ) {
                    Text(stringResource(R.string.download_set_up_flac))
                }
            }
        }
    }
}
