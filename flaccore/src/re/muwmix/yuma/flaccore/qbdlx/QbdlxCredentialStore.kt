package re.muwmix.yuma.flaccore.qbdlx

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import re.muwmix.yuma.flaccore.FlacConfig
import re.muwmix.yuma.flaccore.FlacKvStore
import re.muwmix.yuma.flaccore.FlacLogger

/** A parsed pool member: token, ISO-2 country, and the app_id it must be signed under. */
private data class PoolEntry(val token: String, val country: String, val appId: String)

/**
 * Conta Qobuz conectada por e-mail/senha: o token vem com o App ID do player web em que foi gerado
 * e os App Secrets candidatos desse player (só um combina; ver [QbdlxCredentialStore.rotateSecretAfterRejection]).
 */
data class QbdlxLoginCredential(
    val token: String,
    val appId: String,
    val appSecrets: List<String>,
)

/**
 * Manages the qbdlx Qobuz token pool: a bundled set of `user_auth_token:country`
 * pairs plus an optional user-pasted token that takes priority.
 *
 * Responsibilities:
 *  - [activeToken]: the token to use now — sticky, not round-robin. Priority:
 *    pasted (if live) > pinned pool token (if live and still a pool member) >
 *    the sticky primary (if still live) > else the first live token in canonical
 *    order, which becomes the new sticky primary. One token carries load until it
 *    dies, then we advance. Null when nothing is live.
 *  - [tokensForRegion]: ordered live tokens for a region-locked retry,
 *    country-matched first, bounded at [MAX_REGION_TRIES] so one locked track
 *    can't fan out across every account.
 *  - [markDead]/[recordAlive]: persist a token as dead (auth-failed) / clear it,
 *    so a cold start doesn't re-probe dead tokens.
 *  - [allDead]: true when there's no usable token (none configured, or all
 *    currently dead) — drives the Settings "paste a token" surface and gates
 *    the source off.
 *
 * Also the signing authority ([QbdlxSigningResolver]): each pool token is tagged
 * with the app_id it was minted under, and [signingFor] hands the client the right
 * (app_id, app_secret) so a token is never signed with a mismatched secret (which
 * silently downgrades it to a 30-second preview).
 */
