package moe.rukamori.archivetune.flaccore.qbdlx

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.flaccore.FlacConfig
import okhttp3.OkHttpClient

sealed interface QobuzConnectionResult {
    data object MissingCredentials : QobuzConnectionResult

    data class Connected(
        val account: QbdlxAccountInfo,
        val signingValid: Boolean,
    ) : QobuzConnectionResult

    data object InvalidToken : QobuzConnectionResult

    data class Error(val detail: String) : QobuzConnectionResult
}

/**
 * Testa em um clique se o trio `(appId, appSecret, userAuthToken)` conecta no Qobuz,
 * retorna o plano/qualidade da conta e confirma se o `app_secret` assina `getFileUrl`.
 */
class QobuzConnectionTester(
    private val client: OkHttpClient,
    internal var baseUrl: String = QbdlxApiClient.ORIGIN,
) {
    suspend fun test(
        appId: String,
        appSecretRaw: String,
        userAuthToken: String,
    ): QobuzConnectionResult =
        withContext(Dispatchers.IO) {
            val cleanAppId = appId.trim()
            val cleanSecrets = QobuzSecrets.parse(appSecretRaw)
            val cleanToken = userAuthToken.trim()
            if (cleanAppId.isEmpty() || cleanSecrets.isEmpty() || cleanToken.isEmpty()) {
                return@withContext QobuzConnectionResult.MissingCredentials
            }

            val config =
                object : FlacConfig {
                    override suspend fun qbdlxEnabled(): Boolean = true
                    override suspend fun qbdlxAppId(): String = cleanAppId
                    override suspend fun qbdlxAppSecret(): String = QobuzSecrets.normalize(appSecretRaw)
                    override suspend fun qbdlxTokenPool(): String = cleanToken
                    override suspend fun qobuzEnabled(): Boolean = true
                }

            var secretIndex = 0
            val signingResolver =
                object : QbdlxSigningResolver {
                    override suspend fun signingFor(token: String): QbdlxSigning =
                        QbdlxSigning(appId = cleanAppId, appSecret = cleanSecrets[secretIndex])

                    override suspend fun rotateSecretAfterRejection(appId: String, rejectedSecret: String): Boolean {
                        if (secretIndex + 1 < cleanSecrets.size) {
                            secretIndex++
                            return true
                        }
                        return false
                    }
                }

            val api =
                QbdlxApiClient(
                    config = config,
                    sharedClient = client,
                    signer = QbdlxSigner(),
                    signingResolver = signingResolver,
                ).apply {
                    this.baseUrl = this@QobuzConnectionTester.baseUrl
                }

            try {
                val account = api.account(cleanToken)
                val signingValid = runCatching { api.checkSigning(cleanToken) }.getOrDefault(false)
                QobuzConnectionResult.Connected(account = account, signingValid = signingValid)
            } catch (e: QbdlxAuthException) {
                QobuzConnectionResult.InvalidToken
            } catch (e: QbdlxApiException) {
                QobuzConnectionResult.Error("HTTP ${e.status}")
            } catch (e: Exception) {
                QobuzConnectionResult.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
}
