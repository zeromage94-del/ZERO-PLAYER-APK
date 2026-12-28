package re.muwmix.yuma.lossless

import android.content.Context
import re.muwmix.yuma.constants.EnableLosslessKey
import re.muwmix.yuma.constants.EnableQobuzKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.constants.QobuzAppIdKey
import re.muwmix.yuma.constants.QobuzAppSecretKey
import re.muwmix.yuma.constants.QobuzUserAuthTokenKey
import re.muwmix.yuma.flaccore.FlacConfig
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync

class FlacConfigImpl(private val context: Context) : FlacConfig {
    override suspend fun qbdlxEnabled(): Boolean {
        val flag = context.dataStore.getAsync(EnableLosslessKey, false)
        if (flag) return true
        return context.dataStore.getAsync(PlaybackSourceKey, PlaybackSource.YT_MUSIC.name) == PlaybackSource.FLAC.name
    }

    override suspend fun qobuzEnabled(): Boolean {
        return context.dataStore.getAsync(EnableQobuzKey, true)
    }

    override suspend fun qbdlxAppId(): String {
        return context.dataStore.getAsync(QobuzAppIdKey, "")
    }

    override suspend fun qbdlxAppSecret(): String {
        return context.dataStore.getAsync(QobuzAppSecretKey, "")
    }

    override suspend fun qbdlxTokenPool(): String {
        return context.dataStore.getAsync(QobuzUserAuthTokenKey, "")
    }
}
