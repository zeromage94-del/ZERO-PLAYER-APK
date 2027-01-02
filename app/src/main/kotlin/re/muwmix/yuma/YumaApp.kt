package re.muwmix.yuma

import android.app.UiModeManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.app.init.rememberAppSplashState
import re.muwmix.yuma.constants.AppFontPreference
import re.muwmix.yuma.constants.CustomFontUriKey
import re.muwmix.yuma.constants.CustomThemeColorKey
import re.muwmix.yuma.constants.DarkModeKey
import re.muwmix.yuma.constants.DefaultCustomThemeColor
import re.muwmix.yuma.constants.DefaultDynamicTheme
import re.muwmix.yuma.constants.DisableAnimationsKey
import re.muwmix.yuma.constants.DynamicThemeKey
import re.muwmix.yuma.constants.FontPreferenceKey
import re.muwmix.yuma.constants.ForceHighRefreshRateKey
import re.muwmix.yuma.constants.HomeBackgroundBrightnessKey
import re.muwmix.yuma.constants.HomeBackgroundParallaxEnabledKey
import re.muwmix.yuma.constants.HomeBackgroundParallaxStrengthKey
import re.muwmix.yuma.constants.HomeBackgroundStyle
import re.muwmix.yuma.constants.HomeBackgroundStyleKey
import re.muwmix.yuma.constants.LiveScenesKey
import re.muwmix.yuma.constants.MarqueeEnabledKey
import re.muwmix.yuma.constants.PureBlackKey
import re.muwmix.yuma.constants.RandomHomeBackgroundOnStartupKey
import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.constants.UpdateChannelKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.onboarding.OnboardingViewModel
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.ui.PlayerViewModel
import re.muwmix.yuma.ui.component.BottomSheetPageState
import re.muwmix.yuma.ui.component.CopiedLinkPrompt
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.motion.ZeroLoader
import re.muwmix.yuma.ui.rememberDynamicThemeColor
import re.muwmix.yuma.ui.scaffold.ScaffoldShell
import re.muwmix.yuma.ui.screens.onboarding.OnboardingRoute
import re.muwmix.yuma.ui.screens.settings.ApplyRefreshRate
import re.muwmix.yuma.ui.screens.settings.DarkMode
import re.muwmix.yuma.ui.screens.settings.graphics.GraphicsContract
import re.muwmix.yuma.ui.screens.settings.rememberSupportedHighestFps
import re.muwmix.yuma.ui.skin.ThemeRevealOverlay
import re.muwmix.yuma.ui.skin.rememberThemeReveal
import re.muwmix.yuma.ui.system.SystemBarController
import re.muwmix.yuma.ui.theme.ArchiveTuneTheme
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.ui.theme.DefaultThemeColor
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.utils.rememberSystemAnimationsOff
import re.muwmix.yuma.utils.PreferenceStore
import re.muwmix.yuma.utils.SyncUtils
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.isLowRamDevice

