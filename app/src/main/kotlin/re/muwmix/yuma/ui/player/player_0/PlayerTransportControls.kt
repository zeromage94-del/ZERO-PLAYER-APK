package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.IconGesture
import re.muwmix.yuma.ui.component.PlayPauseMorphIcon
import re.muwmix.yuma.ui.component.iconGesture
import re.muwmix.yuma.ui.component.rememberIconGesture
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.motion.rememberSceneBurst
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.skin.MetalDark
import re.muwmix.yuma.ui.skin.MetalLight
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.zeroShape
import re.muwmix.yuma.ui.utils.bounceClick

private val SideButtonSize = 48.dp
private val SideIconSize = 26.dp
private val SkipButtonSize = 60.dp
private val SkipIconSize = 44.dp
private val CenterButtonSize = 72.dp
private val CenterIconSize = 56.dp

@Composable
fun PlayerTransportControls(
    state: PlayerUiState,
    isPlaying: Boolean,
    slideOffset: () -> Float,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberYumaHaptics()
    val accent = PlayerColors.accent
    val playStyle = playButtonStyle()
    val ignition = rememberSceneBurst(trigger = isPlaying, durationMs = 700, plays = { it })

    val shuffleIcon = when (state.shuffleState) {
        "smart" -> R.drawable.ic_shuffle_mix
        else -> R.drawable.ic_shuffle
    }
    val repeatIcon = when (state.repeatState) {
        "one" -> R.drawable.ic_repeat_one
        "all", "on" -> R.drawable.ic_repeat_on
        else -> R.drawable.ic_repeat
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val offset = slideOffset()
                translationY = 80f * (1f - offset)
                alpha = if (offset > 0.3f) ((offset - 0.3f) / 0.7f) else 0f
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shuffleStateDesc =
                stringResource(
                    when (state.shuffleState) {
                        "smart" -> R.string.shuffle_state_smart
                        "on" -> R.string.state_on
                        else -> R.string.state_off
                    },
                )
            val repeatStateDesc =
                stringResource(
                    when (state.repeatState) {
                        "one" -> R.string.repeat_mode_one
                        "all", "on" -> R.string.repeat_mode_all
                        else -> R.string.state_off
                    },
                )
            val playPauseDesc =
                stringResource(
                    when {
                        state.isLoading -> R.string.loading
                        isPlaying -> R.string.pause
                        else -> R.string.play
                    },
                )
            TransportButton(
                painter = painterResource(shuffleIcon),
                contentDescription = stringResource(R.string.shuffle),
                stateDescription = shuffleStateDesc,
                tint = if (state.shuffleState != "off") accent else PlayerColors.TextSecondary,
                buttonSize = SideButtonSize,
                iconSize = SideIconSize,
                gesture = IconGesture.SWAP,
                enabled = enabled,
                onClick = {
                    haptics.click()
                    onAction(PlayerAction.Shuffle)
                },
            )
            TransportButton(
                painter = painterResource(R.drawable.skip_previous),
                contentDescription = stringResource(R.string.previous_track),
                tint = PlayerColors.Text,
                buttonSize = SkipButtonSize,
                iconSize = SkipIconSize,
                gesture = IconGesture.BACK,
                enabled = enabled,
                onClick = {
                    haptics.click()
                    onAction(PlayerAction.Previous())
                },
            )
            Box(
                modifier = Modifier
                    .bounceClick(pressedScale = 0.92f, enabled = enabled) {
                        if (!state.isLoading) {
                            haptics.click()
                            onAction(PlayerAction.PlayPause)
                        }
                    }
                    .size(CenterButtonSize)
                    .ignitionRing(ignition, playStyle.shape, accent)
                    .clip(playStyle.shape)
                    .background(playStyle.container)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = playPauseDesc
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (state.isLoading) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(CenterIconSize - 12.dp),
                        color = playStyle.content,
                        trackColor = playStyle.content.copy(alpha = 0.16f),
                    )
                } else {
                    PlayPauseMorphIcon(
                        isPlaying = isPlaying,
                        color = playStyle.content,
                        contentDescription = null,
                        modifier = Modifier.size(CenterIconSize),
                    )
                }
            }
            TransportButton(
                painter = painterResource(R.drawable.skip_next),
                contentDescription = stringResource(R.string.next_track),
                tint = PlayerColors.Text,
                buttonSize = SkipButtonSize,
                iconSize = SkipIconSize,
                gesture = IconGesture.FORWARD,
                enabled = enabled,
                onClick = {
                    haptics.click()
                    onAction(PlayerAction.Next)
                },
            )
            TransportButton(
                painter = painterResource(repeatIcon),
                contentDescription = stringResource(R.string.repeat),
                stateDescription = repeatStateDesc,
                tint = if (state.repeatState != "off") accent else PlayerColors.TextSecondary,
                buttonSize = SideButtonSize,
                iconSize = SideIconSize,
                gesture = IconGesture.TURN,
                enabled = enabled,
                onClick = {
                    haptics.click()
                    onAction(PlayerAction.Repeat)
                },
            )
        }
    }
}

/** Anel que se solta do botão quando a música começa, com a forma do próprio botão. */
private fun Modifier.ignitionRing(
    burst: FloatState,
    shape: Shape,
    color: Color,
): Modifier =
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = Stroke(2.dp.toPx())
        onDrawBehind {
            val progress = burst.floatValue
            if (progress <= 0f) return@onDrawBehind
            val spread = 1f - (1f - progress) * (1f - progress)
            scale(1f + 0.42f * spread) { drawOutline(outline, color, alpha = 0.8f * (1f - progress), style = stroke) }
        }
    }

private class PlayButtonStyle(
    val shape: Shape,
    val container: Brush,
    val content: Color,
)

/** Branco suave em todos, menos onde o tema tem um botão próprio: chapa cortada no Overclock e metal no Receiver. */
@Composable
private fun playButtonStyle(): PlayButtonStyle {
    val palette = PlayerColors.Palette
    return when (LocalZeroSkin.current) {
        ZeroSkin.OVERCLOCK -> PlayButtonStyle(zeroShape(ZeroRadius.Sheet), SolidColor(palette.gold), palette.onGold)
        ZeroSkin.RECEIVER -> PlayButtonStyle(CircleShape, Brush.verticalGradient(listOf(MetalLight, MetalDark)), palette.base)
        else -> PlayButtonStyle(CircleShape, SolidColor(palette.text), palette.base)
    }
}

@Composable
private fun TransportButton(
    painter: Painter,
    contentDescription: String,
    tint: Color,
    buttonSize: Dp,
    iconSize: Dp,
    gesture: IconGesture,
    enabled: Boolean,
    onClick: () -> Unit,
    stateDescription: String? = null,
) {
    val animatedTint by animateColorAsState(targetValue = tint, animationSpec = tween(250), label = "TransportTint")
    val iconMotion = rememberIconGesture()
    Box(
        modifier = Modifier
            .bounceClick(pressedScale = 0.90f, enabled = enabled) {
                iconMotion.play()
                onClick()
            }
            .size(buttonSize)
            .clip(CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.contentDescription = contentDescription
                if (stateDescription != null) {
                    this.stateDescription = stateDescription
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painter,
            contentDescription = null,
            modifier = Modifier.size(iconSize).iconGesture(iconMotion, gesture),
            colorFilter = ColorFilter.tint(animatedTint),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
private fun PlayerTransportControlsPreview() {
    PlayerTransportControls(
        state = PlayerUiState(),
        isPlaying = true,
        slideOffset = { 1f },
        onAction = {}
    )
}

