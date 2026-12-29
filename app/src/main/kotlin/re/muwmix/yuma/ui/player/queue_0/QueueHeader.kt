package re.muwmix.yuma.ui.player.queue_0

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.ActionPromptDialog
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.state.QueueUiState
import re.muwmix.yuma.ui.theme.sectionTitle
import re.muwmix.yuma.utils.makeTimeString

/** Cabeçalho da fila: quantas músicas, quanto tempo e o que dá para fazer com ela, com nome em cada botão. */
@Composable
internal fun QueueHeader(
    queueState: QueueUiState,
    isShuffleOn: Boolean,
    isAutoMixOn: Boolean,
    onAction: (PlayerAction) -> Unit,
    onSaveAsPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYumaHaptics()
    val context = LocalContext.current
    val songCount = queueState.songCount.takeIf { it != 0 } ?: queueState.queueWindows.size
    val songs = pluralStringResource(R.plurals.n_song, songCount, songCount)
    val summary = remember(songs, queueState.queueDurationMs, context) {
        if (queueState.queueDurationMs > 0L) {
            "$songs · ${makeTimeString(queueState.queueDurationMs, context)}"
        } else {
            songs
        }
    }
    // Com a tela deitada a altura é pouca e o nome da fila já está na barra de cima.
    val showTitle = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } >= 480.dp
    var confirmClear by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        if (showTitle) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.queue),
                    style = MaterialTheme.typography.sectionTitle,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QueueActionChip(
                label = stringResource(R.string.shuffle),
                iconRes = R.drawable.shuffle,
                selected = isShuffleOn,
                onClick = {
                    haptics.click()
                    onAction(PlayerAction.ShuffleQueue)
                },
            )
            QueueActionChip(
                label = stringResource(R.string.automix),
                iconRes = R.drawable.auto_awesome,
                selected = isAutoMixOn,
                onClick = {
                    haptics.click()
                    onAction(PlayerAction.ToggleAutoMix)
                },
            )
            QueueActionChip(
                label = stringResource(R.string.save_as_playlist),
                iconRes = R.drawable.playlist_add,
                onClick = {
                    haptics.click()
                    onSaveAsPlaylist()
                },
            )
            QueueActionChip(
                label = stringResource(R.string.clear_queue),
                iconRes = R.drawable.clear_all,
                onClick = {
                    haptics.click()
                    confirmClear = true
                },
            )
        }
    }

    if (confirmClear) {
        ActionPromptDialog(
            title = stringResource(R.string.clear_queue),
            onDismiss = { confirmClear = false },
            onCancel = { confirmClear = false },
            confirmLabel = stringResource(R.string.clear),
            onConfirm = {
                confirmClear = false
                onAction(PlayerAction.ClearQueue)
            },
        ) {
            Text(
                text = stringResource(R.string.clear_queue_confirm),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun QueueActionChip(
    label: String,
    iconRes: Int,
    onClick: () -> Unit,
    selected: Boolean? = null,
) {
    YumaChip(
        label = label,
        selected = selected == true,
        onClick = onClick,
        modifier = if (selected != null) Modifier.semantics { this.selected = selected } else Modifier,
        leadingIcon = {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        },
    )
}
