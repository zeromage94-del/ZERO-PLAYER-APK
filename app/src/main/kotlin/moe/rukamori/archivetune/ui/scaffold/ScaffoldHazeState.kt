package moe.rukamori.archivetune.ui.scaffold

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.chrisbanes.haze.HazeState
import moe.rukamori.archivetune.constants.DisableBlurKey
import moe.rukamori.archivetune.utils.rememberPreference

val LocalScaffoldHazeState = staticCompositionLocalOf<HazeState?> { null }

@Immutable
internal data class ScaffoldHazeState(
    val hazeState: HazeState,
    val effectiveHazeState: HazeState?,
    val searchHazeState: HazeState,
    val effectiveSearchHazeState: HazeState?,
)

@Composable
internal fun rememberScaffoldHazeState(blurNavBar: Boolean): ScaffoldHazeState {
    val (disableBlur) = rememberPreference(DisableBlurKey, false)
    val blurEnabled = blurNavBar && !disableBlur
    // Single shared HazeState for top bar, search bar, mini player, and floating nav bar:
    // avoids stacking two Modifier.hazeSource() offscreen RenderNode layers on the same NavHost.
    val hazeState = remember { HazeState() }

    return remember(hazeState, blurEnabled) {
        val effective = if (blurEnabled) hazeState else null
        ScaffoldHazeState(
            hazeState = hazeState,
            effectiveHazeState = effective,
            searchHazeState = hazeState,
            effectiveSearchHazeState = effective,
        )
    }
}
