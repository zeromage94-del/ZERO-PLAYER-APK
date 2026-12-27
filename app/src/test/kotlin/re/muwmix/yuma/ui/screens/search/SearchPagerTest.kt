/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SearchPagerTest {
    private val errors = mutableListOf<Throwable>()

    private fun TestScope.pager(load: suspend (String?) -> SearchPage<String>) =
        SearchPager(scope = this, keyOf = { it }, onError = { errors += it }, load = load)

    @Test
    fun `one source failing leaves the other with its results`() = runTest {
        val broken = pager { throw IOException("offline") }
        val healthy = pager { SearchPage(listOf("a", "b", "a")) }

        broken.start()
        healthy.start()
        advanceUntilIdle()

        assertEquals(SearchResults.Failed, broken.results.value)
        assertEquals(SearchResults.Ready(listOf("a", "b")), healthy.results.value)
        assertEquals(1, errors.size)
    }

    @Test
    fun `a source that never answers fails when the time is up`() = runTest {
        val silent = pager { awaitCancellation() }

        silent.start()
        advanceTimeBy(SEARCH_TIMEOUT_MILLIS - 1)
        runCurrent()
        assertEquals(SearchResults.Loading, silent.results.value)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(SearchResults.Failed, silent.results.value)
    }

    @Test
    fun `a cancelled request does not leave the source loading forever`() = runTest {
        val pager = pager { throw CancellationException("request replaced") }

        pager.start()
        advanceUntilIdle()

        assertEquals(SearchResults.Failed, pager.results.value)
    }

    @Test
    fun `trying again after a failure shows loading and then the results`() = runTest {
        var isOnline = false
        val pager =
            pager {
                delay(10)
                if (isOnline) SearchPage(listOf("a")) else throw IOException("offline")
            }
        pager.start()
        advanceUntilIdle()

        isOnline = true
        pager.retryIfFailed()
        assertEquals(SearchResults.Loading, pager.results.value)
        advanceUntilIdle()

        assertEquals(SearchResults.Ready(listOf("a")), pager.results.value)
    }

    @Test
    fun `starting twice loads once`() = runTest {
        var loads = 0
        val pager = pager { SearchPage(listOf("${++loads}")) }

        pager.start()
        pager.start()
        advanceUntilIdle()
        pager.start()
        advanceUntilIdle()

        assertEquals(1, loads)
    }

    @Test
    fun `the next page joins the list without repeating items`() = runTest {
        val pager = pager { next -> if (next == null) SearchPage(listOf("a", "b"), "2") else SearchPage(listOf("b", "c")) }
        pager.start()
        advanceUntilIdle()

        pager.loadMore()
        pager.loadMore()
        advanceUntilIdle()

        assertEquals(SearchResults.Ready(listOf("a", "b", "c")), pager.results.value)
    }

    @Test
    fun `a failed next page keeps what is on screen and can be tried again`() = runTest {
        var isOnline = false
        val pager =
            pager { next ->
                when {
                    next == null -> SearchPage(listOf("a"), "2")
                    isOnline -> SearchPage(listOf("b"))
                    else -> throw IOException("offline")
                }
            }
        pager.start()
        advanceUntilIdle()
        pager.loadMore()
        advanceUntilIdle()
        assertEquals(SearchResults.Ready(listOf("a"), next = "2", hasMoreFailed = true), pager.results.value)

        isOnline = true
        pager.retryIfFailed()
        advanceUntilIdle()
        assertEquals(SearchResults.Ready(listOf("a", "b")), pager.results.value)
    }

    @Test
    fun `an empty or repeated next page ends the list`() = runTest {
        val empty = pager { next -> if (next == null) SearchPage(listOf("a"), "2") else SearchPage(emptyList(), "3") }
        val repeated = pager { next -> if (next == null) SearchPage(listOf("a"), "2") else SearchPage(listOf("b"), "2") }
        listOf(empty, repeated).forEach { pager ->
            pager.start()
            advanceUntilIdle()
            pager.loadMore()
            advanceUntilIdle()
        }

        assertEquals(SearchResults.Ready(listOf("a")), empty.results.value)
        assertEquals(SearchResults.Ready(listOf("a", "b")), repeated.results.value)
    }
}
