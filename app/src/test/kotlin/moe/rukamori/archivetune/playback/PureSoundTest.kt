package moe.rukamori.archivetune.playback

import androidx.datastore.preferences.core.mutablePreferencesOf
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.LowDataModeKey
import moe.rukamori.archivetune.constants.PureSoundKey
import moe.rukamori.archivetune.constants.SkipSilenceKey
import moe.rukamori.archivetune.constants.TransitionMode
import moe.rukamori.archivetune.constants.TransitionModeKey
import moe.rukamori.archivetune.playback.audio.PureSound
import moe.rukamori.archivetune.playback.audio.applyPureSound
import moe.rukamori.archivetune.playback.audio.pass.LabSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PureSoundTest {
    @Test
    fun `instalacao nova ja e som puro, sem normalizacao nem economia de dados`() {
        // sem nada salvo, normalização e economia de dados ficam desligadas: nada altera o som
        assertFalse(PureSound.brokenBy(mutablePreferencesOf(), LabSound()))
    }

    @Test
    fun `aplicar som puro desliga tudo que mexe no som e pede qualidade maxima`() {
        val prefs = mutablePreferencesOf(
            AudioNormalizationKey to true,
            SkipSilenceKey to true,
            LowDataModeKey to true,
            TransitionModeKey to TransitionMode.CROSSMIX.name,
            AudioQualityKey to AudioQuality.LOW.name,
        )
        prefs.applyPureSound()
        assertEquals(false, prefs[AudioNormalizationKey])
        assertEquals(false, prefs[SkipSilenceKey])
        assertEquals(false, prefs[LowDataModeKey])
        assertEquals(TransitionMode.OFF.name, prefs[TransitionModeKey])
        assertEquals(AudioQuality.HIGHEST.name, prefs[AudioQualityKey])
        assertEquals(true, prefs[PureSoundKey])
        assertFalse(PureSound.brokenBy(prefs, LabSound()))
    }

    @Test
    fun `qualquer efeito escolhido depois quebra o som puro`() {
        val prefs = mutablePreferencesOf().apply { applyPureSound() }
        assertTrue(PureSound.brokenBy(prefs, LabSound(eq = true)))
        assertTrue(PureSound.brokenBy(prefs, LabSound(reverb = true)))
        prefs[AudioNormalizationKey] = true
        assertTrue(PureSound.brokenBy(prefs, LabSound()))
        prefs[AudioNormalizationKey] = false
        prefs[TransitionModeKey] = TransitionMode.AUTOMIX.name
        assertTrue(PureSound.brokenBy(prefs, LabSound()))
        prefs[TransitionModeKey] = TransitionMode.OFF.name
        prefs[LowDataModeKey] = true
        assertTrue(PureSound.brokenBy(prefs, LabSound()))
    }
}
