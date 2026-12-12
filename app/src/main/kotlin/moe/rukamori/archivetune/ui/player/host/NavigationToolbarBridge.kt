package moe.rukamori.archivetune.ui.player.host

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import dev.chrisbanes.haze.HazeState
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.component.FloatingNavigationToolbar
import moe.rukamori.archivetune.ui.screens.Screens
import moe.rukamori.archivetune.ui.navigation.findTabForRoute
import moe.rukamori.archivetune.ui.settings.SettingsDimensions

@Composable
internal fun BoxScope.NavigationToolbarBridge(
    barShape: Shape,
    navigationItems: List<Screens>,
    pureBlack: Boolean,
    hazeState: HazeState?,
    blurNavBar: Boolean,
    blurRadius: Float,
    isMiniPlayerActive: Boolean,
    playerExpansionAnimatable: Animatable<Float, AnimationVector1D>,
    bottomNavigationBarHeight: Dp,
    navVisibleHeight: Dp,
    scrollVisibilityFactor: Float,
    floatingToolbarBottomPadding: Dp,
    shouldShowHomeShuffleButton: Boolean,
    onShuffleClick: (() -> Unit)?,
    navController: NavHostController,
    navBackStackEntry: NavBackStackEntry?,
    handlePrimaryNavigationClick: (Screens, Boolean) -> Unit,
    onSearchItemDoubleClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPlayerOpen by remember(playerExpansionAnimatable) {
        derivedStateOf { playerExpansionAnimatable.value >= SettingsDimensions.FullyExpandedThreshold }
    }
    // Turning the blur on costs whole frames: never while the player covers the bar or comes off it.
    val isPlayerAtRest by remember(playerExpansionAnimatable) {
        derivedStateOf { playerExpansionAnimatable.value < PLAYER_AT_REST_FRACTION }
    }

    FloatingNavigationToolbar(
        items = navigationItems,
        pureBlack = pureBlack,
        capsuleShape = barShape,
        hazeState = hazeState,
        blurNavBar = blurNavBar,
        blurRadius = blurRadius,
        showBorder = !isMiniPlayerActive || isPlayerOpen,
        blurEnabled = bottomNavigationBarHeight != 0.dp && isPlayerAtRest,
        visibilityFactor = scrollVisibilityFactor,
        coveredFraction = { playerExpansionAnimatable.value },
        modifier =
            modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = floatingToolbarBottomPadding,
                ).height(navVisibleHeight),
        onShuffleClick = onShuffleClick,
        shuffleIconRes = if (onShuffleClick != null) R.drawable.shuffle else null,
        shuffleContentDescription =
            if (onShuffleClick != null) {
                stringResource(
                    R.string.shuffle,
                )
            } else {
                ""
            },
        isSelected = { screen ->
            val destinationRoute = navBackStackEntry?.destination?.route
            if (destinationRoute == screen.route) {
                true
            } else {
                val owningTab = findTabForRoute(destinationRoute)
                if (owningTab != null) {
                    owningTab == screen
                } else {
                    navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true
                }
            }
        },
        onItemClick = { screen, isSelected ->
            handlePrimaryNavigationClick(screen, isSelected)
        },
        onSearchItemDoubleClick = onSearchItemDoubleClick,
    )
}

private const val PLAYER_AT_REST_FRACTION = 0.01f
