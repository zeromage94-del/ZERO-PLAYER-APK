package re.muwmix.yuma.ui.scaffold

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.valentinilk.shimmer.LocalShimmerTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.MutableStateFlow
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.LocalBlurDisabled
import re.muwmix.yuma.LocalMarqueeEnabled
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.constants.HomeBackgroundStyle
import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.DownloadedTrackCatalogEntryPoint
import re.muwmix.yuma.home.effects.HomeBackgroundSettings
import re.muwmix.yuma.home.effects.LocalHomeBackgroundStyle
import re.muwmix.yuma.home.effects.ScreenBackground
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.ui.PlayerViewModel
import re.muwmix.yuma.ui.component.BottomSheetPageState
import re.muwmix.yuma.ui.component.LocalBottomSheetPageState
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.component.shimmer.ShimmerTheme
import re.muwmix.yuma.ui.component.splash.SplashConfig
import re.muwmix.yuma.ui.component.splash.SplashOverlay
import re.muwmix.yuma.ui.haptics.LocalYumaHaptics
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalDownloadedTracks
import re.muwmix.yuma.ui.main.LocalOpenRoute
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.main.LocalSnackbarHostState
import re.muwmix.yuma.ui.main.LocalSyncUtils
import re.muwmix.yuma.ui.motion.LocalLiveScenes
import re.muwmix.yuma.ui.navigation.openRoute
import re.muwmix.yuma.ui.player.host.PlayerOverlayHost
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.skin.LocalThemeReveal
import re.muwmix.yuma.ui.skin.ScrollPause
import re.muwmix.yuma.ui.skin.ThemeReveal
import re.muwmix.yuma.ui.skin.splashColors
import re.muwmix.yuma.ui.system.SystemBarController
import re.muwmix.yuma.ui.system.rememberBarScrollVisibility
import re.muwmix.yuma.ui.theme.LocalZeroPalette
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.utils.LocalAppContentObscured
import re.muwmix.yuma.ui.utils.LocalGlobalVisibility
import re.muwmix.yuma.ui.utils.LocalPlayerIsExpanded
import re.muwmix.yuma.utils.SyncUtils

