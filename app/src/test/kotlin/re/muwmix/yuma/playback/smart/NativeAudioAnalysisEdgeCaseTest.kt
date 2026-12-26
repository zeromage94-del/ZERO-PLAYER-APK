package re.muwmix.yuma.playback.smart

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.testing.NativeDsp

/**
 * Cobre bordas de segurança de memória no analisador C++ (`audio_analysis.cpp` e `tempo_analysis.cpp`):
 * - `FindMixOutTime` com PCM decodificado mais curto que `duration` (onde `end == after_end == levels.size()`).
 * - `SampleEnvelope` com entrada vazia/muito curta (onde `values.empty()`).
 */
class NativeAudioAnalysisEdgeCaseTest {
    @Before
    fun requireNativeLibrary() = NativeDsp.assumeAvailable()

    @Test
    fun `findMixOutTime handles PCM shorter than declared duration without out-of-bounds access`() {
        val sampleRate = 11_025.0
        // 10 s de áudio (metade som + metade silêncio) mas duração declarada de 30 s:
        // antes do fix, silence_end <= duration - 4.0 era verdadeiro com end == levels.size(),
        // dereferenciando levels.end() em *std::max_element.
        val samples = FloatArray((sampleRate * 10.0).toInt()) { i ->
            if (i < (sampleRate * 6.0).toInt()) 0.35f else 0.0f
        }

        val result = TrackFeatures.analyze(samples, duration = 30.0, sampleRate = sampleRate)
        assertNotNull(result)
        assertTrue(result!!.mixOutTime.isFinite())
    }

    @Test
    fun `empty and tiny PCM inputs fail safely without unsigned underflow`() {
        val emptyResult = TrackFeatures.analyze(FloatArray(0), duration = 10.0, sampleRate = 11_025.0)
        assertNotNull(emptyResult)

        val tinyResult = TrackFeatures.analyze(FloatArray(16) { 0.1f }, duration = 1.0, sampleRate = 11_025.0)
        assertNotNull(tinyResult)
        assertTrue(tinyResult!!.bpm >= 0.0)
    }
}
