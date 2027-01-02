/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.state.PlayerUiState

@Stable
internal class FullPlayerMotionState(
    val isOverlayVisibleState: State<Boolean>,
    val coverGestureEnabledState: State<Boolean>,
    val controlsOffsetYState: State<Dp>,
) {
    val isOverlayVisible: Boolean get() = isOverlayVisibleState.value
    val coverGestureEnabled: Boolean get() = coverGestureEnabledState.value
    val controlsOffsetY: Dp get() = controlsOffsetYState.value
}

@Composable
internal fun rememberFullPlayerMotionState(
    state: PlayerUiState,
    lyricsFractionProvider: () -> Float,
    queueFractionProvider: () -> Float,
): FullPlayerMotionState {
    val animationsDisabled = LocalAnimationsDisabled.current

    val isOverlayVisibleState = remember(state.isLyricsVisible) {
        derivedStateOf {
            state.isLyricsVisible || lyricsFractionProvider() > 0.5f
        }
    }

    val coverGestureEnabledState = remember(state.isImmersiveEnabled, state.isLyricsVisible) {
        derivedStateOf {
            !state.isImmersiveEnabled && !state.isLyricsVisible &&
                lyricsFractionProvider() < 0.05f && queueFractionProvider() < 0.05f
        }
    }

    val controlsOffsetYState = animateDpAsState(
        targetValue = if (state.isImmersiveEnabled) 16.dp else 0.dp,
        animationSpec = if (animationsDisabled) {
            snap()
        } else {
            spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow)
        },
        label = "ImmersiveControlsOffset"
    )

    return remember(
        isOverlayVisibleState,
        coverGestureEnabledState,
        controlsOffsetYState
    ) {
        FullPlayerMotionState(
            isOverlayVisibleState = isOverlayVisibleState,
            coverGestureEnabledState = coverGestureEnabledState,
            controlsOffsetYState = controlsOffsetYState,
        )
    }
}
