package re.muwmix.yuma.lossless

import android.content.Context
import androidx.datastore.preferences.core.edit
import re.muwmix.yuma.constants.CommunityCustomServerApiKeyKey
import re.muwmix.yuma.constants.CommunityCustomServerUrlKey
import re.muwmix.yuma.constants.CommunityLosslessBackendKey
import re.muwmix.yuma.constants.CommunityLosslessRegionKey
import re.muwmix.yuma.constants.DefaultCommunityLossless
import re.muwmix.yuma.constants.EnableCommunityLosslessKey
import re.muwmix.yuma.constants.EnableLosslessKey
import re.muwmix.yuma.constants.MonochromeSessionExpiresKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.flaccore.community.CommunityBackend
import re.muwmix.yuma.flaccore.community.CommunityLosslessConfig
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync

class CommunityLosslessConfigImpl(private val context: Context) : CommunityLosslessConfig {
    override suspend fun losslessEnabled(): Boolean {
        val flag = context.dataStore.getAsync(EnableLosslessKey, false)
        val source = context.dataStore.getAsync(PlaybackSourceKey, PlaybackSource.YT_MUSIC.name)
            .toEnum(PlaybackSource.YT_MUSIC)
        return flag || source == PlaybackSource.FLAC
    }

    override suspend fun enabled(): Boolean =
        context.dataStore.getAsync(EnableCommunityLosslessKey, DefaultCommunityLossless)

    override suspend fun selectedBackend(): CommunityBackend =
        CommunityBackend.fromId(
            context.dataStore.getAsync(CommunityLosslessBackendKey, CommunityBackend.AUTO.id),
        )

    override suspend fun region(): String =
        context.dataStore.getAsync(CommunityLosslessRegionKey, "US")

    override suspend fun customServerUrl(): String =
        context.dataStore.getAsync(CommunityCustomServerUrlKey, "")

    override suspend fun customServerApiKey(): String =
        context.dataStore.getAsync(CommunityCustomServerApiKeyKey, "")

    override suspend fun monochromeSessionToken(): String =
        context.dataStore.getAsync(MonochromeSessionTokenKey, "")

    override suspend fun monochromeSessionExpiresSec(): Long =
        context.dataStore.getAsync(MonochromeSessionExpiresKey, 0L)

    override suspend fun saveMonochromeSession(session: String, expiresSec: Long) {
        context.dataStore.edit { prefs ->
            prefs[MonochromeSessionTokenKey] = session
            prefs[MonochromeSessionExpiresKey] = expiresSec
        }
    }

    override suspend fun clearMonochromeSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(MonochromeSessionTokenKey)
            prefs.remove(MonochromeSessionExpiresKey)
        }
    }
}
