package re.muwmix.yuma.ui.player.player_0.buttons

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.IconGesture
import re.muwmix.yuma.ui.component.PlayPauseMorphIcon
import re.muwmix.yuma.ui.component.iconGesture
import re.muwmix.yuma.ui.component.rememberIconGesture
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.utils.bounceClick

private val ButtonSize = 48.dp
private val SkipIconSize = 28.dp
private val PlayIconSize = 26.dp
private val RingSize = 40.dp
private val RingStroke = 2.5.dp
private const val PressedScale = 0.88f

/** [progress] é lido só no desenho: o anel anda sem recompor o mini-player. */
@Composable
internal fun MiniPlayerButtons(
    state: PlayerUiState,
    progress: () -> Float,
    showPrevious: Boolean,
    onAction: (PlayerAction) -> Unit,
    contentColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showPrevious) {
            SkipButton(
                iconRes = R.drawable.skip_previous,
                contentDescription = stringResource(R.string.prev),
                tint = contentColor,
                gesture = IconGesture.BACK,
                onClick = { onAction(PlayerAction.Previous()) },
            )
        }

        val trackColor = contentColor.copy(alpha = 0.16f)
        Box(
            modifier = Modifier
                .size(ButtonSize)
                .clip(CircleShape)
                .bounceClick(pressedScale = PressedScale) { onAction(PlayerAction.PlayPause) }
                .drawBehind {
                    val stroke = Stroke(width = RingStroke.toPx(), cap = StrokeCap.Round)
                    val side = RingSize.toPx() - stroke.width
                    val topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f)
                    val arcSize = Size(side, side)
                    drawArc(trackColor, 0f, 360f, false, topLeft, arcSize, style = stroke)
                    val sweep = 360f * progress().coerceIn(0f, 1f)
                    if (sweep > 0f) drawArc(accentColor, -90f, sweep, false, topLeft, arcSize, style = stroke)
                },
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseMorphIcon(
                isPlaying = state.isPlaying,
                color = contentColor,
                contentDescription = stringResource(R.string.play_pause),
                modifier = Modifier.size(PlayIconSize),
            )
        }

        SkipButton(
            iconRes = R.drawable.skip_next,
            contentDescription = stringResource(R.string.next),
            tint = contentColor,
            gesture = IconGesture.FORWARD,
            onClick = { onAction(PlayerAction.Next) },
        )
    }
}

@Composable
private fun SkipButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    tint: Color,
    gesture: IconGesture,
    onClick: () -> Unit,
) {
    val iconMotion = rememberIconGesture()
    Box(
        modifier = Modifier
            .size(ButtonSize)
            .clip(CircleShape)
            .bounceClick(pressedScale = PressedScale) {
                iconMotion.play()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            modifier = Modifier.size(SkipIconSize).iconGesture(iconMotion, gesture),
            colorFilter = ColorFilter.tint(tint),
        )
    }
}