@Immutable
private data class YumaRootPreferences(
    val updateChannel: UpdateChannel,
    val enableDynamicTheme: Boolean,
    val customThemeColorValue: String,
    val darkTheme: DarkMode,
    val disableAnimations: Boolean,
    val liveScenes: Boolean,
    val forceHighRefreshRate: Boolean,
    val marqueeEnabled: Boolean,
    val homeBackgroundStyle: HomeBackgroundStyle,
    val randomHomeBackgroundOnStartup: Boolean,
    val homeBackgroundParallaxEnabled: Boolean,
    val homeBackgroundParallaxStrength: Float,
    val homeBackgroundBrightness: Float,
    val fontPreference: AppFontPreference,
    val customFontUri: String,
    val pureBlackEnabled: Boolean,
) {
    companion object {
        fun fromPreferences(
            prefs: Preferences,
            defaultDisableAnimations: Boolean,
        ): YumaRootPreferences =
            YumaRootPreferences(
                updateChannel = prefs[UpdateChannelKey].toEnum(defaultUpdateChannel),
                enableDynamicTheme = prefs[DynamicThemeKey] ?: DefaultDynamicTheme,
                customThemeColorValue = prefs[CustomThemeColorKey] ?: DefaultCustomThemeColor,
                darkTheme = prefs[DarkModeKey].toEnum(DarkMode.DEFAULT),
                disableAnimations = prefs[DisableAnimationsKey] ?: defaultDisableAnimations,
                liveScenes = prefs[LiveScenesKey] ?: true,
                forceHighRefreshRate = prefs[ForceHighRefreshRateKey] ?: false,
                marqueeEnabled = prefs[MarqueeEnabledKey] ?: true,
                homeBackgroundStyle = prefs[HomeBackgroundStyleKey].toEnum(HomeBackgroundStyle.OFF),
                randomHomeBackgroundOnStartup = prefs[RandomHomeBackgroundOnStartupKey] ?: false,
                homeBackgroundParallaxEnabled = prefs[HomeBackgroundParallaxEnabledKey] ?: true,
                homeBackgroundParallaxStrength = prefs[HomeBackgroundParallaxStrengthKey] ?: 0.6f,
                homeBackgroundBrightness = prefs[HomeBackgroundBrightnessKey] ?: 1f,
                fontPreference = prefs[FontPreferenceKey].toEnum(AppFontPreference.DEFAULT),
                customFontUri = prefs[CustomFontUriKey] ?: "",
                pureBlackEnabled = prefs[PureBlackKey] ?: false,
            )

        fun fromStore(defaultDisableAnimations: Boolean): YumaRootPreferences =
            YumaRootPreferences(
                updateChannel = PreferenceStore.get(UpdateChannelKey).toEnum(defaultUpdateChannel),
                enableDynamicTheme = PreferenceStore.get(DynamicThemeKey) ?: DefaultDynamicTheme,
                customThemeColorValue = PreferenceStore.get(CustomThemeColorKey) ?: DefaultCustomThemeColor,
                darkTheme = PreferenceStore.get(DarkModeKey).toEnum(DarkMode.DEFAULT),
                disableAnimations = PreferenceStore.get(DisableAnimationsKey) ?: defaultDisableAnimations,
                liveScenes = PreferenceStore.get(LiveScenesKey) ?: true,
                forceHighRefreshRate = PreferenceStore.get(ForceHighRefreshRateKey) ?: false,
                marqueeEnabled = PreferenceStore.get(MarqueeEnabledKey) ?: true,
                homeBackgroundStyle = PreferenceStore.get(HomeBackgroundStyleKey).toEnum(HomeBackgroundStyle.OFF),
                randomHomeBackgroundOnStartup = PreferenceStore.get(RandomHomeBackgroundOnStartupKey) ?: false,
                homeBackgroundParallaxEnabled = PreferenceStore.get(HomeBackgroundParallaxEnabledKey) ?: true,
                homeBackgroundParallaxStrength = PreferenceStore.get(HomeBackgroundParallaxStrengthKey) ?: 0.6f,
                homeBackgroundBrightness = PreferenceStore.get(HomeBackgroundBrightnessKey) ?: 1f,
                fontPreference = PreferenceStore.get(FontPreferenceKey).toEnum(AppFontPreference.DEFAULT),
                customFontUri = PreferenceStore.get(CustomFontUriKey) ?: "",
                pureBlackEnabled = PreferenceStore.get(PureBlackKey) ?: false,
            )
    }
}

