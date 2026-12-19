// YumaPlayer (2026) | Original work by MuwMix / GPL-3.0 License

package re.muwmix.yuma.flaccore.qbdlx

/** Conecta a conta Qobuz por e-mail/senha sem tocar no token colado nas configurações. */
class QobuzAccountConnector(
    private val loginClient: QobuzLoginClient,
    private val credentialStore: QbdlxCredentialStore,
) {
    suspend fun connect(email: String, password: String): QobuzLoginResult {
        val result = loginClient.login(email, password)
        if (result is QobuzLoginResult.Success) {
            credentialStore.setUserCredential(
                token = result.token,
                appId = result.appId,
                appSecret = result.appSecret,
                email = result.email ?: email.trim().takeIf { it.isNotEmpty() },
            )
        }
        return result
    }

    suspend fun disconnect() {
        credentialStore.clearUserCredential()
    }

    suspend fun connectedEmail(): String? = credentialStore.connectedEmail()
}
