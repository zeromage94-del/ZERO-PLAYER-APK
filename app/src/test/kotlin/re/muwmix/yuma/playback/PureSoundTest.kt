package re.muwmix.yuma.playback

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.AudioQualityKey
import re.muwmix.yuma.constants.CarEqAutoEnabledKey
import re.muwmix.yuma.constants.EqualizerBassBoostEnabledKey
import re.muwmix.yuma.constants.EqualizerEnabledKey
import re.muwmix.yuma.constants.EqualizerOutputGainEnabledKey
import re.muwmix.yuma.constants.EqualizerVirtualizerEnabledKey
import re.muwmix.yuma.constants.HiResOutputKey
import re.muwmix.yuma.constants.LowDataModeKey
import re.muwmix.yuma.constants.PureSoundKey
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey
import re.muwmix.yuma.playback.audio.PureSound
import re.muwmix.yuma.playback.audio.applyPureSound
import re.muwmix.yuma.playback.audio.pass.LabSound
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

    @Test
    fun `instalacao nova e som puro entregam 24-bit sem truncar`() {
        assertTrue(PureSound.hiResAllowed(mutablePreferencesOf(), LabSound(), labBypassed = false))
        val prefs = mutablePreferencesOf(HiResOutputKey to false)
        assertFalse(PureSound.hiResAllowed(prefs, LabSound(), labBypassed = false))
        prefs.applyPureSound()
        assertTrue(PureSound.hiResAllowed(prefs, LabSound(), labBypassed = false))
    }

    @Test
    fun `processamento que so existe em 16-bit desliga a saida hi-res`() {
        fun allowed(lab: LabSound = LabSound(), bypassed: Boolean = false, vararg prefs: Preferences.Pair<*>) =
            PureSound.hiResAllowed(mutablePreferencesOf(*prefs), lab, bypassed)

        assertFalse(allowed(LabSound(eq = true)))
        assertFalse(allowed(LabSound(reverb = true)))
        assertFalse(allowed(prefs = arrayOf(SkipSilenceKey to true)))
        TransitionMode.entries.filter { it != TransitionMode.OFF }.forEach {
            assertFalse(it.name, allowed(prefs = arrayOf(TransitionModeKey to it.name)))
        }
        // EQ em bypass não processa; normalização é ganho do AudioTrack e funciona em float
        assertTrue(allowed(LabSound(eq = true), bypassed = true))
        assertTrue(allowed(prefs = arrayOf(AudioNormalizationKey to true)))
    }

    @Test
    fun `o equalizador do menu do player quebra o som puro e o som puro o desliga`() {
        listOf(
            EqualizerEnabledKey,
            EqualizerBassBoostEnabledKey,
            EqualizerVirtualizerEnabledKey,
            EqualizerOutputGainEnabledKey,
        ).forEach { key ->
            val prefs = mutablePreferencesOf().apply { applyPureSound() }
            assertFalse(key.name, PureSound.brokenBy(prefs, LabSound()))
            prefs[key] = true
            assertTrue(key.name, PureSound.brokenBy(prefs, LabSound()))
            // efeito do Android age sobre a sessão, não nos processadores: a saída segue em 24-bit
            assertTrue(key.name, PureSound.hiResAllowed(prefs, LabSound(), labBypassed = false))
            prefs.applyPureSound()
            assertEquals(key.name, false, prefs[key])
        }
    }

    @Test
    fun `conectar fone ou carro so aplica curva com o som puro desligado`() {
        assertFalse(PureSound.autoEqAllowed(mutablePreferencesOf()))
        assertFalse(PureSound.autoEqAllowed(mutablePreferencesOf(PureSoundKey to true, CarEqAutoEnabledKey to true)))
        assertTrue(PureSound.autoEqAllowed(mutablePreferencesOf(PureSoundKey to false)))
        assertFalse(PureSound.autoEqAllowed(mutablePreferencesOf(PureSoundKey to false, CarEqAutoEnabledKey to false)))
    }
}
