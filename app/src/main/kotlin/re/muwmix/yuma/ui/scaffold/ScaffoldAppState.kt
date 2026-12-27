package re.muwmix.yuma.ui.scaffold

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.fastAny
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.window.core.layout.WindowSizeClass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.app.init.SplashGate
import re.muwmix.yuma.constants.BlurNavBarKey
import re.muwmix.yuma.constants.BlurRadiusKey
import re.muwmix.yuma.constants.DefaultOpenTabKey
import re.muwmix.yuma.constants.EnableHapticFeedbackKey
import re.muwmix.yuma.constants.FloatingToolbarHeight
import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.network.NetworkBannerUiState
import re.muwmix.yuma.ui.PlayerViewModel
import re.muwmix.yuma.ui.component.BottomSheetState
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.haptics.YumaHapticsImpl
import re.muwmix.yuma.ui.main.ACTION_LIBRARY
import re.muwmix.yuma.ui.main.ACTION_SEARCH
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.navigation.selectedTab
import re.muwmix.yuma.ui.navigation.showsNavigationBar
import re.muwmix.yuma.ui.screens.settings.NavigationTab
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.system.rememberPlayerAwareWindowInsets
import re.muwmix.yuma.ui.system.rememberPlayerBottomSheetState
import re.muwmix.yuma.utils.isTvDevice
import re.muwmix.yuma.ui.state.UpdateState
import re.muwmix.yuma.ui.theme.YdsInsets
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.home.HomeViewModel
import re.muwmix.yuma.network.NetworkBannerViewModel
import re.muwmix.yuma.ui.screens.settings.update.UpdateViewModel

