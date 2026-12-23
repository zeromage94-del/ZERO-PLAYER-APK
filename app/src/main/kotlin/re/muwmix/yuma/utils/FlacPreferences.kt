/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import androidx.compose.runtime.Composable
import re.muwmix.yuma.constants.EnableCommunityLosslessKey
import re.muwmix.yuma.constants.EnableLosslessKey
import re.muwmix.yuma.constants.EnableQobuzKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.constants.QobuzAppIdKey
import re.muwmix.yuma.constants.QobuzAppSecretKey
import re.muwmix.yuma.constants.QobuzUserAuthTokenKey

@Composable
fun rememberCanDownloadFlac(): Boolean {
    val (enableLossless) = rememberPreference(EnableLosslessKey, false)
    val (playbackSource) = rememberEnumPreference(PlaybackSourceKey, PlaybackSource.YT_MUSIC)
    val (enableQobuz) = rememberPreference(EnableQobuzKey, true)
    val (qobuzAppId) = rememberPreference(QobuzAppIdKey, "")
    val (qobuzAppSecret) = rememberPreference(QobuzAppSecretKey, "")
    val (qobuzUserAuthToken) = rememberPreference(QobuzUserAuthTokenKey, "")
    val (enableCommunity) = rememberPreference(EnableCommunityLosslessKey, false)

    val losslessOn = enableLossless || playbackSource == PlaybackSource.FLAC
    val ownQobuzReady =
        enableQobuz &&
            qobuzAppId.isNotBlank() &&
            qobuzAppSecret.isNotBlank() &&
            qobuzUserAuthToken.isNotBlank()

    return losslessOn && (ownQobuzReady || enableCommunity)
}
