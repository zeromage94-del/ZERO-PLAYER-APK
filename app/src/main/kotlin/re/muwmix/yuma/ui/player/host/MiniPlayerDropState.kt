package re.muwmix.yuma.ui.player.host

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.constants.MiniPlayerBottomSpacing

/**
 * Quanto o mini player desce quando a barra some na rolagem.
 *
 * O valor é lido só no posicionamento: a instância é a mesma durante toda a animação, para o player
 * fechado não recompor a cada quadro enquanto a lista rola.
 */
@Stable
class MiniPlayerDropState(
    private val offset: () -> Dp = { 0.dp },
) {
    val slideOffset: Dp get() = offset()

    companion object {
        val Default = MiniPlayerDropState()
    }
}

@Composable
fun rememberMiniPlayerDropState(
    navSlideDistance: Dp = 0.dp,
    scrollVisibilityFactor: Float = 1f,
    bottomNavigationBarHeight: Dp = 0.dp,
): MiniPlayerDropState {
    val animatedVisibilityFactor = animateFloatAsState(
        targetValue = scrollVisibilityFactor,
        animationSpec = tween(
            durationMillis = 220,
            easing = FastOutSlowInEasing,
        ),
        label = "MiniPlayerDropFactor",
    )

    val dropDistance = if (navSlideDistance > 0.dp && bottomNavigationBarHeight > 0.dp) {
        bottomNavigationBarHeight + MiniPlayerBottomSpacing
    } else {
        0.dp
    }
    return remember(animatedVisibilityFactor, dropDistance) {
        MiniPlayerDropState { dropDistance * (1f - animatedVisibilityFactor.value).coerceIn(0f, 1f) }
    }
}