@Stable
class ScaffoldAppState(
    val topInset: Dp,
    val bottomInset: Dp,
    val isTvDevice: Boolean,
    val useRail: Boolean,
    val updateViewModel: UpdateViewModel,
    val updateState: UpdateState,
    val coroutineScope: CoroutineScope,
    val homeViewModel: HomeViewModel,
    val networkBannerState: NetworkBannerUiState,
    val navBackStackEntry: NavBackStackEntry?,
    val currentRoute: String?,
    val isYearInMusicScreen: Boolean,
    val navigationItems: List<Screens>,
    val selectedTab: Screens,
    val defaultOpenTab: NavigationTab,
    val blurNavBar: Boolean,
    val blurRadius: Float,
    val tabOpenedFromShortcut: NavigationTab?,
    val topLevelScreens: List<String>,
    val searchState: ScaffoldSearchState,
    val shouldShowNavigationBar: Boolean,
    val shouldShowTopBar: Boolean,
    val shouldShowHomeShuffleButton: Boolean,
    val floatingToolbarBottomPadding: Dp,
    val navVisibleHeight: Dp,
    val playerBottomSheetState: BottomSheetState,
    val isMiniPlayerVisible: Boolean,
    val playerAwareWindowInsets: WindowInsets,
    val scrollController: ScaffoldScrollController,
    val handlePrimaryNavigationClick: (Screens, Boolean) -> Unit,
    val yumaHaptics: YumaHaptics,
    val customHaptic: HapticFeedback,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberScaffoldAppState(
    activity: ComponentActivity,
    navController: NavHostController,
    playerViewModel: PlayerViewModel,
    updateChannel: UpdateChannel,
    maxHeight: Dp,
    pendingIntent: Intent?,
    onClearPendingIntent: () -> Unit,
    onHandleIntent: (Intent?, NavHostController) -> Unit,
): ScaffoldAppState {
    val density = LocalDensity.current
    val windowsInsets = YdsInsets.stableSystemBars
    val topInset = with(density) { windowsInsets.getTop(density).toDp() }
    val bottomInset = with(density) { windowsInsets.getBottom(density).toDp() }
    val isTvDevice = remember { activity.applicationContext.isTvDevice() }
    val useRail = isTvDevice || currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

    val updateViewModel: UpdateViewModel = hiltViewModel()
    LaunchedEffect(updateChannel) {
        SplashGate.awaitSplashDone(5000L)
        delay(2000L)
        updateViewModel.checkUpdates(updateChannel)
    }
    val updateState by updateViewModel.updateState.collectAsStateWithLifecycle()

    val coroutineScope = rememberCoroutineScope()
    val homeViewModel: HomeViewModel = hiltViewModel()
    val networkBannerViewModel: NetworkBannerViewModel = hiltViewModel()
    val networkBannerState by networkBannerViewModel.bannerState.collectAsStateWithLifecycle()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isYearInMusicScreen = currentRoute?.startsWith("year_in_music") == true

    val navigationItems = remember(isTvDevice) { if (isTvDevice) Screens.TvMainScreens else Screens.MainScreens }
    val defaultOpenTab by rememberEnumPreference(DefaultOpenTabKey, NavigationTab.HOME)
    val blurNavBar by rememberPreference(BlurNavBarKey, defaultValue = true)
    val blurRadius by rememberPreference(BlurRadiusKey, defaultValue = SettingsDimensions.BlurRadiusDefault)
    val tabOpenedFromShortcut = remember {
        when (activity.intent?.action) {
            ACTION_LIBRARY -> NavigationTab.LIBRARY
            ACTION_SEARCH -> NavigationTab.SEARCH
            else -> null
        }
    }
    val topLevelScreens = remember(navigationItems) { navigationItems.map(Screens::route) + "settings" }

    val searchState = rememberScaffoldSearchState(
        activity = activity, navController = navController, navBackStackEntry = navBackStackEntry,
        navigationItems = navigationItems, topLevelScreens = topLevelScreens,
        playerViewModel = playerViewModel, focusManager = LocalFocusManager.current,
    )

    var lastTabRoute by rememberSaveable { mutableStateOf(Screens.Home.route) }
    LaunchedEffect(currentRoute) {
        if (currentRoute != null && navigationItems.fastAny { it.route == currentRoute }) lastTabRoute = currentRoute
    }
    val selectedTab = selectedTab(currentRoute, lastTabRoute, navigationItems)

    val shouldShowNavigationBar = currentRoute == null || !searchState.active && showsNavigationBar(currentRoute, navigationItems)
    // Downloads tem o próprio cabeçalho, com busca, ordenação e exportação.
    val shouldShowTopBar =
        !searchState.active && currentRoute in topLevelScreens && currentRoute != "settings" && currentRoute != Screens.Downloads.route

    val hasLocalItems by remember(homeViewModel) {
        homeViewModel.allLocalItems.map { it.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val hasYtItems by remember(homeViewModel) {
        homeViewModel.allYtItems.map { it.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    // Home do Spotify: o "Aleatório" sorteia uma playlist da conta; na do YouTube Music, os itens da Home.
    val spotifyHomeShuffleSource = re.muwmix.yuma.home.rememberSpotifyHomeShuffleSource()
    val shouldShowHomeShuffleButton =
        currentRoute == Screens.Home.route &&
            if (spotifyHomeShuffleSource != null) {
                spotifyHomeShuffleSource.isNotEmpty()
            } else {
                hasLocalItems || hasYtItems
            }

    val floatingToolbarBottomPadding = YdsInsets.floatingToolbarBottomPadding()
    val navVisibleHeight = FloatingToolbarHeight

    val playerBottomSheetState = rememberPlayerBottomSheetState(
        maxHeight = maxHeight, bottomInset = bottomInset, shouldShowNav = shouldShowNavigationBar, useRail = useRail,
    )

    val isMiniPlayerVisible by remember(playerViewModel) {
        playerViewModel.uiState.map { it.trackUrl.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    val playerAwareWindowInsets = rememberPlayerAwareWindowInsets(
        useRail = useRail, bottomInset = bottomInset, shouldShowNavigationBar = shouldShowNavigationBar,
        isMiniPlayerVisible = isMiniPlayerVisible, floatingToolbarBottomPadding = floatingToolbarBottomPadding, windowsInsets = windowsInsets,
    )

    val scrollController = rememberScaffoldScrollController(
        navBackStackEntry = navBackStackEntry, playerBottomSheetState = playerBottomSheetState,
        topLevelScreens = topLevelScreens, active = searchState.active,
    )

    val handlePrimaryNavigationClick: (Screens, Boolean) -> Unit = { screen, isSelected ->
        val openTab = {
            lastTabRoute = screen.route
            navController.navigate(screen.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        if (!isSelected) {
            openTab()
        } else if (navController.currentDestination?.route != screen.route) {
            // Numa página de dentro, tocar na aba acesa volta para a raiz dela.
            if (!navController.popBackStack(screen.route, inclusive = false)) openTab()
        } else {
            if (screen == Screens.Search) {
                searchState.openSearch()
                coroutineScope.launch { scrollController.resetSearchOffset() }
            } else {
                navController.currentBackStackEntry?.savedStateHandle?.set("scrollToTop", true)
                if (screen == Screens.Home) coroutineScope.launch { scrollController.resetHomeOffset() }
            }
        }
    }

    LaunchedEffect(navBackStackEntry) {
        val route = navBackStackEntry?.destination?.route
        if (route.shouldCollapsePlayerOnEnter() && playerBottomSheetState.isExpanded) {
            playerBottomSheetState.collapseSoft()
        }
    }

    // O intent que abriu a tela vale uma vez só: a rotação recria a Activity com o mesmo intent.
    var launchIntentHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (launchIntentHandled) return@LaunchedEffect
        launchIntentHandled = true
        // com um pendente, activity.intent é ele mesmo (setIntent em onNewIntent): fica para o efeito abaixo
        if (pendingIntent == null) onHandleIntent(activity.intent, navController)
    }
    LaunchedEffect(pendingIntent) {
        if (pendingIntent == null) return@LaunchedEffect
        onHandleIntent(pendingIntent, navController)
        onClearPendingIntent()
    }

    val haptic = LocalHapticFeedback.current
    val (enableHapticFeedback) = rememberPreference(EnableHapticFeedbackKey, true)
    val hapticView = LocalView.current
    val yumaHaptics = remember(enableHapticFeedback, hapticView) { YumaHapticsImpl(hapticView, enableHapticFeedback) }
    val customHaptic = remember(haptic, enableHapticFeedback) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                if (enableHapticFeedback) haptic.performHapticFeedback(hapticFeedbackType)
            }
        }
    }

    return remember(
        topInset, bottomInset, isTvDevice, useRail, updateViewModel, updateState, coroutineScope, homeViewModel,
        networkBannerState, navBackStackEntry, currentRoute, isYearInMusicScreen, navigationItems, selectedTab, defaultOpenTab,
        blurNavBar, blurRadius, tabOpenedFromShortcut, topLevelScreens,
        searchState, shouldShowNavigationBar, shouldShowTopBar, shouldShowHomeShuffleButton, floatingToolbarBottomPadding,
        navVisibleHeight, playerBottomSheetState, isMiniPlayerVisible, playerAwareWindowInsets, scrollController,
        yumaHaptics, customHaptic,
    ) {
        ScaffoldAppState(
            topInset = topInset, bottomInset = bottomInset, isTvDevice = isTvDevice, useRail = useRail,
            updateViewModel = updateViewModel, updateState = updateState, coroutineScope = coroutineScope,
            homeViewModel = homeViewModel, networkBannerState = networkBannerState, navBackStackEntry = navBackStackEntry,
            currentRoute = currentRoute, isYearInMusicScreen = isYearInMusicScreen, navigationItems = navigationItems,
            selectedTab = selectedTab, defaultOpenTab = defaultOpenTab, blurNavBar = blurNavBar, blurRadius = blurRadius,
            tabOpenedFromShortcut = tabOpenedFromShortcut,
            topLevelScreens = topLevelScreens, searchState = searchState, shouldShowNavigationBar = shouldShowNavigationBar,
            shouldShowTopBar = shouldShowTopBar, shouldShowHomeShuffleButton = shouldShowHomeShuffleButton,
            floatingToolbarBottomPadding = floatingToolbarBottomPadding, navVisibleHeight = navVisibleHeight,
            playerBottomSheetState = playerBottomSheetState, isMiniPlayerVisible = isMiniPlayerVisible,
            playerAwareWindowInsets = playerAwareWindowInsets, scrollController = scrollController,
            handlePrimaryNavigationClick = handlePrimaryNavigationClick, yumaHaptics = yumaHaptics, customHaptic = customHaptic,
        )
    }
}

/** Abrir uma página de detalhe recolhe o player expandido, em todas as fontes (YouTube Music, Spotify, local). */
private val COLLAPSE_PLAYER_ROUTE_PREFIXES =
    listOf(
        "artist/",
        "album/",
        "spotify_album/",
        "spotify_playlist/",
        "spotify_artist/",
        "spotify_liked_songs",
        "online_playlist/",
        "local_playlist/",
        "auto_playlist/",
        "top_playlist/",
        "smart_playlist/",
    )

internal fun String?.shouldCollapsePlayerOnEnter(): Boolean =
    this != null && COLLAPSE_PLAYER_ROUTE_PREFIXES.any { startsWith(it) }
