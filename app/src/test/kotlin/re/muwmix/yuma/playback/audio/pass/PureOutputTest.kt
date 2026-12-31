/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.audiodsp.AudioLabEqSettings
import re.muwmix.yuma.audiodsp.AudioLabState
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.constants.CrossfadeEnabledKey
import re.muwmix.yuma.constants.DeviceAudioRestoreKey
import re.muwmix.yuma.constants.EqualizerEnabledKey
import re.muwmix.yuma.constants.HiResOutputKey
import re.muwmix.yuma.constants.PureSoundKey
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey

class PureOutputTest {
    private val bands = List(10) { it.toFloat() }
    private val lab = AudioLabState(eq = AudioLabEqSettings(enabled = true, presetId = "custom", bandGainsDb = bands))
    private val labOff = lab.copy(eq = lab.eq.copy(enabled = false))

    private fun prefs() = mutablePreferencesOf(
        PureSoundKey to false,
        AudioNormalizationKey to true,
        TransitionModeKey to TransitionMode.CROSSFADE.name,
        CrossfadeEnabledKey to true,
        HiResOutputKey to false,
        EqualizerEnabledKey to true,
    )

    private fun assertSilenced(prefs: MutablePreferences) {
        assertEquals(false, prefs[AudioNormalizationKey])
        assertEquals(TransitionMode.OFF.name, prefs[TransitionModeKey])
        assertEquals(false, prefs[EqualizerEnabledKey])
        assertEquals(true, prefs[HiResOutputKey])
    }

    private fun assertGivenBack(prefs: MutablePreferences) {
        assertEquals(true, prefs[AudioNormalizationKey])
        assertEquals(TransitionMode.CROSSFADE.name, prefs[TransitionModeKey])
        assertEquals(true, prefs[CrossfadeEnabledKey])
        assertEquals(true, prefs[EqualizerEnabledKey])
        assertEquals(false, prefs[HiResOutputKey])
        assertNull(prefs[DeviceAudioRestoreKey])
    }

    @Test
    fun `leaving the output gives back everything it turned off, bands included`() {
        val prefs = prefs()
        prefs.enterPureOutput(lab)
        assertSilenced(prefs)
        assertEquals(lab, prefs.leavePureOutput()!!.giveBackTo(labOff))
        assertGivenBack(prefs)
    }

    @Test
    fun `a restart with the output still connected does not lose the record`() {
        val prefs = prefs()
        prefs.enterPureOutput(lab)
        prefs.enterPureOutput(labOff)
        assertSilenced(prefs)
        assertTrue(prefs.leavePureOutput()!!.giveBackTo(labOff).eq.enabled)
        assertGivenBack(prefs)
    }

    @Test
    fun `nothing comes back while pure sound is on`() {
        val prefs = prefs()
        prefs.enterPureOutput(lab)
        prefs[PureSoundKey] = true
        assertNull(prefs.leavePureOutput())
        assertSilenced(prefs)
        assertNull(prefs[DeviceAudioRestoreKey])
    }

    @Test
    fun `what was turned on during the output stays on`() {
        val prefs = mutablePreferencesOf(PureSoundKey to false)
        prefs.enterPureOutput(labOff)
        prefs[TransitionModeKey] = TransitionMode.CROSSMIX.name
        val silenced = prefs.leavePureOutput()
        assertNotNull(silenced)
        assertEquals(TransitionMode.CROSSMIX.name, prefs[TransitionModeKey])
        assertTrue(silenced!!.giveBackTo(lab).eq.enabled)
        assertFalse(silenced.giveBackTo(labOff).eq.enabled)
    }

    @Test
    fun `leaving without a record changes nothing`() {
        val prefs = prefs()
        assertNull(prefs.leavePureOutput())
        assertGivenBack(prefs)
    }

    @Test
    fun `pure output silences and restores skip silence`() {
        val prefs = mutablePreferencesOf(PureSoundKey to false, SkipSilenceKey to true)
        prefs.enterPureOutput(labOff)
        assertEquals(false, prefs[SkipSilenceKey])
        assertNotNull(prefs.leavePureOutput())
        assertEquals(true, prefs[SkipSilenceKey])
    }
}