class QbdlxCredentialStore(
    private val config: FlacConfig,
    private val kvStore: FlacKvStore,
    private val poolProvider: QbdlxPoolProvider,
) : QbdlxSigningResolver {
    private val pastedTokenKey = "pasted_token"
    private val pinnedTokenKey = "pinned_token"

    // Conta conectada por e-mail/senha. Fica separada do token colado, que continua com prioridade.
    private val loginTokenKey = "login_token"
    private val loginAppIdKey = "login_app_id"
    private val loginAppSecretKey = "login_app_secret"
    private val loginEmailKey = "login_email"
    private val loginSecretIndexKey = "login_secret_index"

    /** Índice do App Secret da conta conectada que o Qobuz aceitou (-1 = ainda não lido). */
    @Volatile
    private var loginSecretIndex = -1
    private var loginRotationStartIndex = -1

    // ── Signing credentials (app_id → app_secret) ───────────────────────────
    internal var primaryAppId: String = ""
    internal var primaryAppSecret: String = ""
    internal var appSecretsRaw: String = ""

    // O campo App Secret aceita vários secrets separados por vírgula (como o qobuz-dl guarda):
    // o player web do Qobuz traz alguns e só um combina com o App ID. Usa-se o primeiro e, se o
    // Qobuz recusar a assinatura, passa-se ao próximo ([rotateSecretAfterRejection]).
    // Índice (não o secret) do App Secret que funcionou, lembrado entre reinícios do app.
    @Volatile
    private var secretIndex = 0
    @Volatile
    private var secretIndexLoaded = false
    private val secretRotationLock = Mutex()

    /** Índice do primeiro secret recusado na rotação atual (-1 = nenhuma rotação em andamento). */
    private var rotationStartIndex = -1
    private val secretIndexKey = "qobuz_secret_index"

    internal suspend fun primarySecretCandidates(): List<String> =
        QobuzSecrets.parse(config.qbdlxAppSecret())

    // Relido a cada uso: o usuário pode trocar App ID/Secret nas configurações sem reiniciar o app.
    // Deve ser chamado sob [secretRotationLock].
    private suspend fun ensureConfigLoadedLocked() {
        primaryAppId = config.qbdlxAppId()
        if (!secretIndexLoaded) {
            secretIndex = kvStore.get(secretIndexKey)?.toIntOrNull() ?: 0
            secretIndexLoaded = true
        }
        val candidates = primarySecretCandidates()
        if (secretIndex !in candidates.indices) secretIndex = 0
        primaryAppSecret = candidates.getOrElse(secretIndex) { "" }
    }

    /**
     * Vários downloads rodam juntos: todos podem ser recusados pelo mesmo secret ao mesmo tempo.
     * Só um avança o índice; os outros veem que o secret recusado já foi descartado e apenas
     * tentam de novo com o atual (antes desistiam, e 16 de 50 downloads de uma playlist falharam).
     */
    override suspend fun rotateSecretAfterRejection(appId: String, rejectedSecret: String): Boolean =
        secretRotationLock.withLock {
            ensureConfigLoadedLocked()
            val login = loginCredential()
            if (login != null && appId == login.appId && rejectedSecret in login.appSecrets &&
                (appId != primaryAppId || rejectedSecret !in primarySecretCandidates())
            ) {
                return@withLock rotateLoginSecretLocked(login, rejectedSecret)
            }
            if (appId != primaryAppId) return@withLock false
            val candidates = primarySecretCandidates()
            val rejectedIndex = candidates.indexOf(rejectedSecret)
            when {
                rejectedIndex < 0 -> true // o usuário trocou os secrets: tenta com o atual
                secretIndex != rejectedIndex -> true // outro pedido já trocou de secret
                // O índice salvo pode ser de uma lista antiga e apontar para o último secret: a rotação
                // volta ao primeiro e só para quando der a volta completa desde a primeira recusa.
                (rejectedIndex + 1) % candidates.size == (rotationStartIndex.takeIf { it >= 0 } ?: rejectedIndex) -> {
                    rotationStartIndex = -1
                    false // nenhum secret combina com o App ID
                }
                else -> {
                    if (rotationStartIndex < 0) rotationStartIndex = rejectedIndex
                    secretIndex = (rejectedIndex + 1) % candidates.size
                    primaryAppSecret = candidates[secretIndex]
                    kvStore.put(secretIndexKey, secretIndex.toString())
                    true
                }
            }
        }

    /**
     * app_id → app_secret for every credential pair we can sign with. The primary
     * pair is always present (so a token with no explicit app_id, or one whose
     * app_id we don't have a secret for, still signs under the primary). Cheap to
     * rebuild each call — the map is a handful of entries.
     */
    private suspend fun appSecretMapLocked(): Map<String, String> {
        ensureConfigLoadedLocked()
        val map = LinkedHashMap<String, String>()
        map[primaryAppId] = primaryAppSecret
        appSecretsRaw.split(",").forEach { pair ->
            val i = pair.indexOf(':')
            if (i > 0) {
                val appId = pair.take(i).trim()
                val secret = pair.substring(i + 1).trim()
                if (appId.isNotEmpty() && secret.isNotEmpty()) map[appId] = secret
            }
        }
        return map
    }

    /**
     * The (app_id, app_secret) to sign [token]'s requests with:
     *  1. a pool token signs with the app_id it's tagged with → that app_id's
     *     secret (or the primary secret if we don't have that app_id's);
     *  2. anything unknown falls back to the primary pair.
     */
    override suspend fun signingFor(token: String): QbdlxSigning =
        secretRotationLock.withLock {
            ensureConfigLoadedLocked()
            loginCredential()?.let { cred ->
                if (cred.token == token) {
                    val idx = currentLoginSecretIndexLocked(cred)
                    return@withLock QbdlxSigning(cred.appId, cred.appSecrets[idx])
                }
            }
            val appId = poolLocked().firstOrNull { it.token == token }?.appId ?: primaryAppId
            // Use the tag's app_id only if we actually have its secret; otherwise fall
            // back to the full primary PAIR (never a tagged-app_id / primary-secret mix,
            // which is exactly the mismatch that yields previews).
            val secret = appSecretMapLocked()[appId] ?: return@withLock QbdlxSigning(primaryAppId, primaryAppSecret)
            QbdlxSigning(appId, secret)
        }

    private var overriddenPoolRaw: String? = null
    /**
     * Test seam: the raw `token:country,token:country` pool. Defaults to the
     * decrypted BuildConfig blob (via [QbdlxPoolProvider]); tests override it.
     * Dynamic: each [pool] call reads fresh from [poolProvider] unless overridden.
     */
    internal var poolRaw: String?
        get() = overriddenPoolRaw
        set(value) { overriddenPoolRaw = value }

    internal suspend fun resolvePoolRaw(): String = overriddenPoolRaw ?: poolProvider.rawPool()

    /** Injectable clock (epoch ms) for the dead-token cooldown; overridable in tests. */
    internal var clock: () -> Long = { System.currentTimeMillis() }

    /**
     * Token → epoch-ms until which it is considered dead. IN-MEMORY and
     * TIME-BOXED (circuit-breaker style), deliberately NOT persisted: a single
     * transient auth failure (a cold-start network blip, or a 401 from the same
     * shared token being used concurrently across apps/the website) must NOT
     * permanently disable a token. It's skipped for [DEAD_COOLDOWN_MS] then
     * auto-retried; a genuinely-dead token just re-marks. A process restart also
     * clears it. This replaces an earlier persisted, permanent dead-set that
     * left the whole pool stuck on one transient 401 ("token expired" forever).
     */
    private val deadUntil = ConcurrentHashMap<String, Long>()

    /**
     * Token → epoch-ms of its last auth failure. Drives selection order: a token we
     * have never probed sorts ahead of one we know failed, and among failed ones the
     * oldest failure goes first, so successive resolves work DOWN the pool.
     *
     * Selection used to be canonical order alone, which meant every resolve re-probed
     * the same head of the list: QbdlxQobuzSource only tries a bounded number of
     * tokens per resolve, and [DEAD_COOLDOWN_MS] expires between tracks, so anything
     * past that first handful was unreachable and a live token further down was never
     * found (device-verified 2026-08-15 against a 17-token pool).
     */
    private val lastFailedAt = ConcurrentHashMap<String, Long>()

    /**
     * Sticky primary: the token we keep using until it dies (replaces round-robin).
     * @Volatile for visibility only — two concurrent resolves both picking a live
     * token is benign (last write wins, no corruption). Nulled on markDead of the
     * primary so the next call advances. In-memory (per process).
     */
    @Volatile
    private var activePrimary: String? = null

    /**
     * Parsed pool. Each entry is `token:country[:appId]`:
     *  - `token`            → primary app_id, no country
     *  - `token:country`    → primary app_id (the legacy/bundled shape)
     *  - `token:country:appId` → tagged app_id (the remote pool, which spans
     *    more than one app_id — the tag is what lets us sign each token correctly
     *    instead of dropping the ones we couldn't sign).
     * Countries are ISO-2 and app_ids are 9-digit, so the tail is unambiguous;
     * the token (never containing ':') is whatever is left in front.
     */
    private suspend fun pool(): List<PoolEntry> = secretRotationLock.withLock { poolLocked() }

    private suspend fun poolLocked(): List<PoolEntry> {
        ensureConfigLoadedLocked()
        return resolvePoolRaw().split(",")
            .mapNotNull { entry ->
                val e = entry.trim().ifEmpty { return@mapNotNull null }
                val parts = e.split(":")
                when (parts.size) {
                    1 -> PoolEntry(parts[0], "", primaryAppId)
                    2 -> PoolEntry(parts[0], parts[1], primaryAppId)
                    else -> PoolEntry(
                        token = parts.dropLast(2).joinToString(":"),
                        country = parts[parts.size - 2],
                        appId = parts.last(),
                    )
                }
            }
    }

    /** True when [token] is within its dead cooldown. Cleans up expired entries. */
    private fun isDead(token: String): Boolean {
        val until = deadUntil[token] ?: return false
        if (clock() < until) return true
        deadUntil.remove(token) // cooldown elapsed — give it another chance
        return false
    }

    private suspend fun pastedToken(): String? =
        kvStore.get(pastedTokenKey)?.takeIf { it.isNotBlank() }

    /** The picker-pinned pool token, or null for Auto. */
    suspend fun pinnedToken(): String? =
        kvStore.get(pinnedTokenKey)?.takeIf { it.isNotBlank() }

    /** Pin a pool token for the Settings picker, or clear (null) for Auto. */
    suspend fun setPinnedToken(token: String?) {
        val t = token?.trim()
        if (t.isNullOrEmpty()) kvStore.put(pinnedTokenKey, null) else kvStore.put(pinnedTokenKey, t)
    }

    /**
     * The token to use now (sticky, not round-robin):
     *   1. pasted token if live (the user's own / monthly-refresh path — wins);
     *   2. pinned pool token if live AND still a member of the current pool
     *      (a pin to a since-removed token is ignored → falls through to auto);
     *   3. the sticky [activePrimary] if still live;
     *   4. else the first live token in canonical order → pinned as the new primary.
     * Null when nothing is live.
     */
    suspend fun activeToken(): String? {
        pastedToken()?.let { if (!isDead(it)) return it }
        pinnedToken()?.let { p ->
            if (!isDead(p) && pool().any { it.token == p }) return p
        }
        activePrimary?.let { if (!isDead(it)) return it }
        // Never-probed tokens first (no [lastFailedAt] entry → 0), then oldest failure
        // first, with the historical canonical order as the tiebreak so a healthy pool
        // still picks the same token on every device.
        val next = pool().map { it.token }
            .filter { !isDead(it) }
            .sortedWith(compareBy({ lastFailedAt[it] ?: 0L }, { it.hashCode() }, { it }))
            .firstOrNull()
            // Sem token colado vivo, usa a conta conectada por e-mail.
            ?: return loginCredential()?.token?.takeIf { !isDead(it) }
        activePrimary = next
        return next
    }

    /**
     * Live tokens to try for a region-locked track: country-matched first, then
     * the rest, capped at [MAX_REGION_TRIES].
     */
    suspend fun tokensForRegion(country: String?): List<String> {
        val live = pool().filter { !isDead(it.token) }
        val sorted = if (country.isNullOrBlank()) {
            live
        } else {
            live.sortedByDescending { it.country.equals(country, ignoreCase = true) }
        }
        val login = loginCredential()?.token?.takeIf { !isDead(it) }
        return (sorted.map { it.token } + listOfNotNull(login)).distinct().take(MAX_REGION_TRIES)
    }

    /** Mark [token] dead for the cooldown window (auth failure). Auto-retried after. */
    fun markDead(token: String) {
        val now = clock()
        deadUntil[token] = now + DEAD_COOLDOWN_MS
        lastFailedAt[token] = now
        if (token == activePrimary) activePrimary = null
    }

    /** Clear a token's dead flag (a successful call, or a fresh paste). */
    fun recordAlive(token: String) {
        deadUntil.remove(token)
        lastFailedAt.remove(token)
    }

    /**
     * Set (or clear, with null) the user-pasted token. Clears any dead flag on
     * the pasted value so pasting a token (the "expired — paste a fresh one"
     * recovery) always gives it a clean chance, even if that same string was
     * previously marked dead.
     */
    suspend fun setPastedToken(token: String?) {
        val t = token?.trim()
        if (!t.isNullOrEmpty()) recordAlive(t)
        if (t.isNullOrEmpty()) kvStore.put(pastedTokenKey, null) else kvStore.put(pastedTokenKey, t)
    }

    /**
     * True when there is NO usable token: none configured at all (no bundled
     * pool, no paste), or every configured one is currently dead. Drives the
     * Settings "paste a token" badge AND gates the source off entirely via
     * isEnabled/isEnabledForStreaming. A tokenless build MUST surface the paste
     * prompt and drop out of the chain.
     */
    suspend fun allDead(): Boolean {
        val pasted = pastedToken()
        val poolTokens = pool().map { it.token }
        val login = loginCredential()
        if (login != null && !isDead(login.token)) return false
        if (poolTokens.isEmpty() && pasted == null && login == null) return true // no credentials at all
        pasted?.let { if (!isDead(it)) return false }
        return poolTokens.all { isDead(it) }
    }

    /** true quando há credencial configurada, mas todas falharam na autenticação (sessão vencida). */
    suspend fun hasOnlyDeadCredentials(): Boolean {
        val configured = pool().map { it.token } + listOfNotNull(pastedToken(), loginCredential()?.token)
        return configured.isNotEmpty() && configured.all(::isDead)
    }

    /** Test-only: wipe persisted pasted/login state + in-memory dead flags. */
    internal suspend fun clearPersistedForTest() {
        deadUntil.clear()
        kvStore.put(pastedTokenKey, null)
        kvStore.put(pinnedTokenKey, null)
        clearUserCredential()
    }

    // ── Conta conectada por e-mail/senha ────────────────────────────────────

    suspend fun loginCredential(): QbdlxLoginCredential? {
        val token = kvStore.get(loginTokenKey)?.takeIf { it.isNotBlank() } ?: return null
        val appId = kvStore.get(loginAppIdKey)?.takeIf { it.isNotBlank() } ?: return null
        val secrets = QobuzSecrets.parse(kvStore.get(loginAppSecretKey).orEmpty())
        if (secrets.isEmpty()) return null
        return QbdlxLoginCredential(token = token, appId = appId, appSecrets = secrets)
    }

    suspend fun connectedEmail(): String? =
        kvStore.get(loginEmailKey)?.takeIf { it.isNotBlank() }

    /** Guarda a conta conectada. [appSecret] aceita vários secrets separados por vírgula. */
    suspend fun setUserCredential(
        token: String,
        appId: String,
        appSecret: String,
        email: String? = null,
    ) = secretRotationLock.withLock {
        val t = token.trim()
        val id = appId.trim()
        val secrets = QobuzSecrets.normalize(appSecret)
        if (t.isEmpty() || id.isEmpty() || secrets.isEmpty()) return@withLock
        recordAlive(t)
        kvStore.put(loginTokenKey, t)
        kvStore.put(loginAppIdKey, id)
        kvStore.put(loginAppSecretKey, secrets)
        kvStore.put(loginEmailKey, email?.trim()?.takeIf { it.isNotEmpty() })
        kvStore.put(loginSecretIndexKey, null)
        loginSecretIndex = 0
        loginRotationStartIndex = -1
    }

    /** Desconecta a conta de e-mail. O token colado nas configurações não é tocado. */
    suspend fun clearUserCredential() = secretRotationLock.withLock {
        val oldToken = kvStore.get(loginTokenKey)?.takeIf { it.isNotBlank() }
        if (oldToken != null) {
            deadUntil.remove(oldToken)
            lastFailedAt.remove(oldToken)
            if (activePrimary == oldToken) activePrimary = null
        }
        kvStore.put(loginTokenKey, null)
        kvStore.put(loginAppIdKey, null)
        kvStore.put(loginAppSecretKey, null)
        kvStore.put(loginEmailKey, null)
        kvStore.put(loginSecretIndexKey, null)
        loginSecretIndex = -1
        loginRotationStartIndex = -1
    }

    private suspend fun currentLoginSecretIndexLocked(cred: QbdlxLoginCredential): Int {
        var idx = loginSecretIndex
        if (idx < 0) idx = kvStore.get(loginSecretIndexKey)?.toIntOrNull() ?: 0
        if (idx !in cred.appSecrets.indices) idx = 0
        loginSecretIndex = idx
        return idx
    }

    /** Mesma rotação de [rotateSecretAfterRejection], para os secrets da conta conectada. */
    private suspend fun rotateLoginSecretLocked(cred: QbdlxLoginCredential, rejectedSecret: String): Boolean {
        val current = currentLoginSecretIndexLocked(cred)
        val rejectedIndex = cred.appSecrets.indexOf(rejectedSecret)
        val size = cred.appSecrets.size
        return when {
            current != rejectedIndex -> true
            (rejectedIndex + 1) % size == (loginRotationStartIndex.takeIf { it >= 0 } ?: rejectedIndex) -> {
                loginRotationStartIndex = -1
                false
            }
            else -> {
                if (loginRotationStartIndex < 0) loginRotationStartIndex = rejectedIndex
                loginSecretIndex = (rejectedIndex + 1) % size
                kvStore.put(loginSecretIndexKey, loginSecretIndex.toString())
                true
            }
        }
    }

    companion object {
        private const val TAG = "QbdlxPool"

        const val MAX_REGION_TRIES = 3

        // Dead-token cooldown before a token is retried (circuit-breaker style).
        // 60s, deliberately SHORT: a dead token blacks out BOTH download and
        // streaming (isEnabled + isEnabledForStreaming gate on allDead), so a
        // TRANSIENT failure (a preview/522/timeout on the shared account under
        // the download burst) that trips a mark-dead must not kill qbdlx for
        // long. 60s recovers fast; a genuinely-dead token just re-marks, costing
        // one doomed attempt per minute (negligible). Was 10min — far too long a
        // total blackout for a transient ("completely dead" until it aged out).
        const val DEAD_COOLDOWN_MS = 60_000L
    }
}
