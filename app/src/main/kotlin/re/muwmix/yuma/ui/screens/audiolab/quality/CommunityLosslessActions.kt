/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.audiolab.quality

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.edit
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CommunityCustomServerApiKeyKey
import re.muwmix.yuma.constants.CommunityCustomServerUrlKey
import re.muwmix.yuma.constants.CommunityUnreachableAtKey
import re.muwmix.yuma.constants.EnableCommunityLosslessKey
import re.muwmix.yuma.constants.EnableLosslessKey
import re.muwmix.yuma.constants.MonochromeSessionExpiresKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.flaccore.community.CommunityBackendHealthChecker
import re.muwmix.yuma.flaccore.community.CommunityLosslessSource
import re.muwmix.yuma.innertube.network.SharedHttpClient
import re.muwmix.yuma.lossless.MonochromeWebCheckImpl
import re.muwmix.yuma.utils.dataStore

/** O que dá para fazer com a fonte comunitária. Usado pelo cartão e pela folha de configuração. */
@Stable
internal class CommunityLosslessActions(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var isActivating by mutableStateOf(false)
        private set
    var isTesting by mutableStateOf(false)
        private set
    var testResults by mutableStateOf<List<CommunityBackendHealthChecker.Result>>(emptyList())
        private set

    fun turnOn() {
        scope.launch { context.dataStore.edit { it.enableCommunity() } }
    }

    /** Abre a verificação do Monochrome, troca a resposta por uma sessão e guarda. */
    fun activateSession() {
        if (isActivating) return
        isActivating = true
        scope.launch {
            try {
                val answer = MonochromeWebCheckImpl(context).run(
                    CommunityLosslessSource.MONOCHROME_CHALLENGE_URL,
                    CommunityLosslessSource.TURNSTILE_FIELD,
                )
                // Sem resposta: a pessoa fechou a verificação.
                if (answer.isNullOrBlank()) return@launch
                val client = SharedHttpClient.newBuilder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()
                val session = CommunityLosslessSource.exchangeMonochromeSession(client, answer)
                if (session == null) {
                    toast(R.string.monochrome_session_failed)
                    return@launch
                }
                context.dataStore.edit { prefs ->
                    prefs[MonochromeSessionTokenKey] = session.session
                    prefs[MonochromeSessionExpiresKey] = session.expiresSec
                    prefs.remove(CommunityUnreachableAtKey)
                    if (prefs[EnableCommunityLosslessKey] != true) prefs.enableCommunity()
                }
                toast(R.string.monochrome_activated)
            } finally {
                isActivating = false
            }
        }
    }

    fun testServers() {
        if (isTesting) return
        isTesting = true
        scope.launch {
            try {
                val prefs = context.dataStore.data.first()
                val results = CommunityBackendHealthChecker(SharedHttpClient.baseClient).checkAll(
                    customServerUrl = prefs[CommunityCustomServerUrlKey].orEmpty(),
                    monochromeSessionToken = prefs[MonochromeSessionTokenKey].orEmpty(),
                    monochromeSessionExpiresSec = prefs[MonochromeSessionExpiresKey] ?: 0L,
                    customServerApiKey = prefs[CommunityCustomServerApiKeyKey].orEmpty(),
                )
                testResults = results
                val noneAnswered = results.isNotEmpty() &&
                    results.all { it.status == CommunityBackendHealthChecker.Status.OFFLINE }
                context.dataStore.edit {
                    it[CommunityUnreachableAtKey] = if (noneAnswered) System.currentTimeMillis() else 0L
                }
            } finally {
                isTesting = false
            }
        }
    }

    /** A fonte só serve com o FLAC ligado, então ligar uma liga o outro. */
    private fun androidx.datastore.preferences.core.MutablePreferences.enableCommunity() {
        this[EnableCommunityLosslessKey] = true
        this[EnableLosslessKey] = true
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(context, messageRes, Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun rememberCommunityLosslessActions(): CommunityLosslessActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope) { CommunityLosslessActions(context, scope) }
}
