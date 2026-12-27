/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.library

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SpotifyAccessTokenExpiresAtKey
import re.muwmix.yuma.constants.SpotifyAccessTokenKey
import re.muwmix.yuma.constants.SpotifyAccountAvatarUrlKey
import re.muwmix.yuma.constants.SpotifyAccountNameKey
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.constants.SpotifySpKeyKey
import re.muwmix.yuma.constants.UseSpotifyHomeKey
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyAccountSession
import re.muwmix.yuma.spotify.SpotifyAuth
import re.muwmix.yuma.spotify.SpotifyProfileCache
import re.muwmix.yuma.utils.clearWebAuthSession
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject
import javax.inject.Singleton

/** Removes the Spotify session; without one the Spotify home has nothing to show, so it is turned off too. */
internal fun MutablePreferences.clearSpotifySession() {
    remove(SpotifySpDcKey)
    remove(SpotifySpKeyKey)
    remove(SpotifyAccessTokenKey)
    remove(SpotifyAccessTokenExpiresAtKey)
    remove(SpotifyAccountNameKey)
    remove(SpotifyAccountAvatarUrlKey)
    this[UseSpotifyHomeKey] = false
}

/** Spotify refused the session, as opposed to not being reachable. */
internal fun Throwable.isSpotifySessionRejected(): Boolean = (this as? Spotify.SpotifyException)?.statusCode == 401

@Singleton
class SpotifySessionRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val profileCache: SpotifyProfileCache,
    ) {
        private val tokenMutex = Mutex()
        private val profileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val isProfileRequested = AtomicBoolean(false)

        suspend fun restoreSession(): SpotifyAccountSession =
            withContext(Dispatchers.IO) {
                val prefs = context.dataStore.data.first()
                val token = prefs[SpotifyAccessTokenKey].orEmpty()
                val expiresAt = prefs[SpotifyAccessTokenExpiresAtKey] ?: 0L

                if (token.isNotBlank() && expiresAt > System.currentTimeMillis() + TOKEN_EXPIRY_GRACE_MS) {
                    Spotify.accessToken = token
                    if (prefs[SpotifyAccountNameKey].isNullOrBlank()) {
                        refreshProfile()
                    } else if (isProfileRequested.compareAndSet(false, true)) {
                        // Nome e foto já salvos: a conferência deles não segura o que a tela veio buscar.
                        profileScope.launch { refreshProfile() }
                    }
                    val updated = context.dataStore.data.first()
                    return@withContext SpotifyAccountSession(
                        isAuthenticated = true,
                        accountName = updated[SpotifyAccountNameKey].orEmpty(),
                        accountAvatarUrl = updated[SpotifyAccountAvatarUrlKey],
                    )
                }

                val spDc = prefs[SpotifySpDcKey].orEmpty()
                if (spDc.isBlank()) return@withContext SpotifyAccountSession(isExpired = true)

                refreshAccessToken(spDc = spDc, spKey = prefs[SpotifySpKeyKey].orEmpty())
                    .fold(
                        onSuccess = {
                            val refreshed = context.dataStore.data.first()
                            SpotifyAccountSession(
                                isAuthenticated = true,
                                accountName = refreshed[SpotifyAccountNameKey].orEmpty(),
                                accountAvatarUrl = refreshed[SpotifyAccountAvatarUrlKey],
                            )
                        },
                        onFailure = {
                            if (it is CancellationException) throw it
                            reportException(it)
                            SpotifyAccountSession(isExpired = it.isSpotifySessionRejected())
                        },
                    )
            }

        suspend fun connectWithCookies(
            spDc: String,
            spKey: String,
        ): SpotifyAccountSession =
            withContext(Dispatchers.IO) {
                profileCache.clearCache()
                context.dataStore.edit { prefs ->
                    prefs[SpotifySpDcKey] = spDc
                    if (spKey.isNotBlank()) {
                        prefs[SpotifySpKeyKey] = spKey
                    } else {
                        prefs.remove(SpotifySpKeyKey)
                    }
                }
                refreshAccessToken(spDc = spDc, spKey = spKey).getOrThrow()
                val prefs = context.dataStore.data.first()
                SpotifyAccountSession(
                    isAuthenticated = true,
                    accountName = prefs[SpotifyAccountNameKey].orEmpty(),
                    accountAvatarUrl = prefs[SpotifyAccountAvatarUrlKey],
                )
            }

        suspend fun logout() {
            withContext(Dispatchers.IO) {
                profileCache.clearCache()
                context.dataStore.edit { prefs -> prefs.clearSpotifySession() }
                Spotify.accessToken = null
                runCatching { clearWebAuthSession(context) }
                    .onFailure(::reportException)
            }
        }

        /** The session is no longer accepted by Spotify: forgets it and goes back to the default home. */
        suspend fun expireSession() {
            withContext(Dispatchers.IO) {
                profileCache.clearCache()
                context.dataStore.edit { prefs -> prefs.clearSpotifySession() }
                Spotify.accessToken = null
            }
        }

        internal suspend fun ensureAuthenticated() {
            val prefs = context.dataStore.data.first()
            val token = prefs[SpotifyAccessTokenKey].orEmpty()
            val expiresAt = prefs[SpotifyAccessTokenExpiresAtKey] ?: 0L
            if (token.isNotBlank() && expiresAt > System.currentTimeMillis() + TOKEN_EXPIRY_GRACE_MS) {
                Spotify.accessToken = token
                return
            }

            val spDc = prefs[SpotifySpDcKey].orEmpty()
            if (spDc.isBlank()) {
                throw IllegalStateException(context.getString(R.string.spotify_not_connected))
            }
            refreshAccessToken(spDc = spDc, spKey = prefs[SpotifySpKeyKey].orEmpty()).getOrThrow()
        }

        internal suspend fun refreshAccessToken(
            spDc: String,
            spKey: String,
        ): Result<Unit> =
            tokenMutex.withLock {
                SpotifyAuth
                    .fetchAccessToken(spDc = spDc, spKey = spKey)
                    .mapCatching { token ->
                        Spotify.accessToken = token.accessToken
                        context.dataStore.edit { prefs ->
                            prefs[SpotifyAccessTokenKey] = token.accessToken
                            prefs[SpotifyAccessTokenExpiresAtKey] = token.accessTokenExpirationTimestampMs
                        }
                        refreshProfile()
                    }
            }

        internal suspend fun refreshProfile() {
            Spotify
                .me()
                .onSuccess { user ->
                    context.dataStore.edit { prefs ->
                        prefs[SpotifyAccountNameKey] = user.displayName.orEmpty()
                        val bestAvatarUrl = user.images
                            .maxByOrNull { (it.width ?: 0) * (it.height ?: 0) }
                            ?.url
                            ?: user.images.firstOrNull()?.url
                        bestAvatarUrl
                            ?.let { prefs[SpotifyAccountAvatarUrlKey] = it }
                            ?: prefs.remove(SpotifyAccountAvatarUrlKey)
                    }
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                }
        }

        internal suspend fun <T> spotifyCallWithTokenRetry(block: suspend () -> T): T =
            runCatching { block() }
                .getOrElse { error ->
                    if (!error.isSpotifySessionRejected()) throw error
                    val prefs = context.dataStore.data.first()
                    val spDc = prefs[SpotifySpDcKey].orEmpty()
                    if (spDc.isBlank()) throw error
                    refreshAccessToken(spDc = spDc, spKey = prefs[SpotifySpKeyKey].orEmpty()).getOrThrow()
                    block()
                }

        companion object {
            private const val TOKEN_EXPIRY_GRACE_MS = 60_000L
        }
    }
