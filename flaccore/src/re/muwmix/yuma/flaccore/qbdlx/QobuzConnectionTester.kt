package re.muwmix.yuma.flaccore.qbdlx

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import re.muwmix.yuma.flaccore.FlacConfig
import okhttp3.OkHttpClient

sealed interface QobuzConnectionResult {
    data object MissingCredentials : QobuzConnectionResult

    data class Connected(
        val account: QbdlxAccountInfo,
        val signingValid: Boolean,
        /** Preenchido quando o teste recuperou automaticamente um par `(appId, appSecret)` web compatível com o token. */
        val healedCredentials: QobuzWebCreds? = null,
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
    private val webCredentialsClient: QobuzWebCredentialsClient = QobuzWebCredentialsClient(client),
) {
    suspend fun test(
        appId: String,
        appSecretRaw: String,
        userAuthToken: String,
        tryWebCredentialsFallback: Boolean = false,
    ): QobuzConnectionResult =
        withContext(Dispatchers.IO) {
            val cleanAppId = appId.trim()
            val cleanSecrets = QobuzSecrets.parse(appSecretRaw)
            val cleanToken = userAuthToken.trim()
            if (cleanToken.isEmpty()) {
                return@withContext QobuzConnectionResult.MissingCredentials
            }
            if (cleanAppId.isEmpty() || cleanSecrets.isEmpty()) {
                if (!tryWebCredentialsFallback) {
                    return@withContext QobuzConnectionResult.MissingCredentials
                }
                return@withContext tryFallbackCandidates(
                    excludedAppId = cleanAppId,
                    cleanToken = cleanToken,
                    onEmptyCandidates = QobuzConnectionResult.MissingCredentials,
                )
            }

            val primaryResult = testWithPair(cleanAppId, cleanSecrets, cleanToken)
            if (primaryResult == QobuzConnectionResult.InvalidToken && tryWebCredentialsFallback) {
                return@withContext tryFallbackCandidates(
                    excludedAppId = cleanAppId,
                    cleanToken = cleanToken,
                    onEmptyCandidates = QobuzConnectionResult.InvalidToken,
                )
            }
            primaryResult
        }

    private suspend fun tryFallbackCandidates(
        excludedAppId: String,
        cleanToken: String,
        onEmptyCandidates: QobuzConnectionResult,
    ): QobuzConnectionResult {
        val candidates = webCredentialsClient.fetchCandidates().filter { it.appId != excludedAppId }
        if (candidates.isEmpty()) return onEmptyCandidates
        for (candidate in candidates) {
            val res = testWithPair(candidate.appId, candidate.appSecrets, cleanToken)
            if (res is QobuzConnectionResult.Connected) {
                return res.copy(healedCredentials = candidate)
            }
        }
        return QobuzConnectionResult.InvalidToken
    }

    private suspend fun testWithPair(
        cleanAppId: String,
        cleanSecrets: List<String>,
        cleanToken: String,
    ): QobuzConnectionResult {
        val normalizedSecrets = cleanSecrets.joinToString(",")
        val config =
            object : FlacConfig {
                override suspend fun qbdlxEnabled(): Boolean = true
                override suspend fun qbdlxAppId(): String = cleanAppId
                override suspend fun qbdlxAppSecret(): String = normalizedSecrets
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

        return try {
            val account = api.account(cleanToken)
            val signingValid =
                try {
                    api.checkSigning(cleanToken)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            QobuzConnectionResult.Connected(account = account, signingValid = signingValid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: QbdlxAuthException) {
            QobuzConnectionResult.InvalidToken
        } catch (e: QbdlxApiException) {
            QobuzConnectionResult.Error("HTTP ${e.status}")
        } catch (e: Exception) {
            QobuzConnectionResult.Error(e.message ?: e::class.simpleName.orEmpty())
        }
    }
}
