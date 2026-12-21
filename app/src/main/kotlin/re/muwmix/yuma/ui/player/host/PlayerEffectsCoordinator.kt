package re.muwmix.yuma.ui.player.host

import android.app.Activity
import android.content.ContextWrapper
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.ui.PlayerViewModel
import re.muwmix.yuma.ui.component.BottomSheetState
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.system.PlayerSystemBars
import re.muwmix.yuma.ui.system.SystemBarController

@Composable
internal fun PlayerEffectsCoordinator(
    playerViewModel: PlayerViewModel,
    playerConnection: PlayerConnection?,
    navController: NavController,
    sheetState: BottomSheetState,
    playerExpansion: FloatState,
    window: Window? = null,
    systemBarController: SystemBarController? = null,
    useDarkTheme: Boolean = false,
    isHeaderOverArtwork: Boolean = false,
    isYearInMusic: Boolean = false,
) {
    val context = LocalContext.current
    val targetWindow = window ?: remember(context) {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return@remember ctx.window
            ctx = ctx.baseContext
        }
        null
    }

    PlayerBackHandler(
        playerViewModel = playerViewModel,
        playerExpansion = playerExpansion,
    )

    PlayerOverlayEffects(
        playerViewModel = playerViewModel,
        playerConnection = playerConnection,
        navController = navController,
        sheetState = sheetState,
        isYearInMusic = isYearInMusic,
    )

    val isPlayerOpen by remember(playerExpansion) {
        derivedStateOf { playerExpansion.floatValue >= SettingsDimensions.FullyExpandedThreshold }
    }

    PlayerSystemBars(
        targetWindow = targetWindow,
        systemBarController = systemBarController,
        useDarkTheme = useDarkTheme,
        isHeaderOverArtwork = isHeaderOverArtwork,
        sheetState = sheetState,
        isYearInMusic = isYearInMusic,
        isPlayerOpen = isPlayerOpen,
    )
}
