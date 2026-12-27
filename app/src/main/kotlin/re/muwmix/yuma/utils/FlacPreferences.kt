/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import re.muwmix.yuma.constants.CommunityCustomServerUrlKey
import re.muwmix.yuma.constants.CommunityLosslessBackendKey
import re.muwmix.yuma.constants.CommunityUnreachableAtKey
import re.muwmix.yuma.constants.DefaultCommunityLossless
import re.muwmix.yuma.constants.EnableCommunityLosslessKey
import re.muwmix.yuma.constants.EnableLosslessKey
import re.muwmix.yuma.constants.EnableQobuzKey
import re.muwmix.yuma.constants.MonochromeSessionExpiresKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.constants.QobuzAppIdKey
import re.muwmix.yuma.constants.QobuzAppSecretKey
import re.muwmix.yuma.constants.QobuzUserAuthTokenKey
import re.muwmix.yuma.flaccore.community.CommunityBackend
import re.muwmix.yuma.lossless.CommunitySourceState
import re.muwmix.yuma.lossless.FlacKvStoreImpl
import re.muwmix.yuma.lossless.QobuzAccount
import re.muwmix.yuma.lossless.communitySourceState
import re.muwmix.yuma.lossless.qobuzAccountOf

@Composable
fun rememberFlacEnabled(): Boolean {
    val (enableLossless) = rememberPreference(EnableLosslessKey, false)
    val (playbackSource) = rememberEnumPreference(PlaybackSourceKey, PlaybackSource.YT_MUSIC)
    return enableLossless || playbackSource == PlaybackSource.FLAC
}

@Composable
fun rememberQobuzAccount(): QobuzAccount {
    val (appId) = rememberPreference(QobuzAppIdKey, "")
    val (appSecret) = rememberPreference(QobuzAppSecretKey, "")
    val (userAuthToken) = rememberPreference(QobuzUserAuthTokenKey, "")
    val (loginAppId) = rememberPreference(FlacKvStoreImpl.EmailLoginAppIdKey, "")
    val (loginAppSecret) = rememberPreference(FlacKvStoreImpl.EmailLoginAppSecretKey, "")
    val (loginToken) = rememberPreference(FlacKvStoreImpl.EmailLoginTokenKey, "")
    return qobuzAccountOf(
        pasted = listOf(appId, appSecret, userAuthToken),
        emailLogin = listOf(loginAppId, loginAppSecret, loginToken),
    )
}

/** Situação da fonte comunitária, com o tempo de sessão atualizado enquanto a tela está aberta. */
@Composable
fun rememberCommunitySourceState(): CommunitySourceState {
    val (isEnabled) = rememberPreference(EnableCommunityLosslessKey, DefaultCommunityLossless)
    val (backendId) = rememberPreference(CommunityLosslessBackendKey, CommunityBackend.AUTO.id)
    val (ownServer) = rememberPreference(CommunityCustomServerUrlKey, "")
    val (session) = rememberPreference(MonochromeSessionTokenKey, "")
    val (sessionExpires) = rememberPreference(MonochromeSessionExpiresKey, 0L)
    val (unreachableAt) = rememberPreference(CommunityUnreachableAtKey, 0L)
    val now by produceState(System.currentTimeMillis(), session, sessionExpires, unreachableAt) {
        while (true) {
            value = System.currentTimeMillis()
            delay(30_000L)
        }
    }
    return communitySourceState(
        isEnabled = isEnabled,
        usesMonochrome = CommunityBackend.fromId(backendId) != CommunityBackend.CUSTOM,
        hasOwnServer = ownServer.isNotBlank(),
        hasSession = session.isNotBlank(),
        sessionExpiresSec = sessionExpires,
        unreachableAtMillis = unreachableAt,
        nowMillis = now,
    )
}

@Composable
fun rememberCanDownloadFlac(): Boolean {
    val (enableQobuz) = rememberPreference(EnableQobuzKey, true)
    val (enableCommunity) = rememberPreference(EnableCommunityLosslessKey, DefaultCommunityLossless)
    val hasQobuz = rememberQobuzAccount() != QobuzAccount.None && enableQobuz

    return rememberFlacEnabled() && (hasQobuz || enableCommunity)
}