@Composable
internal fun ScaffoldShell(
    activity: ComponentActivity,
    navController: NavHostController,
    database: MusicDatabase,
    downloadUtil: DownloadUtil,
    syncUtils: SyncUtils,
    playerConnection: PlayerConnection?,
    systemBarController: SystemBarController,
    playerViewModel: PlayerViewModel,
    bottomSheetPageState: BottomSheetPageState,
    menuState: MenuState,
    updateChannel: UpdateChannel,
    isHomeScreenVisible: Boolean,
    playerExpansionFraction: () -> Float = { 0f },
    onExpansionFraction: (() -> Float) -> Unit,
    disableAnimations: Boolean,
    liveScenes: Boolean,
    themeReveal: ThemeReveal,
    marqueeEnabled: Boolean = true,
    splashEnabled: Boolean,
    useDarkTheme: Boolean,
    pureBlack: Boolean,
    homeBackgroundStyle: HomeBackgroundStyle,
    homeBackgroundParallaxEnabled: Boolean,
    homeBackgroundParallaxStrength: Float,
    homeBackgroundBrightness: Float,
    contentAlpha: () -> Float,
    contentMounted: Boolean,
    contentVisible: Boolean,
    onPrewarmStart: () -> Unit,
    onBurstStart: () -> Unit,
    splashDone: Boolean,
    onSplashDismiss: () -> Unit,
    pendingIntent: Intent?,
    onClearPendingIntent: () -> Unit,
    pendingBackupRestoreUri: Uri?,
    onClearPendingBackupRestoreUri: () -> Unit,
    onHandleIntent: (Intent?, NavHostController) -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(if (pureBlack) Color.Black else MaterialTheme.colorScheme.surface),
    ) {
        val appState = rememberScaffoldAppState(
            activity = activity,
            navController = navController,
            playerViewModel = playerViewModel,
            updateChannel = updateChannel,
            maxHeight = maxHeight,
            pendingIntent = pendingIntent,
            onClearPendingIntent = onClearPendingIntent,
            onHandleIntent = onHandleIntent,
        )

        val isAppContentObscuredState = remember(playerExpansionFraction) {
            derivedStateOf { playerExpansionFraction() > 0.001f }
        }

        val isHeaderOverArtwork by remember(appState.scrollController, appState.currentRoute, appState.shouldShowTopBar) {
            derivedStateOf {
                appState.shouldShowTopBar &&
                    appState.currentRoute == Screens.Home.route &&
                    appState.scrollController.isHomeHeaderOverArtwork
            }
        }

        val scaffoldHazeState = rememberScaffoldHazeState(blurNavBar = appState.blurNavBar)
        val downloadedTrackCatalog =
            remember(activity) {
                EntryPointAccessors
                    .fromApplication(activity.applicationContext, DownloadedTrackCatalogEntryPoint::class.java)
                    .downloadedTrackCatalog()
            }
        val downloadedTracks = downloadedTrackCatalog.tracks.collectAsStateWithLifecycle()
        // App de volta ao primeiro plano: arquivos apagados no gerenciador de arquivos saem do catálogo e do banco.
        androidx.lifecycle.compose.LifecycleResumeEffect(downloadedTrackCatalog) {
            downloadedTrackCatalog.reconcile()
            onPauseOrDispose { }
        }

        // Texto correndo redesenha a tela inteira sem parar: só vale a bateria enquanto a música toca.
        val isMusicPlaying by remember(playerConnection) { playerConnection?.isPlaying ?: MutableStateFlow(false) }
            .collectAsStateWithLifecycle()
        val isMarqueeRunning = marqueeEnabled && isMusicPlaying
        val isCoveredByPlayer by remember(playerExpansionFraction) {
            derivedStateOf { playerExpansionFraction() >= SettingsDimensions.FullyExpandedThreshold }
        }

        val snackbarHostState = remember { SnackbarHostState() }
        // Sessão do YouTube Music expirada (LOGIN_REQUIRED com cookie salvo): avisa uma vez, discretamente.
        val ytmSessionExpired by re.muwmix.yuma.utils.YtmSessionHealth.expired.collectAsStateWithLifecycle()
        val sessionExpiredMessage = androidx.compose.ui.res.stringResource(re.muwmix.yuma.R.string.ytm_session_expired)
        val sessionExpiredAction = androidx.compose.ui.res.stringResource(re.muwmix.yuma.R.string.ytm_session_expired_action)
        LaunchedEffect(ytmSessionExpired) {
            if (!ytmSessionExpired) return@LaunchedEffect
            re.muwmix.yuma.utils.YtmSessionHealth.acknowledge()
            val result =
                snackbarHostState.showSnackbar(
                    message = sessionExpiredMessage,
                    actionLabel = sessionExpiredAction,
                    duration = androidx.compose.material3.SnackbarDuration.Long,
                )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                navController.navigate(re.muwmix.yuma.ui.screens.login.LOGIN_ROUTE)
            }
        }

        CompositionLocalProvider(
            LocalYumaHaptics provides appState.yumaHaptics,
            LocalHapticFeedback provides appState.customHaptic,
            LocalAnimationsDisabled provides disableAnimations,
            LocalLiveScenes provides liveScenes,
            LocalThemeReveal provides themeReveal,
            LocalBlurDisabled provides (scaffoldHazeState.effectiveHazeState == null),
            LocalMarqueeEnabled provides isMarqueeRunning,
            LocalHomeBackgroundStyle provides HomeBackgroundSettings(homeBackgroundStyle, homeBackgroundParallaxEnabled, homeBackgroundParallaxStrength, homeBackgroundBrightness),
            LocalDatabase provides database,
            LocalContentColor provides if (pureBlack) Color.White else contentColorFor(MaterialTheme.colorScheme.surface),
            LocalPlayerConnection provides playerConnection,
            LocalPlayerAwareWindowInsets provides appState.playerAwareWindowInsets,
            LocalDownloadUtil provides downloadUtil,
            LocalDownloadedTracks provides downloadedTracks,
            LocalShimmerTheme provides ShimmerTheme,
            LocalSyncUtils provides syncUtils,
            LocalSnackbarHostState provides snackbarHostState,
            LocalOpenRoute provides remember(menuState, appState, playerViewModel, navController) {
                { route ->
                    menuState.dismiss()
                    appState.playerBottomSheetState.collapseSoft()
                    playerViewModel.requestSheetCollapse()
                    navController.openRoute(route)
                }
            },
            LocalBottomSheetPageState provides bottomSheetPageState,
            LocalMenuState provides menuState,
            LocalGlobalVisibility provides isHomeScreenVisible,
            LocalPlayerIsExpanded provides appState.playerBottomSheetState.isExpanded,
            LocalAppContentObscured provides isAppContentObscuredState,
        ) {
            val scrollPause = remember { ScrollPause() }
            ScreenBackground(
                isVisible = LocalGlobalVisibility.current,
                isHome = appState.currentRoute == Screens.Home.route,
                isSplash = splashEnabled && !contentVisible,
                scrollPause = scrollPause,
                // Montado com o player por cima (só pausa a animação), mas fora do desenho quando ele cobre tudo.
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (playerExpansionFraction() >= 1f) 0f else 1f },
            )
            if (contentMounted || !splashEnabled) {
                Row(
                    modifier = Modifier
                        .graphicsLayer {
                            val alphaValue = contentAlpha()
                            alpha = alphaValue
                            translationY = (1f - alphaValue) * SplashConfig.Reveal.RISE_DP.dp.toPx()
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }
                        .pointerInput(contentVisible) {
                            if (!contentVisible) {
                                awaitPointerEventScope {
                                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                ) {
                    val barScrollVisibility = rememberBarScrollVisibility()
                    // A rolagem da tela anterior não pode deixar a próxima sem a barra de navegação.
                    LaunchedEffect(appState.navBackStackEntry?.id) { barScrollVisibility.show() }

                    ScaffoldNavigationRailChrome(
                        appState = appState,
                        hazeState = scaffoldHazeState.effectiveHazeState,
                        disableAnimations = disableAnimations,
                        pureBlack = pureBlack,
                    )

                    Box(
                        modifier = Modifier.fillMaxSize().nestedScroll(scrollPause.connection).nestedScroll(barScrollVisibility.nestedScrollConnection),
                    ) {
                        ScaffoldChrome(
                            appState = appState,
                            navController = navController,
                            scaffoldHazeState = scaffoldHazeState,
                            pureBlack = pureBlack,
                            splashDone = splashDone,
                            disableAnimations = disableAnimations,
                        ) {
                            CompositionLocalProvider(
                                LocalScaffoldHazeState provides scaffoldHazeState.effectiveHazeState,
                                // Com o player aberto por cima, a tela de trás não aparece.
                                LocalMarqueeEnabled provides (isMarqueeRunning && !isCoveredByPlayer),
                            ) {
                                ScaffoldBody(
                                    navController = navController,
                                    appState = appState,
                                    scaffoldHazeState = scaffoldHazeState,
                                    updateChannel = updateChannel,
                                    playerExpansionFraction = playerExpansionFraction,
                                )
                            }
                        }

                        PlayerOverlayHost(
                            modifier = Modifier.fillMaxSize(),
                            navController = navController,
                            sheetState = appState.playerBottomSheetState,
                            shouldShowNav = appState.shouldShowNavigationBar,
                            isYearInMusic = appState.isYearInMusicScreen,
                            useRail = appState.useRail,
                            hazeState = scaffoldHazeState.effectiveHazeState,
                            blurRadius = appState.blurRadius,
                            pureBlack = pureBlack,
                            playerViewModel = playerViewModel,
                            blurNavBar = appState.blurNavBar,
                            systemBarController = systemBarController,
                            window = activity.window,
                            useDarkTheme = useDarkTheme,
                            isHeaderOverArtwork = isHeaderOverArtwork && splashDone,
                            navigationItems = appState.navigationItems,
                            navBackStackEntry = appState.navBackStackEntry,
                            selectedTab = appState.selectedTab,
                            handlePrimaryNavigationClick = appState.handlePrimaryNavigationClick,
                            onSearchItemDoubleClick = appState.searchState.openSearch,
                            disableAnimations = disableAnimations,
                            navVisibleHeight = appState.navVisibleHeight,
                            floatingToolbarBottomPadding = appState.floatingToolbarBottomPadding,
                            onExpansionFraction = onExpansionFraction,
                            scrollVisibilityFactor = barScrollVisibility.scrollVisibilityFactor,
                        )

                        GlobalDialogsHost(
                            navController = navController,
                            networkBannerState = appState.networkBannerState,
                            pendingBackupRestoreUri = pendingBackupRestoreUri,
                            onDismissBackupRestore = onClearPendingBackupRestoreUri,
                            splashDone = splashDone,
                            shouldShowTopBar = appState.shouldShowTopBar,
                            topInset = appState.topInset,
                            updateChannel = updateChannel,
                            coroutineScope = appState.coroutineScope,
                            onExpandPlayer = { appState.playerBottomSheetState.expandSoft() },
                            onCollapsePlayer = {
                                if (appState.playerBottomSheetState.isExpanded) {
                                    appState.playerBottomSheetState.collapseSoft()
                                }
                            },
                        )

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom))
                                .padding(bottom = 16.dp),
                        )
                    }
                }
            }
            if (splashDone || !splashEnabled) re.muwmix.yuma.ui.car.CarModeHost()
            if (splashEnabled) {
                val splashColors = LocalZeroSkin.current?.takeIf { useDarkTheme }?.splashColors(LocalZeroPalette.current)
                SplashOverlay(
                    isDark = useDarkTheme,
                    contentColor = splashColors?.stars,
                    glowColor = splashColors?.glow,
                    onBurstStart = onBurstStart,
                    onPrewarmStart = onPrewarmStart,
                    onDismiss = onSplashDismiss,
                )
            }
        }
    }
}
