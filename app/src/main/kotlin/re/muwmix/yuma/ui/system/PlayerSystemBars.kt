package re.muwmix.yuma.ui.system

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue

@Composable
internal fun PlayerSystemBars(
    targetWindow: Window?,
    systemBarController: SystemBarController?,
    useDarkTheme: Boolean,
    isYearInMusic: Boolean,
    isPlayerOpen: Boolean,
    isHeaderOverArtwork: Boolean = false,
) {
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

    LaunchedEffect(isYearInMusic) {
        if (systemBarController != null) {
            systemBarController.setStatusBarsHidden(isYearInMusic)
        } else if (targetWindow != null) {
            setStatusBarsHidden(targetWindow, isYearInMusic)
        }
    }
}
