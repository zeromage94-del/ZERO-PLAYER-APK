/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.flaccore.streaming

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import re.muwmix.yuma.flaccore.model.TrackQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlacStreamRegistryTest {

    private val query = TrackQuery(artist = "Artist", title = "Title", durationMs = 1000)
    private val quality = 27

    @Test
    fun `qbdlx resolves successfully`() = runTest {
        val expected = FlacStreamUrl("url", 0, origin = "qbdlx")

        val registry = FlacStreamRegistry(
            qbdlx = { _, _ -> expected },
        )

        val result = registry.resolve(query, quality)
        assertEquals(expected, result)
    }

    @Test
    fun `addon prioritized when providerOrder specifies addon first`() = runTest {
        val monoUrl = FlacStreamUrl("addon_url", 0, origin = "addon")
        val qbdlxUrl = FlacStreamUrl("qbdlx_url", 0, origin = "qbdlx")

        val registry = FlacStreamRegistry(
            qbdlx = { _, _ -> qbdlxUrl },
            dynamicResolvers = { mapOf("addon" to { _: TrackQuery, _: Int -> monoUrl }) },
            providerOrder = { listOf("addon", "qbdlx") },
        )

        val result = registry.resolve(query, quality)
        assertEquals("addon", result?.origin)
    }

    @Test
    fun `qbdlx prioritized when providerOrder specifies qbdlx first`() = runTest {
        val monoUrl = FlacStreamUrl("addon_url", 0, origin = "addon")
        val qbdlxUrl = FlacStreamUrl("qbdlx_url", 0, origin = "qbdlx")

        val registry = FlacStreamRegistry(
            qbdlx = { _, _ -> qbdlxUrl },
            dynamicResolvers = { mapOf("addon" to { _: TrackQuery, _: Int -> monoUrl }) },
            providerOrder = { listOf("qbdlx", "addon") },
        )

        val result = registry.resolve(query, quality)
        assertEquals("qbdlx", result?.origin)
    }

    @Test
    fun `falls back to second provider when first returns null`() = runTest {
        val qbdlxUrl = FlacStreamUrl("qbdlx_url", 0, origin = "qbdlx")

        val registry = FlacStreamRegistry(
            qbdlx = { _, _ -> qbdlxUrl },
            dynamicResolvers = { mapOf("addon" to { _: TrackQuery, _: Int -> null }) },
            providerOrder = { listOf("addon", "qbdlx") },
        )

        val result = registry.resolve(query, quality)
        assertEquals("qbdlx", result?.origin)
    }

    @Test
    fun `returns null if all return null`() = runTest {
        val registry = FlacStreamRegistry(
            qbdlx = { _, _ -> null },
            dynamicResolvers = { mapOf("addon" to { _: TrackQuery, _: Int -> null }) },
        )

        val result = registry.resolve(query, quality)
        assertNull(result)
    }

    @Test
    fun `returns null if qbdlx times out`() = runTest {
        val registry = FlacStreamRegistry(
            qbdlx = { _, _ ->
                delay(200)
                FlacStreamUrl("qbdlx", 0, origin = "qbdlx")
            },
        ).apply { timeoutMs = 100L }

        val result = registry.resolve(query, quality)
        assertNull(result)
    }

    @Test
    fun `forDownload uses downloadTimeoutMs instead of streaming timeoutMs`() = runTest {
        val registry = FlacStreamRegistry(
            qbdlx = { _, _ -> null },
            qbdlxForDownload = { _, _ ->
                delay(200)
                FlacStreamUrl("qbdlx-dl", 0, origin = "qbdlx")
            },
        ).apply {
            timeoutMs = 100L
            downloadTimeoutMs = 500L
        }

        val result = registry.resolve(query, quality, forDownload = true)
        assertEquals("qbdlx-dl", result?.url)
    }

    @Test(expected = CancellationException::class)
    fun `CancellationException is propagated`() = runTest {
        val registry = FlacStreamRegistry(
            qbdlx = { _, _ -> throw CancellationException("test") },
        )

        registry.resolve(query, quality)
    }

    @Test
    fun `negative cache skips repeat streaming lookups for unavailable tracks until TTL expires`() = runTest {
        var calls = 0
        var now = 1_000L
        val registry = FlacStreamRegistry(
            qbdlx = { _, _ ->
                calls++
                null
            },
        ).apply { clockMs = { now } }

        assertNull(registry.resolve(query, quality, forDownload = false))
        assertNull(registry.resolve(query, quality, forDownload = false))
        assertEquals("Repeat streaming miss must hit negative cache", 1, calls)

        // Manual download bypasses streaming negative cache
        assertNull(registry.resolve(query, quality, forDownload = true))
        assertEquals(2, calls)

        // After TTL expires, streaming tries again
        now += 4 * 60_000L
        assertNull(registry.resolve(query, quality, forDownload = false))
        assertEquals(3, calls)
    }

    private fun registryAnswering(
        qobuz: suspend () -> FlacStreamUrl?,
        community: suspend () -> FlacStreamUrl?,
    ) = FlacStreamRegistry(
        qbdlx = { _, _ -> qobuz() },
        dynamicResolvers = { mapOf("community" to { _: TrackQuery, _: Int -> community() }) },
    )

    private fun fail(kind: LosslessLookupException.Kind): suspend () -> FlacStreamUrl? = { throw LosslessLookupException(kind, "test") }

    private suspend fun FlacStreamRegistry.downloadFailure(): LosslessLookupException.Kind? =
        try {
            assertNull(resolve(query, quality, forDownload = true))
            null
        } catch (e: LosslessLookupException) {
            e.kind
        }

    @Test
    fun `download separates a missing track from a source that did not answer`() = runTest {
        val miss: suspend () -> FlacStreamUrl? = { null }
        val later = LosslessLookupException.Kind.RETRY_LATER
        val unanswered = LosslessLookupException.Kind.UNANSWERED
        val disabled = LosslessLookupException.Kind.DISABLED

        assertNull(registryAnswering(miss, miss).downloadFailure())
        assertNull("a disabled source does not count", registryAnswering(miss, fail(disabled)).downloadFailure())
        assertNull("a disabled source does not count", registryAnswering(fail(disabled), miss).downloadFailure())
        assertEquals(later, registryAnswering(fail(later), miss).downloadFailure())
        assertEquals(later, registryAnswering(fail(later), fail(unanswered)).downloadFailure())
        assertEquals(unanswered, registryAnswering(miss, fail(unanswered)).downloadFailure())
        assertEquals("all sources disabled", disabled, registryAnswering(fail(disabled), fail(disabled)).downloadFailure())
    }

    @Test
    fun `another source still serves the download when the first one is rate limited`() = runTest {
        val found = FlacStreamUrl("community_url", 0, origin = "community")
        val registry = registryAnswering(fail(LosslessLookupException.Kind.RETRY_LATER)) { found }

        assertEquals(found, registry.resolve(query, quality, forDownload = true))
    }

    @Test
    fun `streaming keeps returning null when a source fails`() = runTest {
        val broken = fail(LosslessLookupException.Kind.RETRY_LATER)

        assertNull(registryAnswering(broken, broken).resolve(query, quality, forDownload = false))
    }

    @Test
    fun `a source that did not answer is not stored in negative cache`() = runTest {
        for (kind in listOf(LosslessLookupException.Kind.UNANSWERED, LosslessLookupException.Kind.RETRY_LATER)) {
            val found = FlacStreamUrl("community_url", 0, origin = "community")
            var answering = false
            val registry = registryAnswering({ null }) { if (answering) found else fail(kind)() }

            assertNull(registry.resolve(query, quality))
            answering = true
            assertEquals("$kind", found, registry.resolve(query, quality))
        }
    }

    @Test
    fun `transient timeout is not stored in negative cache`() = runTest {
        var calls = 0
        val registry = FlacStreamRegistry(
            qbdlx = { _, _ ->
                calls++
                delay(200)
                null
            },
        ).apply { timeoutMs = 50L }

        assertNull(registry.resolve(query, quality, forDownload = false))
        assertNull(registry.resolve(query, quality, forDownload = false))
        assertEquals(2, calls)
    }
}
