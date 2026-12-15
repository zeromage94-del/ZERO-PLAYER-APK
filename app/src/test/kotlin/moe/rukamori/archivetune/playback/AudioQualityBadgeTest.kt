package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.network.validatedNetworkStatusFlow
import moe.rukamori.archivetune.onboarding.BuildOnboardingUiStateUseCase
import moe.rukamori.archivetune.onboarding.OnboardingData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class AudioQualityBadgeTest {
    @Test
    fun `formatAudioQualityBadge formats lossless hi-res, cd, and lossy codecs cleanly`() {
        assertEquals(
            "FLAC · 24-bit / 96 kHz",
            formatAudioQualityBadge("FLAC", bitsPerSample = 24, sampleRateHz = 96_000, bitrateBps = 0, isLossless = true),
        )
        assertEquals(
            "FLAC · 16-bit / 44.1 kHz",
            formatAudioQualityBadge("FLAC", bitsPerSample = 16, sampleRateHz = 44_100, bitrateBps = 0, isLossless = true),
        )
        assertEquals(
            "FLAC · 48 kHz",
            formatAudioQualityBadge("FLAC", bitsPerSample = 0, sampleRateHz = 48_000, bitrateBps = 0, isLossless = true),
        )
        assertEquals(
            "OPUS · 160 kbps",
            formatAudioQualityBadge("OPUS", bitsPerSample = 0, sampleRateHz = 48_000, bitrateBps = 160_000, isLossless = false),
        )
        assertEquals(
            "AAC · 128 kbps",
            formatAudioQualityBadge("AAC", bitsPerSample = 0, sampleRateHz = 44_100, bitrateBps = 128, isLossless = false),
        )
        assertEquals(
            "MP3",
            formatAudioQualityBadge("MP3", bitsPerSample = 0, sampleRateHz = 0, bitrateBps = -1, isLossless = false),
        )
    }

    @Test
    fun `pcmEncodingToBits maps Media3 encodings accurately`() {
        assertEquals(16, pcmEncodingToBits(C.ENCODING_PCM_16BIT))
        assertEquals(24, pcmEncodingToBits(C.ENCODING_PCM_24BIT))
        assertEquals(32, pcmEncodingToBits(C.ENCODING_PCM_32BIT))
        assertEquals(0, pcmEncodingToBits(C.ENCODING_INVALID))
    }

    @Test
    fun `validatedNetworkStatusFlow evaluates initial networks lazily only when collected`() = runBlocking {
        val evaluated = AtomicBoolean(false)
        val flow =
            validatedNetworkStatusFlow(
                initialValidatedNetworks = {
                    evaluated.set(true)
                    setOf("wifi")
                },
                register = { AutoCloseable {} },
            )
        assertFalse("initialValidatedNetworks must not run on construction", evaluated.get())
        assertTrue(flow.first())
        assertTrue(evaluated.get())
    }

    @Test
    fun `onboarding ui state always reports BuildConfig VERSION_NAME`() {
        val useCase = BuildOnboardingUiStateUseCase()
        val uiState = useCase(OnboardingData(shouldShowOnboarding = true, permissions = ImmutableList.of()), currentPage = 0)
        assertEquals(BuildConfig.VERSION_NAME, uiState.versionName)
    }
}
