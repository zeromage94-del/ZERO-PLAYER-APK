package re.muwmix.yuma.ui.player.host

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.FloatingNavigationToolbar
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.settings.SettingsDimensions

@Composable
internal fun BoxScope.NavigationToolbarBridge(
    navigationItems: List<Screens>,
    hazeState: HazeState?,
    blurNavBar: Boolean,
    blurRadius: Float,
    isMiniPlayerActive: Boolean,
    playerExpansion: FloatState,
    bottomNavigationBarHeight: Dp,
    navVisibleHeight: Dp,
    scrollVisibilityFactor: Float,
    floatingToolbarBottomPadding: Dp,
    shouldShowHomeShuffleButton: Boolean,
    onShuffleClick: (() -> Unit)?,
    selectedTab: Screens,
    handlePrimaryNavigationClick: (Screens, Boolean) -> Unit,
    onSearchItemDoubleClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPlayerOpen by remember(playerExpansion) {
        derivedStateOf { playerExpansion.floatValue >= SettingsDimensions.FullyExpandedThreshold }
    }
    // Turning the blur on costs whole frames: never while the player covers the bar or comes off it.
    val isPlayerAtRest by remember(playerExpansion) {
        derivedStateOf { playerExpansion.floatValue < PLAYER_AT_REST_FRACTION }
    }

    val hasActiveDownloads by rememberHasActiveDownloads()

    FloatingNavigationToolbar(
        items = navigationItems,
        hazeState = hazeState,
        blurNavBar = blurNavBar,
        blurRadius = blurRadius,
        showBorder = !isMiniPlayerActive || isPlayerOpen,
        blurEnabled = bottomNavigationBarHeight != 0.dp && isPlayerAtRest,
        visibilityFactor = scrollVisibilityFactor,
        coveredFraction = { playerExpansion.floatValue },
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
        isSelected = { it == selectedTab },
        onItemClick = { screen, isSelected ->
            handlePrimaryNavigationClick(screen, isSelected)
        },
        onSearchItemDoubleClick = onSearchItemDoubleClick,
        activeWorkScreen = Screens.Downloads.takeIf { hasActiveDownloads },
        activityDescription = stringResource(R.string.download_in_progress),
    )
}

private const val PLAYER_AT_REST_FRACTION = 0.01f
