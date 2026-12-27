/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.constants.SpotifyAccessTokenExpiresAtKey
import re.muwmix.yuma.constants.SpotifyAccessTokenKey
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.constants.UseSpotifyHomeKey
import re.muwmix.yuma.network.NetworkMonitor
import re.muwmix.yuma.spotify.library.SpotifySessionRepository
import re.muwmix.yuma.spotify.library.clearSpotifySession
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.utils.PreferenceStore
import re.muwmix.yuma.utils.clearWebAuthSession
import re.muwmix.yuma.utils.dataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** Without a valid Spotify session the app has to show the default home. */
@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyHomeFallbackTest {
    private val context = mockk<Context>(relaxed = true)
    private val profileCache = mockk<SpotifyProfileCache>(relaxed = true)
    private val store = InMemoryPreferences()
    private lateinit var repository: SpotifyLibraryRepository
    private var viewModel: SpotifyHomeViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkStatic("re.muwmix.yuma.utils.DataStoreKt", "re.muwmix.yuma.utils.WebAuthSessionCleanerKt")
        mockkObject(SpotifyAuth, Spotify)
        every { context.dataStore } returns store
        coEvery { clearWebAuthSession(any()) } returns Unit
        coEvery { profileCache.restore() } returns SpotifyProfileCachedData()
        coEvery { Spotify.me() } returns Result.failure(IOException("not needed"))
        repository = SpotifyLibraryRepository(context, profileCache)
    }

    @After
    fun tearDown() {
        // Its load must be over before the main dispatcher is gone.
        runBlocking { viewModel?.viewModelScope?.coroutineContext?.job?.cancelAndJoin() }
        Dispatchers.resetMain()
        // With the same token, the page one test loaded would answer for the next one.
        Spotify.accessToken = null
        unmockkAll()
    }

    private suspend fun signedIn(tokenValid: Boolean) {
        store.edit {
            it[UseSpotifyHomeKey] = true
            it[SpotifySpDcKey] = "cookie"
            it[SpotifyAccessTokenKey] = "token"
            it[SpotifyAccessTokenExpiresAtKey] = if (tokenValid) Long.MAX_VALUE else 0L
        }
    }

    private fun everyCallFailsWith(error: Exception) {
        coEvery { Spotify.recentlyPlayed(any()) } returns Result.failure(error)
        coEvery { Spotify.topTracks(any(), any(), any()) } returns Result.failure(error)
        coEvery { Spotify.newReleases(any(), any()) } returns Result.failure(error)
        coEvery { Spotify.home(any(), any()) } returns Result.failure(error)
        coEvery { Spotify.topArtists(any(), any(), any()) } returns Result.failure(error)
    }

    private val rejected = Spotify.SpotifyException(401, "expired")

    private suspend fun openHome() = openHomeUntil { it is SpotifyHomeScreenState.Error } as SpotifyHomeScreenState.Error

    private suspend fun openHomeUntil(isExpected: (SpotifyHomeScreenState) -> Boolean): SpotifyHomeScreenState {
        val fromListening =
            mockk<SpotifyFromListening> {
                coEvery { saved() } returns emptyList()
                coEvery { refresh() } returns null
            }
        val networkMonitor = mockk<NetworkMonitor>(relaxed = true) { every { isOnline } returns flowOf(true) }
        val viewModel = SpotifyHomeViewModel(repository, profileCache, networkMonitor, fromListening).also { this.viewModel = it }
        return withTimeout(5_000) { viewModel.screenState.first(isExpected) }
    }

    private suspend fun awaitDefaultHome() =
        withTimeout(5_000) { store.data.first { it[UseSpotifyHomeKey] == false } }

    private fun assertSessionKept(prefs: Preferences) {
        assertEquals(true, prefs[UseSpotifyHomeKey])
        assertEquals("cookie", prefs[SpotifySpDcKey])
    }

    @Test
    fun logoutGoesBackToTheDefaultHome() = runBlocking {
        signedIn(tokenValid = true)

        SpotifySessionRepository(context, profileCache).logout()

        val prefs = store.data.first()
        assertEquals(false, prefs[UseSpotifyHomeKey])
        assertNull(prefs[SpotifySpDcKey])
        assertNull(prefs[SpotifyAccessTokenKey])
    }

    @Test
    fun expiredCookieFallsBackToTheDefaultHome() = runBlocking {
        signedIn(tokenValid = false)
        coEvery { SpotifyAuth.fetchAccessToken(any(), any()) } returns Result.failure(rejected)

        assertTrue(openHome().notAuthenticated)
        assertNull(awaitDefaultHome()[SpotifySpDcKey])
    }

    @Test
    fun apiThatKeepsAnswering401FallsBackToTheDefaultHome() = runBlocking {
        signedIn(tokenValid = true)
        everyCallFailsWith(rejected)
        coEvery { SpotifyAuth.fetchAccessToken(any(), any()) } returns Result.failure(rejected)

        assertTrue(openHome().notAuthenticated)
        assertNull(awaitDefaultHome()[SpotifySpDcKey])
        // The access token alone may have expired: it is renewed before giving up on the session.
        coVerify(exactly = 1) { SpotifyAuth.fetchAccessToken(any(), any()) }
    }

    /** Being offline says nothing about the session: it must not sign the user out. */
    @Test
    fun noNetworkKeepsTheSession() = runBlocking {
        signedIn(tokenValid = false)
        coEvery { SpotifyAuth.fetchAccessToken(any(), any()) } returns Result.failure(IOException("offline"))

        assertFalse(openHome().notAuthenticated)
        assertSessionKept(store.data.first())
    }

    /** A page missing its main feed may open the app, but must not count as an up-to-date one. */
    @Test
    fun aPageWithoutTheMainFeedIsRequestedAgainNextTime() = runBlocking {
        signedIn(tokenValid = true)
        everyCallFailsWith(IOException("timeout"))
        val artists = SpotifyPaging(items = listOf(SpotifyArtist(id = "a", name = "A")), total = 1)
        coEvery { Spotify.topArtists(any(), any(), any()) } returns Result.success(artists)

        openHomeUntil { it is SpotifyHomeScreenState.Success }

        coVerify { profileCache.persist(match { it.timestamp == 0L && it.frequentArtists == artists.items }) }
    }

    /** What the "switch to YouTube Music" button runs (NavigationBuilder). */
    @Test
    fun switchToYouTubeTurnsTheSpotifyHomeOffAndForgetsTheCookie() = runBlocking {
        signedIn(tokenValid = false)

        PreferenceStore.launchEdit(context.dataStore) { clearSpotifySession() }

        assertNull(awaitDefaultHome()[SpotifySpDcKey])
    }

    private class InMemoryPreferences : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
}
