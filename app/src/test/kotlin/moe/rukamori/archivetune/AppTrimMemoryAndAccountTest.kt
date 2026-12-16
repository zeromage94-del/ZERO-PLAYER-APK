package moe.rukamori.archivetune

import android.content.ComponentCallbacks2
import android.content.Context
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppTrimMemoryAndAccountTest {
    @Test
    fun `onTrimMemory trims half on RUNNING_LOW`() {
        var trimmedTo: Long? = null
        var cleared = false
        var coverCleared = false

        val action =
            App.applyTrimMemory(
                level = ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
                maxCacheSize = 1000L,
                trimCacheToSize = { trimmedTo = it },
                clearCache = { cleared = true },
                clearCoverCache = { coverCleared = true },
            )

        assertEquals(TrimMemoryAction.TRIM_HALF, action)
        assertEquals(500L, trimmedTo)
        assertFalse(cleared)
        assertTrue(coverCleared)
    }

    @Test
    fun `onTrimMemory clears all on RUNNING_CRITICAL`() {
        var cleared = false
        var coverCleared = false

        val action =
            App.applyTrimMemory(
                level = ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
                maxCacheSize = 1000L,
                trimCacheToSize = {},
                clearCache = { cleared = true },
                clearCoverCache = { coverCleared = true },
            )

        assertEquals(TrimMemoryAction.CLEAR_ALL, action)
        assertTrue(cleared)
        assertTrue(coverCleared)
    }

    @Test
    fun `onTrimMemory trims to quarter on UI_HIDDEN`() {
        var trimmedTo: Long? = null
        var cleared = false
        var coverCleared = false

        val action =
            App.applyTrimMemory(
                level = ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN,
                maxCacheSize = 1000L,
                trimCacheToSize = { trimmedTo = it },
                clearCache = { cleared = true },
                clearCoverCache = { coverCleared = true },
            )

        assertEquals(TrimMemoryAction.TRIM_QUARTER, action)
        assertEquals(250L, trimmedTo)
        assertFalse(cleared)
        assertTrue(coverCleared)
    }

    @Test
    fun `onTrimMemory clears all on MODERATE and COMPLETE`() {
        for (level in listOf(
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        )) {
            var cleared = false
            var coverCleared = false

            val action =
                App.applyTrimMemory(
                    level = level,
                    maxCacheSize = 1000L,
                    trimCacheToSize = {},
                    clearCache = { cleared = true },
                    clearCoverCache = { coverCleared = true },
                )

            assertEquals("Expected CLEAR_ALL for level=$level", TrimMemoryAction.CLEAR_ALL, action)
            assertTrue("Expected cache clear for level=$level", cleared)
            assertTrue("Expected cover cache clear for level=$level", coverCleared)
        }
    }

    @Test
    fun `onTrimMemory ignores RUNNING_MODERATE`() {
        var touched = false

        val action =
            App.applyTrimMemory(
                level = ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE,
                maxCacheSize = 1000L,
                trimCacheToSize = { touched = true },
                clearCache = { touched = true },
                clearCoverCache = { touched = true },
            )

        assertEquals(TrimMemoryAction.NONE, action)
        assertFalse(touched)
    }

    @Test
    fun `forgetAccountSuspend serializes logout before subsequent login via Mutex`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val context = mockk<Context>(relaxed = true)
        val events = mutableListOf<String>()
        val logoutEntered = CompletableDeferred<Unit>()
        val allowLogoutFinish = CompletableDeferred<Unit>()

        val logoutJob =
            async(dispatcher) {
                App.forgetAccountSuspend(
                    context = context,
                    clearWebAuthSession = true,
                    ioDispatcher = dispatcher,
                    webSessionCleaner = { events += "logout:web" },
                    dataStoreCleaner = {
                        events += "logout:start"
                        logoutEntered.complete(Unit)
                        allowLogoutFinish.await()
                        events += "logout:end"
                    },
                )
            }

        logoutEntered.await()

        val loginJob =
            async(dispatcher) {
                App.withAccountSessionLock {
                    events += "login:write"
                }
            }

        testScheduler.runCurrent()
        // Login must NOT run while logout still holds the session Mutex
        assertEquals(listOf("logout:web", "logout:start"), events)

        allowLogoutFinish.complete(Unit)
        logoutJob.await()
        loginJob.await()

        assertEquals(
            listOf("logout:web", "logout:start", "logout:end", "login:write"),
            events,
        )
    }

    @Test
    fun `legacy forgetAccount catches failures without crashing caller scope`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val context = mockk<Context>(relaxed = true)

        val job =
            App.forgetAccount(
                context = context,
                clearWebAuthSession = true,
                scope = this,
                ioDispatcher = dispatcher,
                webSessionCleaner = {},
                dataStoreCleaner = { throw IllegalStateException("simulated datastore write failure") },
            )

        advanceUntilIdle()
        assertTrue(job.isCompleted)
        assertFalse(job.isCancelled)
    }
}
