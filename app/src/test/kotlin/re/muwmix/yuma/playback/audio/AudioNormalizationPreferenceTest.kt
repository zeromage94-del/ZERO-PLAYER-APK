/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.playback.MusicService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

/** P1-5: with the preference off the volume must be exactly the user's, even with a factor left from before. */
class AudioNormalizationPreferenceTest {
    private val loud =
        FormatEntity(
            id = "track_YT_MUSIC", itag = 251, mimeType = "audio/webm", codecs = "opus", bitrate = 128_000,
            sampleRate = 48_000, contentLength = 1L, loudnessDb = 6.0, playbackUrl = null,
        )

    @After
    fun tearDown() = audioNormalizationFactorCache.clear()

    @Test
    fun preferenceOffNeverChangesTheVolume() {
        assertTrue(resolveAudioNormalizationFactor("track", loud, normalizeAudio = true) < 1f)

        assertEquals(1f, resolveAudioNormalizationFactor("track", loud, normalizeAudio = false))
        assertEquals(1f, resolveAudioNormalizationFactor("track", null, normalizeAudio = false))
        assertEquals(1f, calculateAudioNormalizationFactor(loud, normalizeAudio = false))
    }

    @Test
    fun preferenceOffDoesNotFillTheCacheUsedByTransitions() {
        resolveAudioNormalizationFactor("track", loud, normalizeAudio = false)
        assertFalse(audioNormalizationFactorCache.containsKey("track"))
    }

    @Test
    fun nextTrackVolumeIgnoresAFactorCachedBeforeTurningItOff() {
        val cache = ConcurrentHashMap(mapOf("track" to 0.5f))
        val service =
            mockk<MusicService>(relaxed = true) {
                every { playerVolume } returns MutableStateFlow(1f)
                every { audioFocusVolumeFactor } returns MutableStateFlow(1f)
                every { sleepFadeFactor } returns 1f
                every { maxSafeGainFactor } returns 1f
                every { audioNormalizationFactorCache } returns cache
            }

        every { service.audioNormalizationEnabled } returns false
        assertEquals(1f, service.currentEffectivePlayerVolumeForMediaId("track"))

        every { service.audioNormalizationEnabled } returns true
        assertEquals(0.5f, service.currentEffectivePlayerVolumeForMediaId("track"))
    }
}
