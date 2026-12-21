package re.muwmix.yuma.ui.player.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun rememberNavigationSlideOffset(
    navSlideDistance: Dp,
    bottomNavigationBarHeight: Dp,
    navVisibleHeight: Dp,
    playerExpansion: FloatState,
): State<IntOffset> {
    val density = LocalDensity.current
    return remember(density, navSlideDistance, bottomNavigationBarHeight, navVisibleHeight, playerExpansion) {
        derivedStateOf {
            with(density) {
                if (bottomNavigationBarHeight == 0.dp) {
                    IntOffset(
                        x = 0,
                        y = navSlideDistance.roundToPx(),
                    )
                } else {
                    val slideOffset =
                        navSlideDistance.toPx() *
                            playerExpansion.floatValue.coerceIn(
                                0f,
                                1f,
                            )
                    val hideOffset =
                        navSlideDistance.toPx() *
                            (
                                1f -
                                    bottomNavigationBarHeight.coerceAtMost(navVisibleHeight) /
                                        navVisibleHeight
                            )
                    IntOffset(
                        x = 0,
                        y = (slideOffset + hideOffset).roundToInt(),
                    )
                }
            }
        }
    }
}
