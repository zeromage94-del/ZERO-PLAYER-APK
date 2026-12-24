package re.muwmix.yuma.ui.scaffold

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.sheet.yumaSheetBackdropRecession
import re.muwmix.yuma.ui.navigation.NavigationHost
import re.muwmix.yuma.ui.screens.recap.RecapTransitionState

@Composable
internal fun ScaffoldBody(
    navController: NavHostController,
    appState: ScaffoldAppState,
    scaffoldHazeState: ScaffoldHazeState,
    updateChannel: UpdateChannel,
    playerExpansionFraction: () -> Float = { 0f },
    modifier: Modifier = Modifier,
    disableAnimations: Boolean = LocalAnimationsDisabled.current,
) {
    val menuState = LocalMenuState.current
    // Quando o player cheio ou Letras cobrem 100% da tela, libera a camada offscreen do Haze do NavHost atrás.
    val isCoveredByPlayer by remember(playerExpansionFraction) {
        derivedStateOf { playerExpansionFraction() >= 0.99f }
    }

    NavigationHost(
        navController = navController,
        topAppBarScrollBehavior = appState.scrollController.topAppBarScrollBehavior,
        hazeState = if (isCoveredByPlayer) null else scaffoldHazeState.effectiveHazeState,
        updateState = appState.updateState,
        modifier = modifier
            .fillMaxSize()
            .yumaSheetBackdropRecession(
                progressProvider = {
                    val playerProgress = if (disableAnimations) 0f else playerExpansionFraction().coerceIn(0f, 1f)
                    val menuProgress = if (disableAnimations) 0f else menuState.progressProvider().coerceIn(0f, 1f)
                    val recapProgress = if (disableAnimations) 0f else RecapTransitionState.backdropProgress.coerceIn(0f, 1f)
                    maxOf(playerProgress, menuProgress, recapProgress)
                },
                alphaProvider = {
                    val playerProgress = if (disableAnimations) 0f else playerExpansionFraction().coerceIn(0f, 1f)
                    if (playerProgress > 0.9f) ((1f - playerProgress) / 0.1f).coerceIn(0f, 1f) else 1f
                },
                enabled = !disableAnimations,
            ),
        homeScrollConnection = appState.scrollController.homeScrollBehavior.nestedScrollConnection,
        searchScrollConnection = appState.scrollController.searchScrollBehavior.nestedScrollConnection,
        onClearUpdateBadge = { appState.updateViewModel.dismissUpdate() },
        disableAnimations = disableAnimations,
        isTvDevice = appState.isTvDevice,
        contentAreaFocusRequester = appState.searchState.contentAreaFocusRequester,
        tabOpenedFromShortcut = appState.tabOpenedFromShortcut,
        defaultOpenTab = appState.defaultOpenTab,
        navigationItems = appState.navigationItems,
        updateChannel = updateChannel,
    )
}
