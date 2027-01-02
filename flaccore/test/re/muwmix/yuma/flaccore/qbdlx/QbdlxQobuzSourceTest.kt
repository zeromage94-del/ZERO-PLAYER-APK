package re.muwmix.yuma.flaccore.qbdlx

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import re.muwmix.yuma.flaccore.FlacConfig
import re.muwmix.yuma.flaccore.model.RateLimitState
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.ratelimit.AggregatorRateLimiter
import re.muwmix.yuma.flaccore.streaming.LosslessLookupException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QbdlxQobuzSourceTest {

    private val apiClient: QbdlxApiClient = mockk()
    private val credentialStore: QbdlxCredentialStore = mockk(relaxUnitFun = true)
    private val rateLimiter: AggregatorRateLimiter = mockk(relaxUnitFun = true)
    private val config: FlacConfig = mockk()

    private fun source() = QbdlxQobuzSource(apiClient, credentialStore, rateLimiter, config)

    private val sid = QbdlxQobuzSource.SOURCE_ID

    private val notBroken =
        RateLimitState(2.0, 0L, isCircuitBroken = false, msUntilUnblock = 0L, recentFailures = 0)

    private val query = TrackQuery(
        artist = "John Frusciante",
        title = "Murderers",
        isrc = "USWB10003085",
        durationMs = 160_000,
    )

    private fun candidate(id: Long = 42) = QbdlxTrack(
        id = id,
        title = "Murderers",
        isrc = "USWB10003085",
        duration = 160,
        streamable = true,
        performer = QbdlxPerformer("John Frusciante"),
        maximumBitDepth = 16,
        maximumSamplingRate = 44.1f,
        album = QbdlxAlbum(QbdlxImage(large = "https://art/large.jpg")),
    )

    private fun ok(url: String = "https://cdn/file?fmt=27") =
        QbdlxResolveResult.Ok(url, codec = "flac", bitDepth = 24, sampleRateHz = 96_000)

    private fun enabledAndAcquired() {
        coEvery { config.qbdlxEnabled() } returns true
        coEvery { config.qobuzEnabled() } returns true
        coEvery { credentialStore.allDead() } returns false
        coEvery { rateLimiter.stateOf(sid) } returns notBroken
        coEvery { rateLimiter.acquire(sid) } returns true
    }

    @Test
    fun `match yields QbdlxResolvedStream with response format`() = runTest {
        enabledAndAcquired()
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { apiClient.search(any(), "tok1") } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok1") } returns ok()

        val r = source().resolveImmediate(query)

        assertNotNull(r)
        assertEquals("https://cdn/file?fmt=27", r!!.url)
        assertEquals(0.95f, r.confidence, 0.01f) // ISRC match
        assertEquals("flac", r.codec)
        assertEquals(24, r.bitDepth)
        assertEquals(96_000, r.sampleRateHz)
        assertEquals("42", r.sourceTrackId)
        assertEquals("https://art/large.jpg", r.coverArtUrl)
        coVerify { credentialStore.recordAlive("tok1") }
        coVerify { rateLimiter.reportSuccess(sid) }
    }

    @Test
    fun `TokenDead marks token dead rotates and succeeds on second token`() = runTest {
        enabledAndAcquired()
        coEvery { credentialStore.activeToken() } returnsMany listOf("tok1", "tok2")
        coEvery { apiClient.search(any(), any()) } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok1") } returns QbdlxResolveResult.TokenDead
        coEvery { apiClient.getFileUrl(42, 27, "tok2") } returns ok()

        val r = source().resolveImmediate(query)

        assertNotNull(r)
        coVerify { credentialStore.markDead("tok1") }
        coVerify { credentialStore.recordAlive("tok2") }
    }

    @Test
    fun `RegionLocked tries another region token`() = runTest {
        enabledAndAcquired()
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { credentialStore.tokensForRegion(null) } returns listOf("tok1", "tok2")
        coEvery { apiClient.search(any(), any()) } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok1") } returns QbdlxResolveResult.RegionLocked
        coEvery { apiClient.getFileUrl(42, 27, "tok2") } returns ok()

        val r = source().resolveImmediate(query)

        assertNotNull(r)
        // RegionLocked is NOT a token-death — tok1 must not be marked dead.
        coVerify(exactly = 0) { credentialStore.markDead("tok1") }
        coVerify { credentialStore.recordAlive("tok2") }
    }

    @Test
    fun `search auth failure marks token dead and rotates without tripping breaker`() = runTest {
        enabledAndAcquired()
        coEvery { credentialStore.activeToken() } returnsMany listOf("tok1", "tok2")
        coEvery { apiClient.search(any(), "tok1") } throws QbdlxAuthException(401)
        coEvery { apiClient.search(any(), "tok2") } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok2") } returns ok()

        val r = source().resolveImmediate(query)

        assertNotNull(r)
        coVerify { credentialStore.markDead("tok1") }
        // A dead token is not a source-health failure.
        coVerify(exactly = 0) { rateLimiter.reportFailure(sid) }
    }

    @Test
    fun `whole pool dead disables source and resolve returns null`() = runTest {
        coEvery { config.qbdlxEnabled() } returns true
        coEvery { config.qobuzEnabled() } returns true
        coEvery { credentialStore.allDead() } returns true
        coEvery { rateLimiter.stateOf(sid) } returns notBroken

        assertFalse(source().isEnabledForStreaming())
        assertNull(source().resolveImmediate(query))
        coVerify(exactly = 0) { apiClient.search(any(), any()) }
    }

    @Test
    fun `qobuz disabled disables source and resolve returns null`() = runTest {
        coEvery { config.qbdlxEnabled() } returns true
        coEvery { config.qobuzEnabled() } returns false
        coEvery { credentialStore.allDead() } returns false

        assertFalse(source().isEnabledForStreaming())
        assertNull(source().resolveImmediate(query))
        coVerify(exactly = 0) { apiClient.search(any(), any()) }
    }

    @Test
    fun `resolveImmediate succeeds even when circuit broken and bypasses acquire`() = runTest {
        coEvery { config.qbdlxEnabled() } returns true
        coEvery { config.qobuzEnabled() } returns true
        coEvery { credentialStore.allDead() } returns false
        coEvery { rateLimiter.stateOf(sid) } returns
            RateLimitState(0.0, 0L, isCircuitBroken = true, msUntilUnblock = 60_000L, recentFailures = 5)
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { apiClient.search(any(), "tok1") } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok1") } returns ok()

        val r = source().resolveImmediate(query)

        assertNotNull(r)
        coVerify(exactly = 0) { rateLimiter.acquire(any()) }
        coVerify { rateLimiter.reportSuccess(sid) }
    }

    @Test
    fun `resolveForDownload passes every Qobuz call through the rate limiter`() = runTest {
        enabledAndAcquired()
        coEvery { rateLimiter.acquireWaiting(sid, any()) } returns true
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { apiClient.search(any(), "tok1") } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok1") } returns ok()

        val r = source().resolveForDownload(query, 27)

        assertNotNull(r)
        // search + getFileUrl: duas chamadas, duas permissões do limiter (nunca bypass em lote).
        coVerify(exactly = 2) { rateLimiter.acquireWaiting(sid, any()) }
    }

    @Test
    fun `resolveForDownload denied by limiter never hits the Qobuz API`() = runTest {
        enabledAndAcquired()
        coEvery { rateLimiter.acquireWaiting(sid, any()) } returns false
        coEvery { credentialStore.activeToken() } returns "tok1"

        assertEquals(LosslessLookupException.Kind.RETRY_LATER, downloadFailureKind())
        coVerify(exactly = 0) { apiClient.search(any(), any()) }
        coVerify(exactly = 0) { apiClient.getFileUrl(any(), any(), any()) }
    }

    /** O motivo pelo qual o download ficou sem resposta, ou falha o teste se a consulta respondeu. */
    private suspend fun downloadFailureKind(source: QbdlxQobuzSource = source()): LosslessLookupException.Kind =
        try {
            val answer = source.resolveForDownload(query, 27)
            throw AssertionError("expected no reliable answer, got $answer")
        } catch (e: LosslessLookupException) {
            e.kind
        }

    private fun downloadReady() {
        enabledAndAcquired()
        coEvery { rateLimiter.acquireWaiting(sid, any()) } returns true
        coEvery { credentialStore.activeToken() } returns "tok1"
    }

    @Test
    fun `download treats a 429 or 5xx as try again later and never as a missing track`() = runTest {
        for (status in listOf(429, 500, 503)) {
            downloadReady()
            coEvery { apiClient.search(any(), "tok1") } throws QbdlxApiException(status, "error")
            assertEquals("HTTP $status", LosslessLookupException.Kind.RETRY_LATER, downloadFailureKind())
        }
    }

    @Test
    fun `download that finds the track but fails to open the file is retried`() = runTest {
        downloadReady()
        coEvery { apiClient.search(any(), "tok1") } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok1") } throws QbdlxApiException(502, "Bad Gateway")

        assertEquals(LosslessLookupException.Kind.RETRY_LATER, downloadFailureKind())
    }

    @Test
    fun `download returns null only when Qobuz answered that the track is not there`() = runTest {
        downloadReady()
        coEvery { apiClient.search(any(), "tok1") } returns emptyList()

        assertNull(source().resolveForDownload(query, 27))
    }

    @Test
    fun `expired session is unanswered and not a missing track`() = runTest {
        downloadReady()
        coEvery { credentialStore.activeToken() } returnsMany listOf("tok1", null)
        coEvery { apiClient.search(any(), "tok1") } throws QbdlxAuthException(401)
        assertEquals(LosslessLookupException.Kind.UNANSWERED, downloadFailureKind())

        coEvery { credentialStore.allDead() } returns true
        coEvery { credentialStore.hasOnlyDeadCredentials() } returns true
        assertEquals(LosslessLookupException.Kind.UNANSWERED, downloadFailureKind())
    }

    @Test
    fun `Qobuz without an account is reported as disabled`() = runTest {
        downloadReady()
        coEvery { credentialStore.allDead() } returns true
        coEvery { credentialStore.hasOnlyDeadCredentials() } returns false

        assertEquals(LosslessLookupException.Kind.DISABLED, downloadFailureKind())
    }

    @Test
    fun `disabled toggle blocks streaming gate`() = runTest {
        coEvery { config.qbdlxEnabled() } returns false
        coEvery { credentialStore.allDead() } returns false
        coEvery { rateLimiter.stateOf(sid) } returns notBroken

        assertFalse(source().isEnabledForStreaming())
    }

    @Test
    fun `429 reports rate limited not failure`() = runTest {
        enabledAndAcquired()
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { apiClient.search(any(), "tok1") } throws QbdlxApiException(429, "Too Many Requests")

        val failure = runCatching { source().resolveImmediate(query) }.exceptionOrNull()

        assertEquals(LosslessLookupException.Kind.RETRY_LATER, (failure as? LosslessLookupException)?.kind)
        coVerify { rateLimiter.reportRateLimited(sid, any()) }
        coVerify(exactly = 0) { rateLimiter.reportFailure(sid) }
    }

    @Test
    fun `cancellation propagates and is not swallowed as a failure`() = runTest {
        enabledAndAcquired()
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { apiClient.search(any(), "tok1") } throws kotlinx.coroutines.CancellationException("cancelled")

        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            kotlinx.coroutines.runBlocking { source().resolveImmediate(query) }
        }
        coVerify(exactly = 0) { rateLimiter.reportFailure(sid) }
    }

    @Test
    fun `clean catalog miss is cached until TTL expires`() = runTest {
        enabledAndAcquired()
        var now = 1_000L
        val s = source().apply { clockMs = { now } }
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { apiClient.search(any(), "tok1") } returns emptyList()

        assertNull(s.resolveImmediate(query))
        // Segunda tentativa dentro de 10 min usa cache negativo e não bate na API de novo.
        now += 60_000L
        assertNull(s.resolveImmediate(query))
        coVerify(exactly = query.searchTerms().size) { apiClient.search(any(), "tok1") }

        // Depois de expirar o TTL (10 min), consulta novamente.
        now += 11 * 60_000L
        assertNull(s.resolveImmediate(query))
        coVerify(exactly = query.searchTerms().size * 2) { apiClient.search(any(), "tok1") }
    }

    @Test
    fun `transient api error is never cached as a catalog miss`() = runTest {
        enabledAndAcquired()
        val s = source()
        coEvery { credentialStore.activeToken() } returns "tok1"
        coEvery { apiClient.search(any(), "tok1") } throws QbdlxApiException(503, "Service Unavailable")

        val failure = runCatching { s.resolveImmediate(query) }.exceptionOrNull()
        assertEquals(LosslessLookupException.Kind.RETRY_LATER, (failure as? LosslessLookupException)?.kind)
        // Na próxima tentativa a API volta a responder: precisa consultar de novo.
        coEvery { apiClient.search(any(), "tok1") } returns listOf(candidate())
        coEvery { apiClient.getFileUrl(42, 27, "tok1") } returns ok()

        assertNotNull(s.resolveImmediate(query))
    }
}
