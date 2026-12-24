package re.muwmix.yuma.flaccore.streaming

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.qbdlx.QbdlxQobuzSource
import re.muwmix.yuma.flaccore.qbdlx.QbdlxResolvedStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QbdlxStreamResolverTest {

    private val source = mockk<QbdlxQobuzSource>()
    private val resolver = QbdlxStreamResolver(source)
    private val query = TrackQuery(artist = "Artist", title = "Title", durationMs = 1000)
    private val quality = 27

    @Test
    fun `returns null if source is not enabled for streaming`() = runTest {
        coEvery { source.isEnabledForStreaming() } returns false

        val result = resolver.resolve(query, quality)
        assertNull(result)
    }

    @Test
    fun `returns null if source returns null`() = runTest {
        coEvery { source.isEnabledForStreaming() } returns true
        coEvery { source.resolveImmediate(query, quality) } returns null

        val result = resolver.resolve(query, quality)
        assertNull(result)
    }

    @Test
    fun `url without etsp is kept with default ten minute ttl`() = runTest {
        coEvery { source.isEnabledForStreaming() } returns true
        coEvery { source.resolveImmediate(query, quality) } returns QbdlxResolvedStream(
            url = "https://example.com/stream.flac",
            codec = "flac",
            bitDepth = 16,
            sampleRateHz = 44100,
            confidence = 1.0f,
            coverArtUrl = null,
            sourceTrackId = "123"
        )

        val before = System.currentTimeMillis()
        val result = resolver.resolve(query, quality)
        val after = System.currentTimeMillis()
        assertEquals("https://example.com/stream.flac", result?.url)
        val expiresAt = result!!.expiresAtMs
        assertTrue(expiresAt in (before + QbdlxStreamResolver.DEFAULT_TTL_MS)..(after + QbdlxStreamResolver.DEFAULT_TTL_MS))
    }

    @Test
    fun `expiresAtMs prefers etsp over default ttl`() {
        assertEquals(1_700_000_000_000L, QbdlxStreamResolver.expiresAtMs("https://x/y.flac?a=1&etsp=1700000000", nowMs = 5L))
        assertEquals(5L + QbdlxStreamResolver.DEFAULT_TTL_MS, QbdlxStreamResolver.expiresAtMs("https://x/y.flac?etsp=abc", nowMs = 5L))
    }

    @Test
    fun `parses etsp and maps fields correctly`() = runTest {
        coEvery { source.isEnabledForStreaming() } returns true
        coEvery { source.resolveImmediate(query, quality) } returns QbdlxResolvedStream(
            url = "https://example.com/stream.flac?etsp=1700000000",
            codec = "flac",
            bitDepth = 24,
            sampleRateHz = 96000,
            confidence = 1.0f,
            coverArtUrl = "https://example.com/art.jpg",
            sourceTrackId = "123"
        )

        val result = resolver.resolve(query, quality)
        
        assertEquals("https://example.com/stream.flac?etsp=1700000000", result?.url)
        assertEquals(1700000000000L, result?.expiresAtMs)
        assertEquals("flac", result?.codec)
        assertEquals(24, result?.bitsPerSample)
        assertEquals(96000, result?.sampleRateHz)
        assertNull(result?.bitrateKbps)
        assertEquals("https://example.com/art.jpg", result?.coverArtUrl)
        assertEquals("qbdlx", result?.origin)
    }

    @Test
    fun `maps mp3 320 stream with bitrateKbps 320`() = runTest {
        coEvery { source.isEnabledForStreaming() } returns true
        coEvery { source.resolveImmediate(query, 5) } returns QbdlxResolvedStream(
            url = "https://example.com/stream.mp3?etsp=1700000000",
            codec = "mp3",
            bitDepth = 0,
            sampleRateHz = 44100,
            confidence = 1.0f,
            coverArtUrl = null,
            sourceTrackId = "123",
        )

        val result = resolver.resolve(query, 5)
        assertEquals("mp3", result?.codec)
        assertEquals(320, result?.bitrateKbps)
        assertNull(result?.bitsPerSample)
    }
}
