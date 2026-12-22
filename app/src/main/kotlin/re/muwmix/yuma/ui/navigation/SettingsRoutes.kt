package re.muwmix.yuma.ui.navigation

import re.muwmix.yuma.ui.screens.settings.graphics.GraphicsContract

/**
 * Single source of truth for all Settings navigation routes.
 * Shared between NavGraph registration and every `navController.navigate(...)` caller
 * so route drift cannot cause runtime `IllegalArgumentException` crashes.
 */
object SettingsRoutes {
    const val ROOT = "settings"
    const val ACCOUNT = "settings/account"
    const val HIDDEN_PLAYLISTS = "settings/hidden_playlists"
    const val APPEARANCE = "settings/appearance"
    const val GRAPHICS = GraphicsContract.GRAPHICS_SETTINGS_ROUTE
    const val APPEARANCE_ICON = "settings/appearance/icon"
    const val APPEARANCE_PALETTE_PICKER = "settings/appearance/palette_picker"
    const val APPEARANCE_THEME_CREATOR = "settings/appearance/theme_creator"
    const val CONTENT = "settings/content"
    const val PLAYER = "settings/player"
    const val AUDIO_LAB = "settings/audio_lab"
    const val AUDIO_LAB_EQUALIZER = "settings/audio_lab/equalizer"
    const val AUDIO_LAB_FX = "settings/audio_lab/fx"
    const val AUDIO_LAB_QUALITY = "settings/audio_lab/quality"
    const val AUDIO_LAB_PASS = "settings/audio_lab/pass"
    const val AUDIO_LAB_TRANSITIONS = "settings/audio_lab/transitions"
    const val LYRICS = "settings/lyrics"
    const val INTERNET = "settings/internet"
    const val STORAGE = "settings/storage"
    const val PRIVACY = "settings/privacy"
    const val BACKUP_RESTORE = "settings/backup_restore"
    const val SERVICES = "settings/services"
    const val INTEGRATION = "settings/integration"
    const val SPOTIFY_TRANSFER = "settings/spotify/transfer"
    const val CAR = "settings/car"
    const val ALARM = "settings/alarm"
    const val AI_INTEGRATION = "settings/ai_integration"
    const val MISC = "settings/misc"
    const val CHANGELOG_PATTERN = "settings/changelog?channel={channel}"
    const val ABOUT = "settings/about"
    const val PO_TOKEN = "settings/po_token"
    const val UPDATE = "settings/update"
    const val UPDATE_AUTOSTART = "settings/update?autostart=1"
    const val UPDATE_PATTERN = "settings/update?autostart={autostart}&download={download}"

    fun changelog(channel: String): String = "settings/changelog?channel=$channel"
}
