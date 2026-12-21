package re.muwmix.yuma.ui.player.host

import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch
import re.muwmix.yuma.constants.FloatingToolbarHeight
import re.muwmix.yuma.constants.NavigationBarAnimationSpec
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.home.HomeViewModel
import re.muwmix.yuma.home.launchHomeShuffle
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.ui.PlayerViewModel
import re.muwmix.yuma.ui.component.BottomSheetState
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.system.SystemBarController
import re.muwmix.yuma.ui.system.rememberPlayerBottomSheetState
import re.muwmix.yuma.ui.theme.YdsInsets

@Composable
fun PlayerOverlayHost(
    navController: NavHostController,
    shouldShowNav: Boolean,
    isYearInMusic: Boolean,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
    useRail: Boolean = false,
    hazeState: HazeState? = null,
    blurNavBar: Boolean = true,
    blurRadius: Float = SettingsDimensions.BlurRadiusDefault,
    pureBlack: Boolean = false,
    playerViewModel: PlayerViewModel = hiltViewModel(),
    homeViewModel: HomeViewModel = hiltViewModel(),
    playerConnection: PlayerConnection? = LocalPlayerConnection.current,
    database: MusicDatabase? = LocalDatabase.current,
    systemBarController: SystemBarController? = null,
    window: Window? = null,
    sheetState: BottomSheetState = rememberPlayerBottomSheetState(
        maxHeight = maxHeight,
        bottomInset = bottomInset,
        shouldShowNav = shouldShowNav,
        useRail = useRail,
    ),
    useDarkTheme: Boolean = isSystemInDarkTheme(),
    isHeaderOverArtwork: Boolean = false,
    shouldShowHomeShuffleButton: Boolean = false,
    navigationItems: List<Screens> = Screens.MainScreens,
    navBackStackEntry: NavBackStackEntry? = null,
    handlePrimaryNavigationClick: (Screens, Boolean) -> Unit = { _, _ -> },
    onSearchItemDoubleClick: () -> Unit = {},
    disableAnimations: Boolean = false,
    navVisibleHeight: Dp = FloatingToolbarHeight,
    floatingToolbarBottomPadding: Dp = YdsInsets.floatingToolbarBottomPadding(),
    onExpansionFraction: (() -> Float) -> Unit = {},
    scrollVisibilityFactor: Float = 1f,
) {
    val playerExpansionAnimatable = remember { Animatable(0f) }
    val expansionFraction: () -> Float = remember { { playerExpansionAnimatable.value } }
    val isPlayerExpandedForZIndex by remember { derivedStateOf { playerExpansionAnimatable.value > 0.001f } }

    SideEffect {
        onExpansionFraction(expansionFraction)
    }

    val coroutineScope = rememberCoroutineScope()

    val context = androidx.compose.ui.platform.LocalContext.current
    val spotifyHomeShuffleSource = re.muwmix.yuma.home.rememberSpotifyHomeShuffleSource()
    val onShuffleClick: (() -> Unit)? =
        remember(shouldShowHomeShuffleButton, coroutineScope, homeViewModel, playerConnection, database, spotifyHomeShuffleSource) {
            if (shouldShowHomeShuffleButton) {
                {
                    if (spotifyHomeShuffleSource != null) {
                        re.muwmix.yuma.home.launchSpotifyHomeShuffle(
                            coroutineScope = coroutineScope,
                            context = context,
                            playerConnection = playerConnection,
                            playlists = spotifyHomeShuffleSource,
                        )
                    } else {
                        launchHomeShuffle(
                            coroutineScope = coroutineScope,
                            homeViewModel = homeViewModel,
                            playerConnection = playerConnection,
                            database = database,
                        )
                    }
                }
            } else {
                null
            }
        }

    PlayerEffectsCoordinator(
        playerViewModel = playerViewModel,
        playerConnection = playerConnection,
        navController = navController,
        sheetState = sheetState,
        playerExpansionAnimatable = playerExpansionAnimatable,
        window = window,
        systemBarController = systemBarController,
        useDarkTheme = useDarkTheme,
        isHeaderOverArtwork = isHeaderOverArtwork,
        isYearInMusic = isYearInMusic,
    )

    val bottomNavigationBarHeight by animateDpAsState(
        targetValue = if (shouldShowNav && !useRail) navVisibleHeight else 0.dp,
        animationSpec = if (disableAnimations) snap() else NavigationBarAnimationSpec,
        label = "",
    )

    val navSlideDistance = PlayerDockGeometry.navigationBarBottomOffset(
        floatingToolbarBottomPadding = floatingToolbarBottomPadding,
        navigationBarHeight = navVisibleHeight,
    )
    val dropState = rememberMiniPlayerDropState(
        navSlideDistance = navSlideDistance,
        scrollVisibilityFactor = scrollVisibilityFactor,
        bottomNavigationBarHeight = bottomNavigationBarHeight,
    )

    // Em telas de configuração e login o mini player só atrapalha (cobre campos e botões):
    // ele desliza para fora e volta ao sair delas. Com o player aberto nada muda.
    val hideMiniPlayer = MiniPlayerRoutes.hides(navBackStackEntry?.destination?.route) && !isPlayerExpandedForZIndex
    val miniPlayerHideFraction by animateFloatAsState(
        targetValue = if (hideMiniPlayer) 1f else 0f,
        animationSpec = if (disableAnimations) snap() else tween(durationMillis = 220),
        label = "MiniPlayerHide",
    )

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(if (isPlayerExpandedForZIndex) 2f else 0f)
                .graphicsLayer {
                    translationY = miniPlayerHideFraction * 160.dp.toPx()
                    alpha = 1f - miniPlayerHideFraction
                },
        ) {
            ScopedPlayerSheet(
                playerViewModel = playerViewModel,
                playerConnection = playerConnection,
                navController = navController,
                bottomNavigationBarHeight = bottomNavigationBarHeight,
                dropState = dropState,
                hazeState = hazeState,
                pureBlack = pureBlack,
                blurRadius = blurRadius,
                useRail = useRail,
                onExpansionFractionChanged = { fraction ->
                    coroutineScope.launch {
                        playerExpansionAnimatable.snapTo(fraction)
                    }
                },
            )
        }

        PlayerDockHost(
            playerViewModel = playerViewModel,
            playerExpansionAnimatable = playerExpansionAnimatable,
            isPlayerExpandedForZIndex = isPlayerExpandedForZIndex,
            bottomNavigationBarHeight = bottomNavigationBarHeight,
            useRail = useRail,
            pureBlack = pureBlack,
            hazeState = hazeState,
            blurNavBar = blurNavBar,
            blurRadius = blurRadius,
            navVisibleHeight = navVisibleHeight,
            floatingToolbarBottomPadding = floatingToolbarBottomPadding,
            scrollVisibilityFactor = scrollVisibilityFactor,
            dropState = dropState,
            navigationItems = navigationItems,
            shouldShowHomeShuffleButton = shouldShowHomeShuffleButton,
            onShuffleClick = onShuffleClick,
            navController = navController,
            navBackStackEntry = navBackStackEntry,
            handlePrimaryNavigationClick = handlePrimaryNavigationClick,
            onSearchItemDoubleClick = onSearchItemDoubleClick,
        )
    }
}

/** Telas em que o mini player sai da frente. */
internal object MiniPlayerRoutes {
    fun hides(route: String?): Boolean {
        if (route == null) return false
        return route == "settings" || route.startsWith("settings/") || route.startsWith("login") || route == "account"
    }
}
