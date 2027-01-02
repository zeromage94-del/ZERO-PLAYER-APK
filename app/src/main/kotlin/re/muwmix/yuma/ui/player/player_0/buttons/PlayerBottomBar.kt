package re.muwmix.yuma.ui.player.player_0.buttons

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.R
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.ui.main.LocalDownloadedTracks
import re.muwmix.yuma.ui.motion.DownloadGlyph
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.SignalOrigin
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.theme.yumaClickable

@Composable
fun PlayerBottomBar(
    state: PlayerUiState,
    onAction: (PlayerAction) -> Unit,
    onOpenQueue: () -> Unit,
    onOpenDownload: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // Sem espaço para quatro rótulos ficam só os ícones, com o nome para o leitor de tela.
    val density = LocalDensity.current
    val showLabels = with(density) { LocalWindowInfo.current.containerSize.width.toDp() } >= 360.dp && density.fontScale < 1.7f
    val timerSeconds = state.sleepTimerRemainingSeconds?.takeIf { it > 0 }
    val downloadedTracks = LocalDownloadedTracks.current
    val isDownloaded by remember(
        downloadedTracks,
        state.signal.origin,
        state.trackUrl,
        state.title,
        state.artist,
        state.durationMs,
        state.album,
    ) {
        derivedStateOf {
            isCurrentTrackDownloaded(
                origin = state.signal.origin,
                trackUrl = state.trackUrl,
                title = state.title,
                artist = state.artist,
                durationMs = state.durationMs,
                album = state.album,
                downloadedTracks = downloadedTracks.value,
            )
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BottomBarItem(
            iconRes = R.drawable.lyrics,
            label = stringResource(R.string.lyrics),
            showLabel = showLabels,
            enabled = enabled,
            onClick = { onAction(PlayerAction.Lyrics) },
        )
        BottomBarItem(
            iconRes = R.drawable.queue_music,
            label = stringResource(R.string.queue),
            showLabel = showLabels,
            enabled = enabled,
            onClick = onOpenQueue,
        )
        BottomBarItem(
            iconRes = if (isDownloaded) R.drawable.offline else R.drawable.download,
            label = stringResource(if (isDownloaded) R.string.player_downloaded else R.string.action_download),
            showLabel = showLabels,
            enabled = enabled,
            isActive = isDownloaded,
            icon = { color -> DownloadGlyph(isDone = isDownloaded, isRunning = false, tint = color) },
            onClick = onOpenDownload,
        )
        BottomBarItem(
            iconRes = R.drawable.ic_sleep_timer,
            label = timerSeconds?.let { "%d:%02d".format(it / 60, it % 60) } ?: stringResource(R.string.player_timer),
            // O tempo que falta aparece sempre, mesmo sem espaço para os outros rótulos.
            showLabel = showLabels || timerSeconds != null,
            enabled = enabled,
            isActive = timerSeconds != null,
            // Só define contentDescription distinto quando o rótulo mostra a contagem regressiva ou está oculto,
            // evitando anúncio duplicado ("Timer, Timer") pelo TalkBack.
            contentDescription = stringResource(R.string.player_timer).takeIf { timerSeconds != null || !showLabels },
            onClick = onOpenSleepTimer,
        )
    }
}

/**
 * Verdadeiro quando a faixa atual já está tocando offline ou consta no catálogo de downloads
 * (por ID do YouTube ou correspondência de título/artista/duração).
 */
internal fun isCurrentTrackDownloaded(
    origin: SignalOrigin,
    trackUrl: String,
    title: String,
    artist: String,
    durationMs: Long,
    album: String?,
    downloadedTracks: DownloadedTracks?,
): Boolean {
    if (origin == SignalOrigin.OFFLINE) return true
    if (downloadedTracks == null) return false
    if (downloadedTracks.hasYoutubeId(trackUrl)) return true
    if (title.isBlank()) return false
    val durationSec = (durationMs / 1000L).toInt().takeIf { it > 0 }
    return downloadedTracks.findBestByTitleAndArtist(
        title = title,
        artist = artist,
        durationSec = durationSec,
        album = album,
    ) != null
}

@Composable
private fun RowScope.BottomBarItem(
    iconRes: Int,
    label: String,
    showLabel: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    isActive: Boolean = false,
    contentDescription: String? = null,
    icon: (@Composable (Color) -> Unit)? = null,
) {
    val color = if (isActive) PlayerColors.accent else PlayerColors.TextSecondary
    Column(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 56.dp)
            .yumaClickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        val spoken = contentDescription ?: label.takeIf { !showLabel }
        if (icon != null) {
            Box(if (spoken != null) Modifier.semantics { this.contentDescription = spoken } else Modifier) { icon(color) }
        } else {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = spoken,
                tint = color,
                modifier = Modifier.size(24.dp),
            )
        }
        if (showLabel) {
            Text(
                text = label,
                style = TextStyle(
                    color = color,
                    fontFamily = LocalArchiveTuneFontFamily.current,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
