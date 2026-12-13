package moe.rukamori.archivetune.ui.player.host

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
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.ui.PlayerViewModel
import moe.rukamori.archivetune.ui.component.BottomSheetState
import moe.rukamori.archivetune.ui.settings.SettingsDimensions
import moe.rukamori.archivetune.ui.system.PlayerSystemBars
import moe.rukamori.archivetune.ui.system.SystemBarController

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
