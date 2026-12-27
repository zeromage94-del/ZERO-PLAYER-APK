package re.muwmix.yuma.lossless

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import re.muwmix.yuma.flaccore.FlacKvStore
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync

class FlacKvStoreImpl(private val context: Context) : FlacKvStore {
    override suspend fun get(key: String): String? {
        val prefKey = stringPreferencesKey(KEY_PREFIX + key)
        return context.dataStore.getAsync(prefKey)
    }

    override suspend fun put(key: String, value: String?) {
        val prefKey = stringPreferencesKey(KEY_PREFIX + key)
        context.dataStore.edit { prefs ->
            if (value == null) {
                prefs.remove(prefKey)
            } else {
                prefs[prefKey] = value
            }
        }
    }

    companion object {
        /** Aqui ficam o token colado, o login e o App Secret do Qobuz: o backup trata o prefixo inteiro como conta. */
        const val KEY_PREFIX = "flac_kv_"

        /** Login por e-mail gravado pelo QbdlxCredentialStore. As telas só perguntam se existe. */
        val EmailLoginAppIdKey = stringPreferencesKey(KEY_PREFIX + "login_app_id")
        val EmailLoginAppSecretKey = stringPreferencesKey(KEY_PREFIX + "login_app_secret")
        val EmailLoginTokenKey = stringPreferencesKey(KEY_PREFIX + "login_token")
    }
}
