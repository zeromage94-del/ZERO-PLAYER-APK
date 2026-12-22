/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.navigation

import android.net.Uri
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.defaultUpdateChannel
import re.muwmix.yuma.ui.screens.audiolab.AudioFxScreen
import re.muwmix.yuma.ui.screens.audiolab.AudioLabEqualizerScreen
import re.muwmix.yuma.ui.screens.audiolab.AudioLabScreen
import re.muwmix.yuma.ui.screens.audiolab.AudioPassScreen
import re.muwmix.yuma.ui.screens.audiolab.quality.AudioQualitySourcesScreen
import re.muwmix.yuma.ui.screens.audiolab.transitions.TransitionsScreen
import re.muwmix.yuma.ui.screens.login.LOGIN_ROUTE
import re.muwmix.yuma.ui.screens.login.LOGIN_URL_ARGUMENT
import re.muwmix.yuma.ui.screens.login.LoginScreen
import re.muwmix.yuma.ui.screens.settings.AboutScreen
import re.muwmix.yuma.ui.screens.settings.AccountSettings
import re.muwmix.yuma.ui.screens.settings.AiIntegrationSettings
import re.muwmix.yuma.ui.screens.settings.AppearanceContract
import re.muwmix.yuma.ui.screens.settings.AppearanceSettings
import re.muwmix.yuma.ui.screens.settings.BackupAndRestore
import re.muwmix.yuma.ui.screens.settings.ChangelogScreen
import re.muwmix.yuma.ui.screens.settings.ContentSettings
import re.muwmix.yuma.ui.screens.settings.DebugSettings
import re.muwmix.yuma.ui.screens.settings.graphics.GraphicsContract
import re.muwmix.yuma.ui.screens.settings.graphics.GraphicsSettings
import re.muwmix.yuma.ui.screens.settings.HiddenPlaylistsScreen
import re.muwmix.yuma.ui.screens.settings.IconScreen
import re.muwmix.yuma.ui.screens.settings.IntegrationScreen
import re.muwmix.yuma.ui.screens.settings.InternetSettings
import re.muwmix.yuma.ui.screens.settings.LyricsSettings
import re.muwmix.yuma.ui.screens.settings.PalettePickerScreen
import re.muwmix.yuma.ui.screens.settings.player.PlayerSettings
import re.muwmix.yuma.ui.screens.settings.PoTokenScreen
import re.muwmix.yuma.ui.screens.settings.PrivacySettings
import re.muwmix.yuma.ui.screens.settings.StorageSettings
import re.muwmix.yuma.ui.screens.settings.ThemeCreatorScreen
import re.muwmix.yuma.ui.screens.settings.spotify.transfer.SpotifyTransferScreen
import re.muwmix.yuma.ui.state.UpdateState

internal fun NavGraphBuilder.settingsNavigationRoutes(
    navController: NavHostController,
    updateState: UpdateState,
) {
    composable(SettingsRoutes.ACCOUNT) {
        AccountSettings(navController, updateState)
    }
    composable(SettingsRoutes.HIDDEN_PLAYLISTS) {
        HiddenPlaylistsScreen(navController)
    }
    composable(SettingsRoutes.APPEARANCE) {
        AppearanceSettings(navController)
    }
    composable(SettingsRoutes.GRAPHICS) {
        GraphicsSettings(navController)
    }
    composable(SettingsRoutes.APPEARANCE_ICON) {
        IconScreen(navController)
    }
    composable(SettingsRoutes.APPEARANCE_PALETTE_PICKER) {
        PalettePickerScreen(navController)
    }
    composable(SettingsRoutes.APPEARANCE_THEME_CREATOR) {
        ThemeCreatorScreen(navController)
    }
    composable(SettingsRoutes.CONTENT) {
        ContentSettings(navController)
    }
    composable(SettingsRoutes.PLAYER) {
        PlayerSettings(navController)
    }
    composable(SettingsRoutes.AUDIO_LAB) {
        AudioLabScreen(navController = navController)
    }
    composable(SettingsRoutes.AUDIO_LAB_EQUALIZER) {
        AudioLabEqualizerScreen(navController = navController)
    }
    composable(SettingsRoutes.AUDIO_LAB_FX) {
        AudioFxScreen(navController = navController)
    }
    composable(SettingsRoutes.AUDIO_LAB_QUALITY) {
        AudioQualitySourcesScreen(navController = navController)
    }
    composable(SettingsRoutes.AUDIO_LAB_PASS) {
        AudioPassScreen(navController = navController)
    }
    composable(SettingsRoutes.AUDIO_LAB_TRANSITIONS) {
        TransitionsScreen(navController = navController)
    }
    composable(SettingsRoutes.LYRICS) {
        LyricsSettings(navController)
    }
    composable(SettingsRoutes.INTERNET) {
        InternetSettings(navController)
    }
    composable(SettingsRoutes.STORAGE) {
        StorageSettings(navController)
    }
    composable(SettingsRoutes.PRIVACY) {
        PrivacySettings(navController)
    }
    composable(SettingsRoutes.BACKUP_RESTORE) {
        BackupAndRestore(navController)
    }
    composable(SettingsRoutes.SERVICES) {
        re.muwmix.yuma.ui.screens.settings.services.ServicesCenterScreen(navController)
    }
    composable(SettingsRoutes.INTEGRATION) {
        IntegrationScreen(navController)
    }
    composable(SettingsRoutes.SPOTIFY_TRANSFER) {
        SpotifyTransferScreen(navController)
    }
    composable(SettingsRoutes.CAR) {
        re.muwmix.yuma.ui.screens.settings.car.CarSettings(navController)
    }
    composable(SettingsRoutes.ALARM) {
        re.muwmix.yuma.ui.screens.settings.alarm.AlarmSettings(navController)
    }
    composable(SettingsRoutes.AI_INTEGRATION) {
        AiIntegrationSettings(navController)
    }
    composable(SettingsRoutes.MISC) {
        DebugSettings(navController)
    }
    composable(
        route = SettingsRoutes.CHANGELOG_PATTERN,
        arguments =
            listOf(
                navArgument("channel") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { backStackEntry ->
        val channelName = backStackEntry.arguments?.getString("channel")
        val channel =
            channelName?.let {
                runCatching { UpdateChannel.valueOf(it) }.getOrNull()
            } ?: defaultUpdateChannel
        ChangelogScreen(navController, channel = channel)
    }
    composable(SettingsRoutes.ABOUT) {
        AboutScreen(navController)
    }
    composable(SettingsRoutes.PO_TOKEN) {
        PoTokenScreen(navController)
    }
    composable(
        route = "$LOGIN_ROUTE?$LOGIN_URL_ARGUMENT={$LOGIN_URL_ARGUMENT}",
        arguments =
            listOf(
                navArgument(LOGIN_URL_ARGUMENT) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { backStackEntry ->
        LoginScreen(
            navController,
            startUrl = backStackEntry.arguments?.getString(LOGIN_URL_ARGUMENT)?.let(Uri::decode),
        )
    }
}
