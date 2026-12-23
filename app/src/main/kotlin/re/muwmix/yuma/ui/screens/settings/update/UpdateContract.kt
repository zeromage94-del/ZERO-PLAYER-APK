/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import re.muwmix.yuma.constants.EnableUpdateNotificationKey
import re.muwmix.yuma.constants.UpdateChannelKey
import re.muwmix.yuma.defaultUpdateChannel

internal object UpdateContract {
    const val GITHUB_RELEASES_URL = "https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases"
    const val CHANGELOG_ROUTE_PREFIX = "settings/changelog?channel="
    const val AUTOSTART_ARG_KEY = "autostart"
    const val DOWNLOAD_ARG_KEY = "download"

    val UpdateNotificationKey = EnableUpdateNotificationKey
    val ChannelKey = UpdateChannelKey
    val DefaultChannel = defaultUpdateChannel
}
