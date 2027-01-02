package re.muwmix.yuma.ui.player.player_0.buttons

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.utils.bounceClick

internal val ToolbarButtonSize = 48.dp

@Composable
fun PlayerToolbar(
    onCollapseClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    state: PlayerUiState,
    hasUpdate: Boolean = false,
    enabled: Boolean = true,
    onAction: (PlayerAction) -> Unit = {},
) {
    val haptics = rememberYumaHaptics()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Na capa imersiva a foto ocupa o topo; "mais opções" fica ao lado do coração.
        if (state.isImmersiveEnabled) return@Box

        PlayerOrigin(
            state = state,
            enabled = enabled,
            onOpenOrigin = { route ->
                haptics.click()
                onAction(PlayerAction.OpenQueueOrigin(route))
            },
            modifier = Modifier.padding(horizontal = ToolbarButtonSize + 8.dp),
        )

        PlayerToolbarButton(
            iconRes = R.drawable.ic_collapse,
            contentDescription = stringResource(R.string.collapse_player),
            enabled = enabled,
            onClick = {
                haptics.click()
                onCollapseClick()
            },
            modifier = Modifier.align(Alignment.CenterStart),
        )

        PlayerToolbarButton(
            iconRes = R.drawable.ic_more,
            contentDescription = stringResource(R.string.more_options),
            enabled = enabled,
            onClick = {
                haptics.click()
                onMoreClick()
            },
            hasBadge = hasUpdate,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

/** De onde a música vem: a playlist ou rádio da fila; sem isso, o álbum. */
@Composable
internal fun PlayerOrigin(
    state: PlayerUiState,
    enabled: Boolean,
    onOpenOrigin: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val queueTitle = state.queueTitle?.takeIf { it.isNotBlank() }
    val name = queueTitle ?: state.album?.takeIf { it.isNotBlank() }
    val originRoute = state.queueOriginRoute?.takeIf { it.isNotBlank() && name != null }

    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(
                if (enabled && originRoute != null) {
                    Modifier.clickable(role = Role.Button, interactionSource = null, indication = null) { onOpenOrigin(originRoute) }
                } else {
                    Modifier
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(
                when {
                    queueTitle != null -> R.string.playing_from
                    name != null -> R.string.playing_from_album
                    else -> R.string.now_playing
                },
            ),
            color = PlayerColors.TextSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontFamily = LocalArchiveTuneFontFamily.current,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (name != null) {
            Text(
                text = name,
                color = PlayerColors.Text,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = LocalArchiveTuneFontFamily.current,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PlayerToolbarButton(
    iconRes: Int,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hasBadge: Boolean = false,
) {
    Box(
        modifier = modifier
            .bounceClick(pressedScale = 0.92f, enabled = enabled, onClick = onClick)
            .size(ToolbarButtonSize),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = PlayerColors.Text,
            modifier = Modifier.size(22.dp),
        )
        if (hasBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = 10.dp)
                    .size(7.dp)
                    .background(PlayerColors.Palette.error, CircleShape),
            )
        }
    }
}
