/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.state.PlayerUiState

/**
 * Decide se a transição de capa imersiva deve usar `snap()` imediato:
 * - Sempre quando animações globais estão desativadas;
 * - Ao sair da letra cheia no modo imersivo (quando `isOverlayVisible` efetivamente cruza de `true` para `false`).
 */
internal fun shouldSnapImmersiveCoverTransition(
    isImmersiveEnabled: Boolean,
    animationsDisabled: Boolean,
    wasOverlayVisible: Boolean,
    isOverlayVisible: Boolean,
    isLyricsVisible: Boolean,
): Boolean {
    if (animationsDisabled) return true
    return isImmersiveEnabled && !isLyricsVisible && wasOverlayVisible && !isOverlayVisible
}

@Stable
internal class FullPlayerMotionState(
    val isOverlayVisibleState: State<Boolean>,
    val isSheetExpandedState: State<Boolean>,
    val coverGestureEnabledState: State<Boolean>,
    val immersiveCoverAlphaState: State<Float>,
    val immersiveCoverScaleState: State<Float>,
    val controlsOffsetYState: State<Dp>,
) {
    val isOverlayVisible: Boolean get() = isOverlayVisibleState.value
    val isSheetExpanded: Boolean get() = isSheetExpandedState.value
    val coverGestureEnabled: Boolean get() = coverGestureEnabledState.value
    val immersiveCoverAlpha: Float get() = immersiveCoverAlphaState.value
    val immersiveCoverScale: Float get() = immersiveCoverScaleState.value
    val controlsOffsetY: Dp get() = controlsOffsetYState.value
}

@Composable
internal fun rememberFullPlayerMotionState(
    state: PlayerUiState,
    slideOffset: () -> Float,
    lyricsFractionProvider: () -> Float,
    queueFractionProvider: () -> Float,
): FullPlayerMotionState {
    val animationsDisabled = LocalAnimationsDisabled.current

    val isOverlayVisibleState = remember(state.isLyricsVisible) {
        derivedStateOf {
            state.isLyricsVisible || lyricsFractionProvider() > 0.5f
        }
    }

    val isOverlayVisible = isOverlayVisibleState.value
    var prevOverlayVisible by remember { mutableStateOf(isOverlayVisible) }
    val snapImmersiveCover =
        shouldSnapImmersiveCoverTransition(
            isImmersiveEnabled = state.isImmersiveEnabled,
            animationsDisabled = animationsDisabled,
            wasOverlayVisible = prevOverlayVisible,
            isOverlayVisible = isOverlayVisible,
            isLyricsVisible = state.isLyricsVisible,
        )
    SideEffect { prevOverlayVisible = isOverlayVisible }

    val isSheetExpandedState = remember(slideOffset) { derivedStateOf { slideOffset() > 0.95f } }

    val coverGestureEnabledState = remember(state.isImmersiveEnabled, state.isLyricsVisible) {
        derivedStateOf {
            !state.isImmersiveEnabled && !state.isLyricsVisible &&
                lyricsFractionProvider() < 0.05f && queueFractionProvider() < 0.05f
        }
    }

    val immersiveCoverAlphaState = animateFloatAsState(
        targetValue = if (state.isImmersiveEnabled) {
            if (isOverlayVisible) 1f else 0f
        } else {
            if (isOverlayVisible) 0f else 1f
        },
        animationSpec = if (snapImmersiveCover) {
            snap()
        } else {
            tween(durationMillis = 450, easing = FastOutSlowInEasing)
        },
        label = "ImmersiveCoverAlpha"
    )
    val immersiveCoverScaleState = animateFloatAsState(
        targetValue = if (state.isImmersiveEnabled) {
            if (isOverlayVisible) 1f else 1.35f
        } else {
            if (isOverlayVisible) 0.8f else 1f
        },
        animationSpec = if (snapImmersiveCover) {
            snap()
        } else {
            tween(durationMillis = 450, easing = FastOutSlowInEasing)
        },
        label = "ImmersiveCoverScale"
    )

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
        isSheetExpandedState,
        coverGestureEnabledState,
        immersiveCoverAlphaState,
        immersiveCoverScaleState,
        controlsOffsetYState
    ) {
        FullPlayerMotionState(
            isOverlayVisibleState = isOverlayVisibleState,
            isSheetExpandedState = isSheetExpandedState,
            coverGestureEnabledState = coverGestureEnabledState,
            immersiveCoverAlphaState = immersiveCoverAlphaState,
            immersiveCoverScaleState = immersiveCoverScaleState,
            controlsOffsetYState = controlsOffsetYState,
        )
    }
}
