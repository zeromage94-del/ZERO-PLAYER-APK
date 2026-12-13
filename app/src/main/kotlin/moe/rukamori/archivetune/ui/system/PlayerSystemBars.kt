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
) {
    val playerDesignStyle by rememberEnumPreference(
        key = PlayerDesignStyleKey,
        defaultValue = PlayerDesignStyle.V4,
    )

    LaunchedEffect(useDarkTheme, isPlayerOpen) {
        // The open player is dark in the light theme too.
        val isDarkStatusBar = isPlayerOpen || useDarkTheme
        if (systemBarController != null) {
            systemBarController.setSystemBarAppearance(isDarkStatusBar)
        } else if (targetWindow != null) {
            setSystemBarAppearance(targetWindow, isDarkStatusBar)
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
