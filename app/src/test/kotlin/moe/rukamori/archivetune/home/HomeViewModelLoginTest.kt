/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.home

import android.content.Context
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.home.account.HomeAccountCoordinator
import moe.rukamori.archivetune.home.feed.HomeFeedCoordinator
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.network.NetworkMonitor
import moe.rukamori.archivetune.utils.dataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Signing in to YouTube with the app open has to replace the signed-out feed. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelLoginTest {
    private val context = mockk<Context>(relaxed = true)
    private val accountCoordinator = mockk<HomeAccountCoordinator>(relaxed = true)
    private val feedCoordinator = mockk<HomeFeedCoordinator>(relaxed = true)
    private val onAuthSuccess = slot<suspend () -> Unit>()
    private val requests = AtomicInteger()
    private var cookie: String? = null
    private lateinit var viewModel: HomeViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkObject(YouTube)
        mockkStatic("moe.rukamori.archivetune.utils.DataStoreKt")
        every { context.dataStore } returns mockk { every { data } returns flowOf(emptyPreferences()) }
        every { YouTube.cookie } answers { cookie }
        every { accountCoordinator.observeCookies(any(), capture(onAuthSuccess), any()) } returns Unit
        every { feedCoordinator.homePage } returns MutableStateFlow(null)
        every { feedCoordinator.communitySection } returns MutableStateFlow(null)
        coEvery { feedCoordinator.loadHome(any()) } answers {
            requests.incrementAndGet()
            Result.success(HomePage(chips = null, sections = emptyList()))
        }
    }

    @After
    fun tearDown() {
        runBlocking { viewModel.viewModelScope.coroutineContext.job.cancelAndJoin() }
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createViewModel() {
        viewModel =
            HomeViewModel(
                context = context,
                syncUtils = mockk(relaxed = true),
                observeHomePresentationPreferences = mockk(relaxed = true),
                quickPicksManager = mockk(relaxed = true) { every { observe(any()) } returns MutableStateFlow(emptyList()) },
                localRecommendations = mockk(relaxed = true),
                similarRecommendationsUseCase = mockk(relaxed = true),
                accountCoordinator = accountCoordinator,
                feedCoordinator = feedCoordinator,
                stateComposer = mockk(relaxed = true),
                feedCache = mockk(relaxed = true) { coEvery { loadHomePage() } returns null },
                networkMonitor = mockk(relaxed = true) { every { isOnline } returns flowOf(true) },
            )
    }

    private suspend fun awaitRequests(count: Int) =
        withTimeout(5_000) {
            while (requests.get() < count) delay(20)
        }

    @Test
    fun loginAfterTheSignedOutFeedLoadsItAgain() =
        runBlocking {
            createViewModel()
            awaitRequests(1)

            cookie = "SAPISID=account"
            onAuthSuccess.captured()

            awaitRequests(2)
        }

    @Test
    fun feedAlreadyRequestedWithThisLoginIsNotLoadedTwice() =
        runBlocking {
            cookie = "SAPISID=account"
            createViewModel()
            awaitRequests(1)

            // The other cookies rotate while the login stays the same.
            cookie = "SAPISID=account; SIDCC=rotated"
            onAuthSuccess.captured()

            delay(600)
            assertEquals(1, requests.get())
        }
}
