package re.muwmix.yuma.ui.player.host

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.constants.MiniPlayerBottomSpacing

@Stable
class MiniPlayerDropState(
    val slideOffset: Dp = 0.dp,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MiniPlayerDropState) return false
        return slideOffset == other.slideOffset
    }

    override fun hashCode(): Int = slideOffset.hashCode()

    override fun toString(): String {
        return "MiniPlayerDropState(slideOffset=$slideOffset)"
    }

    companion object {
        val Default = MiniPlayerDropState(
            slideOffset = 0.dp,
        )
    }
}

@Composable
fun rememberMiniPlayerDropState(
    navSlideDistance: Dp = 0.dp,
    scrollVisibilityFactor: Float = 1f,
    bottomNavigationBarHeight: Dp = 0.dp,
): MiniPlayerDropState {
    val animatedVisibilityFactor by animateFloatAsState(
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
    val slideOffset = dropDistance * (1f - animatedVisibilityFactor).coerceIn(0f, 1f)

    return remember(slideOffset) { MiniPlayerDropState(slideOffset) }
}
