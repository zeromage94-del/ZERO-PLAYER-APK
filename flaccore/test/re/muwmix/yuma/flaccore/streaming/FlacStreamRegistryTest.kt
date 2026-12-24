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