@Composable
fun YumaApp(
    activity: ComponentActivity,
    database: MusicDatabase,
    downloadUtil: DownloadUtil,
    syncUtils: SyncUtils,
    playerConnection: PlayerConnection?,
    systemBarController: SystemBarController,
    playerViewModel: PlayerViewModel,
    onboardingViewModel: OnboardingViewModel,
    pendingIntent: Intent?,
    onClearPendingIntent: () -> Unit,
    pendingBackupRestoreUri: Uri?,
    onClearPendingBackupRestoreUri: () -> Unit,
    onNavControllerCreated: (NavHostController) -> Unit,
    onHandleIntent: (Intent?, NavHostController) -> Unit,
    isOnboardingCompleted: Boolean?,
    isReady: Boolean,
    onReadyChange: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    DisposableEffect(navController) {
        onNavControllerCreated(navController)
        onDispose {}
    }

    var playerExpansionFractionProvider by remember { mutableStateOf<() -> Float>({ 0f }) }
    val isHomeScreenVisible by remember {
        derivedStateOf { playerExpansionFractionProvider() < 0.7f }
    }

    val defaultDisableAnimations = remember(activity) { activity.applicationContext.isLowRamDevice() }
    // Um único coletor DataStore na raiz substitui 15 assinaturas separadas a cada gravação de preferência.
    val rootPrefs by remember(activity, defaultDisableAnimations) {
        activity.applicationContext.dataStore.data
            .map { prefs -> YumaRootPreferences.fromPreferences(prefs, defaultDisableAnimations) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(defaultDisableAnimations) { YumaRootPreferences.fromStore(defaultDisableAnimations) })

    val updateChannel = rootPrefs.updateChannel
    val bottomSheetPageState = remember { BottomSheetPageState() }
    val menuState = remember { MenuState() }

    val enableDynamicTheme = rootPrefs.enableDynamicTheme
    val customThemeColorValue = rootPrefs.customThemeColorValue
    val darkTheme = rootPrefs.darkTheme
    val disableAnimations = rootPrefs.disableAnimations || rememberSystemAnimationsOff()
    val forceHighRefreshRate = rootPrefs.forceHighRefreshRate
    val highestFps = rememberSupportedHighestFps()
    ApplyRefreshRate(
        isEnabled = forceHighRefreshRate && highestFps > GraphicsContract.HIGH_REFRESH_RATE_THRESHOLD_FPS,
        targetFps = highestFps,
    )
    val marqueeEnabled = rootPrefs.marqueeEnabled
    val splashState =
        rememberAppSplashState(
            activity = activity,
            isReady = isReady,
            disableAnimations = disableAnimations,
            onReadyChange = onReadyChange,
        )
    val homeBackgroundStyle = rootPrefs.homeBackgroundStyle
    val randomHomeBackgroundOnStartup = rootPrefs.randomHomeBackgroundOnStartup

    val randomStartupStyle =
        remember(randomHomeBackgroundOnStartup) {
            HomeBackgroundStyle.entries.filterNot { it == HomeBackgroundStyle.OFF }.random()
        }

    val effectiveHomeBackgroundStyle =
        if (randomHomeBackgroundOnStartup) {
            randomStartupStyle
        } else {
            homeBackgroundStyle
        }

    val homeBackgroundParallaxEnabled = rootPrefs.homeBackgroundParallaxEnabled
    val homeBackgroundParallaxStrength = rootPrefs.homeBackgroundParallaxStrength
    val homeBackgroundBrightness = rootPrefs.homeBackgroundBrightness
    val fontPreference = rootPrefs.fontPreference
    val customFontUri = rootPrefs.customFontUri
    val isSystemInDarkTheme = isSystemInDarkTheme()
    val skin =
        remember(enableDynamicTheme, customThemeColorValue) {
            if (enableDynamicTheme) null else ZeroSkin.fromPreference(customThemeColorValue)
        }
    val darkMode = if (skin?.isDarkOnly == true) DarkMode.ON else darkTheme
    val useDarkTheme =
        remember(darkMode, isSystemInDarkTheme) {
            if (darkMode == DarkMode.AUTO) isSystemInDarkTheme else darkMode == DarkMode.ON
        }
    val pureBlackEnabled = rootPrefs.pureBlackEnabled
    val pureBlack = pureBlackEnabled && useDarkTheme

    val dynamicThemeColorState =
        rememberDynamicThemeColor(
            activity = activity,
            playerConnection = playerConnection,
            enableDynamicTheme = enableDynamicTheme || skin == ZeroSkin.ECLIPSE,
            customThemeColorValue = customThemeColorValue,
            isSystemInDarkTheme = isSystemInDarkTheme,
        )

    LaunchedEffect(isReady, darkMode) {
        if (!isReady) return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
                when (darkMode) {
                    DarkMode.ON -> UiModeManager.MODE_NIGHT_YES
                    DarkMode.OFF -> UiModeManager.MODE_NIGHT_NO
                    DarkMode.AUTO -> UiModeManager.MODE_NIGHT_AUTO
                },
            )
        } else {
            AppCompatDelegate.setDefaultNightMode(
                when (darkMode) {
                    DarkMode.ON -> AppCompatDelegate.MODE_NIGHT_YES
                    DarkMode.OFF -> AppCompatDelegate.MODE_NIGHT_NO
                    DarkMode.AUTO -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                },
            )
        }
    }

    ArchiveTuneTheme(
        darkTheme = useDarkTheme,
        pureBlack = pureBlack,
        themeColor = dynamicThemeColorState.themeColor,
        seedPalette = if (!enableDynamicTheme) dynamicThemeColorState.seedPalette else null,
        disableAnimations = disableAnimations,
        fontPreference = fontPreference,
        customFontUri = customFontUri,
        skin = skin,
        skinAccent = dynamicThemeColorState.themeColor.takeIf { skin == ZeroSkin.ECLIPSE && it != DefaultThemeColor },
    ) {
        LaunchedEffect(useDarkTheme) {
            systemBarController.setSystemBarAppearance(useDarkTheme)
        }

        if (isOnboardingCompleted == null || !isReady) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                ZeroLoader()
            }
            return@ArchiveTuneTheme
        }

        if (isOnboardingCompleted == false || activity.intent.getBooleanExtra("force_onboarding", false)) {
            OnboardingRoute(viewModel = onboardingViewModel)
            return@ArchiveTuneTheme
        }

        val themeReveal = rememberThemeReveal(activity.window)
        Box(modifier = Modifier.fillMaxSize()) {
            ScaffoldShell(
                activity = activity,
                navController = navController,
                database = database,
                downloadUtil = downloadUtil,
                syncUtils = syncUtils,
                playerConnection = playerConnection,
                systemBarController = systemBarController,
                playerViewModel = playerViewModel,
                bottomSheetPageState = bottomSheetPageState,
                menuState = menuState,
                updateChannel = updateChannel,
                isHomeScreenVisible = isHomeScreenVisible,
                playerExpansionFraction = { playerExpansionFractionProvider() },
                onExpansionFraction = { playerExpansionFractionProvider = it },
                disableAnimations = disableAnimations,
                liveScenes = rootPrefs.liveScenes,
                themeReveal = themeReveal,
                marqueeEnabled = marqueeEnabled,
                splashEnabled = splashState.splashEnabled,
                useDarkTheme = useDarkTheme,
                pureBlack = pureBlack,
                homeBackgroundStyle = effectiveHomeBackgroundStyle,
                homeBackgroundParallaxEnabled = homeBackgroundParallaxEnabled,
                homeBackgroundParallaxStrength = homeBackgroundParallaxStrength,
                homeBackgroundBrightness = homeBackgroundBrightness,
                contentAlpha = splashState.contentAlpha,
                contentMounted = splashState.contentMounted,
                contentVisible = splashState.contentVisible,
                onPrewarmStart = splashState.onPrewarmStart,
                onBurstStart = splashState.onBurstStart,
                splashDone = splashState.splashDone,
                onSplashDismiss = splashState.onSplashDismiss,
                pendingIntent = pendingIntent,
                onClearPendingIntent = onClearPendingIntent,
                pendingBackupRestoreUri = pendingBackupRestoreUri,
                onClearPendingBackupRestoreUri = onClearPendingBackupRestoreUri,
                onHandleIntent = onHandleIntent,
            )
            CopiedLinkPrompt(
                onOpen = { url -> onHandleIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)), navController) },
                modifier = Modifier.align(Alignment.TopCenter),
            )
            ThemeRevealOverlay(themeReveal)
        }
    }
}
