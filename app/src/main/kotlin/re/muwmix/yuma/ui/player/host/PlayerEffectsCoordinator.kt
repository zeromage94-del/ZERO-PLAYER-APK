package re.muwmix.yuma.ui.player.host

import android.app.Activity
import android.content.ContextWrapper
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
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
    playerExpansionAnimatable: Animatable<Float, AnimationVector1D>,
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
        playerExpansionAnimatable = playerExpansionAnimatable,
    )

    PlayerOverlayEffects(
        playerViewModel = playerViewModel,
        playerConnection = playerConnection,
        navController = navController,
        sheetState = sheetState,
        isYearInMusic = isYearInMusic,
    )

    val isPlayerOpen by remember(playerExpansionAnimatable) {
        derivedStateOf { playerExpansionAnimatable.value >= SettingsDimensions.FullyExpandedThreshold }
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
