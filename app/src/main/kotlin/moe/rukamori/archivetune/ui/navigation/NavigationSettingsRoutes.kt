/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.navigation

import android.net.Uri
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import moe.rukamori.archivetune.constants.UpdateChannel
import moe.rukamori.archivetune.defaultUpdateChannel
import moe.rukamori.archivetune.ui.screens.audiolab.AudioFxScreen
import moe.rukamori.archivetune.ui.screens.audiolab.AudioLabEqualizerScreen
import moe.rukamori.archivetune.ui.screens.audiolab.AudioLabScreen
import moe.rukamori.archivetune.ui.screens.audiolab.AudioPassScreen
import moe.rukamori.archivetune.ui.screens.audiolab.quality.AudioQualitySourcesScreen
import moe.rukamori.archivetune.ui.screens.audiolab.transitions.TransitionsScreen
import moe.rukamori.archivetune.ui.screens.login.LOGIN_ROUTE
import moe.rukamori.archivetune.ui.screens.login.LOGIN_URL_ARGUMENT
import moe.rukamori.archivetune.ui.screens.login.LoginScreen
import moe.rukamori.archivetune.ui.screens.settings.AboutScreen
import moe.rukamori.archivetune.ui.screens.settings.AccountSettings
import moe.rukamori.archivetune.ui.screens.settings.AiIntegrationSettings
import moe.rukamori.archivetune.ui.screens.settings.AppearanceContract
import moe.rukamori.archivetune.ui.screens.settings.AppearanceSettings
import moe.rukamori.archivetune.ui.screens.settings.BackupAndRestore
import moe.rukamori.archivetune.ui.screens.settings.ChangelogScreen
import moe.rukamori.archivetune.ui.screens.settings.ContentSettings
import moe.rukamori.archivetune.ui.screens.settings.DebugSettings
import moe.rukamori.archivetune.ui.screens.settings.graphics.GraphicsContract
import moe.rukamori.archivetune.ui.screens.settings.graphics.GraphicsSettings
import moe.rukamori.archivetune.ui.screens.settings.HiddenPlaylistsScreen
import moe.rukamori.archivetune.ui.screens.settings.IconScreen
import moe.rukamori.archivetune.ui.screens.settings.IntegrationScreen
import moe.rukamori.archivetune.ui.screens.settings.InternetSettings
import moe.rukamori.archivetune.ui.screens.settings.LyricsSettings
import moe.rukamori.archivetune.ui.screens.settings.PalettePickerScreen
import moe.rukamori.archivetune.ui.screens.settings.player.PlayerSettings
import moe.rukamori.archivetune.ui.screens.settings.PoTokenScreen
import moe.rukamori.archivetune.ui.screens.settings.PrivacySettings
import moe.rukamori.archivetune.ui.screens.settings.StorageSettings
import moe.rukamori.archivetune.ui.screens.settings.ThemeCreatorScreen
import moe.rukamori.archivetune.ui.screens.settings.spotify.transfer.SpotifyTransferScreen
import moe.rukamori.archivetune.ui.state.UpdateState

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
        moe.rukamori.archivetune.ui.screens.settings.services.ServicesCenterScreen(navController)
    }
    composable(SettingsRoutes.INTEGRATION) {
        IntegrationScreen(navController)
    }
    composable(SettingsRoutes.SPOTIFY_TRANSFER) {
        SpotifyTransferScreen(navController)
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
