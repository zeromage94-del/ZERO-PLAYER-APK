package moe.rukamori.archivetune.ui.system

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import moe.rukamori.archivetune.constants.PlayerDesignStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyleKey
import moe.rukamori.archivetune.ui.component.BottomSheetState
import moe.rukamori.archivetune.utils.rememberEnumPreference

@Composable
internal fun PlayerSystemBars(
    targetWindow: Window?,
    systemBarController: SystemBarController?,
    useDarkTheme: Boolean,
    sheetState: BottomSheetState,
    isYearInMusic: Boolean,
    isPlayerOpen: Boolean,
    isHeaderOverArtwork: Boolean = false,
) {
    val playerDesignStyle by rememberEnumPreference(
        key = PlayerDesignStyleKey,
        defaultValue = PlayerDesignStyle.V4,
    )

    LaunchedEffect(useDarkTheme, isPlayerOpen, isHeaderOverArtwork) {
        // The open player is dark in the light theme too, and so is the top of the Home artwork.
        val isDarkNavigationBar = isPlayerOpen || useDarkTheme
        val isDarkStatusBar = isDarkNavigationBar || isHeaderOverArtwork
        if (systemBarController != null) {
            systemBarController.setSystemBarAppearance(isDarkStatusBar, isDarkNavigationBar)
        } else if (targetWindow != null) {
            setSystemBarAppearance(targetWindow, isDarkStatusBar, isDarkNavigationBar)
        }
    }

    val shouldHideStatusBars =
        isYearInMusic ||
            (sheetState.isExpanded && playerDesignStyle == PlayerDesignStyle.V7)

    LaunchedEffect(shouldHideStatusBars) {
        if (systemBarController != null) {
            systemBarController.setStatusBarsHidden(shouldHideStatusBars)
        } else if (targetWindow != null) {
            setStatusBarsHidden(targetWindow, shouldHideStatusBars)
        }
    }
}
