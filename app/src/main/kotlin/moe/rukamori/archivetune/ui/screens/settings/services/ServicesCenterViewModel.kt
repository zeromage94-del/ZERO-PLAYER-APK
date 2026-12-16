package moe.rukamori.archivetune.ui.screens.settings.services

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.AccountEmailKey
import moe.rukamori.archivetune.constants.AccountNameKey
import moe.rukamori.archivetune.constants.EnableQobuzKey
import moe.rukamori.archivetune.constants.InnerTubeCookieKey
import moe.rukamori.archivetune.constants.QobuzAppIdKey
import moe.rukamori.archivetune.constants.QobuzAppSecretKey
import moe.rukamori.archivetune.constants.QobuzUserAuthTokenKey
import moe.rukamori.archivetune.constants.SpotifyAccountNameKey
import moe.rukamori.archivetune.constants.SpotifySpDcKey
import moe.rukamori.archivetune.flaccore.qbdlx.QbdlxAccountInfo
import moe.rukamori.archivetune.flaccore.qbdlx.QbdlxApiClient
import moe.rukamori.archivetune.flaccore.qbdlx.QbdlxAuthException
import moe.rukamori.archivetune.flaccore.qbdlx.QobuzConnectionResult
import moe.rukamori.archivetune.flaccore.qbdlx.QobuzConnectionTester
import moe.rukamori.archivetune.utils.dataStore
import okhttp3.OkHttpClient
import javax.inject.Inject

/** Estado de cada serviço, lido das configurações salvas. Nenhum segredo sai daqui. */
data class ServicesSnapshot(
    val youtubeConnected: Boolean = false,
    val youtubeAccount: String? = null,
    val spotifyConnected: Boolean = false,
    val spotifyAccount: String? = null,
    val qobuzEnabled: Boolean = true,
    val qobuzHasAppId: Boolean = false,
    val qobuzHasAppSecret: Boolean = false,
    /** Quantos App Secrets foram colados (só a contagem; o conteúdo nunca sai daqui). */
    val qobuzSecretCount: Int = 0,
    val qobuzHasToken: Boolean = false,
) {
    val qobuzConfigured: Boolean get() = qobuzHasAppId && qobuzHasAppSecret && qobuzHasToken
}

sealed interface QobuzCheck {
    data object Idle : QobuzCheck
    data object Checking : QobuzCheck
    /** [signingOk]: null = não deu para testar; false = o Qobuz recusou a assinatura (App Secret). */
    data class Valid(val info: QbdlxAccountInfo, val signingOk: Boolean? = null) : QobuzCheck
    data object Rejected : QobuzCheck
    data class Failed(val reason: String) : QobuzCheck
}

@HiltViewModel
class ServicesCenterViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val qobuzApi: QbdlxApiClient,
    private val okHttpClient: OkHttpClient,
) : ViewModel() {
    private val store = context.dataStore

    val snapshot: StateFlow<ServicesSnapshot> =
        store.data.map { p ->
            ServicesSnapshot(
                youtubeConnected = !p[InnerTubeCookieKey].isNullOrBlank(),
                youtubeAccount = p[AccountEmailKey]?.takeIf { it.isNotBlank() } ?: p[AccountNameKey]?.takeIf { it.isNotBlank() },
                spotifyConnected = !p[SpotifySpDcKey].isNullOrBlank(),
                spotifyAccount = p[SpotifyAccountNameKey]?.takeIf { it.isNotBlank() },
                qobuzEnabled = p[EnableQobuzKey] ?: true,
                qobuzHasAppId = !p[QobuzAppIdKey].isNullOrBlank(),
                qobuzHasAppSecret = !p[QobuzAppSecretKey].isNullOrBlank(),
                qobuzSecretCount = moe.rukamori.archivetune.flaccore.qbdlx.QobuzSecrets.parse(p[QobuzAppSecretKey]).size,
                qobuzHasToken = !p[QobuzUserAuthTokenKey].isNullOrBlank(),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ServicesSnapshot())

    private val _qobuzCheck = MutableStateFlow<QobuzCheck>(QobuzCheck.Idle)
    val qobuzCheck: StateFlow<QobuzCheck> = _qobuzCheck.asStateFlow()

    /** Consulta o Qobuz com o token salvo (o primeiro, se houver mais de um) e mostra o que a conta permite. */
    fun validateQobuz() {
        if (_qobuzCheck.value == QobuzCheck.Checking) return
        _qobuzCheck.value = QobuzCheck.Checking
        viewModelScope.launch {
            val prefs = store.data.first()
            val raw = prefs[QobuzUserAuthTokenKey].orEmpty()
            val token = raw.split(",").firstOrNull()?.substringBefore(":")?.trim().orEmpty()
            _qobuzCheck.value = if (token.isEmpty()) {
                QobuzCheck.Rejected
            } else {
                try {
                    val info = qobuzApi.account(token)
                    val signingOk = try {
                        qobuzApi.checkSigning(token)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    QobuzCheck.Valid(info, signingOk)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: QbdlxAuthException) {
                    // O Qobuz vincula o token ao app_id de origem: se o app_id salvo não bater
                    // (ex.: open.qobuz.com vs play.qobuz.com), tenta recuperar automaticamente.
                    val fallback =
                        QobuzConnectionTester(okHttpClient).test(
                            appId = prefs[QobuzAppIdKey].orEmpty(),
                            appSecretRaw = prefs[QobuzAppSecretKey].orEmpty(),
                            userAuthToken = token,
                            tryWebCredentialsFallback = true,
                        )
                    if (fallback is QobuzConnectionResult.Connected) {
                        fallback.healedCredentials?.let { healed ->
                            store.edit { mutable ->
                                mutable[QobuzAppIdKey] = healed.appId
                                mutable[QobuzAppSecretKey] = healed.normalizedSecrets
                            }
                        }
                        QobuzCheck.Valid(fallback.account, fallback.signingValid)
                    } else {
                        QobuzCheck.Rejected
                    }
                } catch (e: Exception) {
                    QobuzCheck.Failed(e.message?.take(120) ?: e.javaClass.simpleName)
                }
            }
        }
    }
}
