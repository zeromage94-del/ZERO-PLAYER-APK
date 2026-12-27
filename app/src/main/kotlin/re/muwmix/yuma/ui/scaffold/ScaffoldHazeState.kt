package re.muwmix.yuma.ui.scaffold

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.chrisbanes.haze.HazeState
import re.muwmix.yuma.constants.DisableBlurKey
import re.muwmix.yuma.utils.rememberPreference

val LocalScaffoldHazeState = staticCompositionLocalOf<HazeState?> { null }

@Immutable
internal data class ScaffoldHazeState(
    val hazeState: HazeState,
    val effectiveHazeState: HazeState?,
)

@Composable
internal fun rememberScaffoldHazeState(blurNavBar: Boolean): ScaffoldHazeState {
    val (disableBlur) = rememberPreference(DisableBlurKey, false)
    val blurEnabled = blurNavBar && !disableBlur
    // Single shared HazeState for top bar, mini player, and floating nav bar:
    // avoids stacking two Modifier.hazeSource() offscreen RenderNode layers on the same NavHost.
    val hazeState = remember { HazeState() }

    return remember(hazeState, blurEnabled) {
        ScaffoldHazeState(
            hazeState = hazeState,
            effectiveHazeState = if (blurEnabled) hazeState else null,
        )
    }
}
