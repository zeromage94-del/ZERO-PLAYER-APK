package re.muwmix.yuma.flaccore.qbdlx

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.flaccore.FlacConfig
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.ratelimit.AggregatorRateLimiter

class QobuzPinTest {
    private val query = TrackQuery(artist = "Grimes", title = "Go", durationMs = 240_000)
    private val live = QbdlxTrack(id = 7, title = "Go", version = "Live", duration = 300)
    private val apiClient: QbdlxApiClient = mockk()
    private val credentialStore: QbdlxCredentialStore = mockk(relaxUnitFun = true)
    private val config: FlacConfig = mockk {
        coEvery { qbdlxEnabled() } returns true
        coEvery { qobuzEnabled() } returns true
    }

    private fun source(pins: QobuzPins = QobuzPins { null }): QbdlxQobuzSource {
        coEvery { credentialStore.allDead() } returns false
        coEvery { credentialStore.activeToken() } returns "tok"
        return QbdlxQobuzSource(apiClient, credentialStore, mockk<AggregatorRateLimiter>(relaxed = true), config, pins)
    }

    @Test
    fun `a pin follows the song across ids and unknown durations`() {
        val pin = QobuzPin.of(query, live)
        assertTrue(pin.matches(query.copy(title = " go", isrc = "X", durationMs = 241_500)))
        assertTrue(pin.matches(query.copy(durationMs = null)))
        assertFalse(pin.matches(query.copy(durationMs = 300_000)))
        assertFalse(pin.matches(query.copy(title = "Go (Live)")))
        assertFalse(pin.matches(query.copy(artist = "Moby")))
    }

    @Test
    fun `the pinned track is used without searching, even when the matcher would refuse it`() = runTest {
        coEvery { apiClient.getFileUrl(7, 27, "tok") } returns QbdlxResolveResult.Ok("https://cdn/7", "flac", 24, 96_000)

        val resolved = source { live }.resolveImmediate(query)

        assertEquals("7", resolved?.sourceTrackId)
        coVerify(exactly = 0) { apiClient.search(any(), any(), any()) }
    }

    @Test
    fun `candidates keep every version once and leave out what cannot play`() = runTest {
        val studio = QbdlxTrack(id = 1, title = "Go", duration = 240)
        coEvery { apiClient.search("a", "tok", any()) } returns listOf(studio, live)
        coEvery { apiClient.search("b", "tok", any()) } returns listOf(live, QbdlxTrack(id = 9, streamable = false))

        assertEquals(listOf(1L, 7L), source().candidates(listOf("a", " ", "b"))?.map { it.id })
    }

    @Test
    fun `no answer from Qobuz is not an empty list`() = runTest {
        coEvery { apiClient.search(any(), any(), any()) } throws QbdlxApiException(500, "down")

        assertNull(source().candidates(listOf("a")))
    }
}
