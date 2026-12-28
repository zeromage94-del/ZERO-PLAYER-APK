package re.muwmix.yuma.ui.player.player_0.buttons

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.state.PlayerUiState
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
            iconRes = R.drawable.download,
            label = stringResource(R.string.action_download),
            showLabel = showLabels,
            enabled = enabled,
            onClick = onOpenDownload,
        )
        BottomBarItem(
            iconRes = R.drawable.ic_sleep_timer,
            label = timerSeconds?.let { "%d:%02d".format(it / 60, it % 60) } ?: stringResource(R.string.player_timer),
            // O tempo que falta aparece sempre, mesmo sem espaço para os outros rótulos.
            showLabel = showLabels || timerSeconds != null,
            enabled = enabled,
            isActive = timerSeconds != null,
            contentDescription = stringResource(R.string.player_timer),
            onClick = onOpenSleepTimer,
        )
    }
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
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription ?: label.takeIf { !showLabel },
            tint = color,
            modifier = Modifier.size(24.dp),
        )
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
