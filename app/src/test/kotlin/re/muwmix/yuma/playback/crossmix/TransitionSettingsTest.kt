/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.crossmix

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.constants.AudioOffload
import re.muwmix.yuma.constants.AutomixEnabledKey
import re.muwmix.yuma.constants.CrossfadeEnabledKey
import re.muwmix.yuma.constants.CrossmixLength
import re.muwmix.yuma.constants.CrossmixLengthKey
import re.muwmix.yuma.constants.CrossmixStyleKey
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey

class TransitionSettingsTest {
    @Test
    fun `the saved mode wins over the old switches`() {
        TransitionMode.entries.forEach { mode ->
            val prefs = mutablePreferencesOf(
                TransitionModeKey to mode.name,
                AutomixEnabledKey to true,
                CrossfadeEnabledKey to true,
            )
            assertEquals(mode, prefs.effectiveTransitionMode())
        }
    }

    @Test
    fun `without a valid mode the old switches decide`() {
        assertEquals(TransitionMode.OFF, mutablePreferencesOf().effectiveTransitionMode())
        assertEquals(TransitionMode.CROSSFADE, mutablePreferencesOf(CrossfadeEnabledKey to true).effectiveTransitionMode())
        assertEquals(
            TransitionMode.AUTOMIX,
            mutablePreferencesOf(
                TransitionModeKey to "GONE",
                AutomixEnabledKey to true,
                CrossfadeEnabledKey to true,
            ).effectiveTransitionMode(),
        )
    }

    @Test
    fun `crossfade and automix are the only modes the crossfade engine runs`() {
        fun crossfade(mode: TransitionMode) = mutablePreferencesOf(TransitionModeKey to mode.name).transitionSettings().crossfade
        assertFalse(crossfade(TransitionMode.OFF).enabled)
        assertFalse(crossfade(TransitionMode.CROSSMIX).enabled)
        assertTrue(crossfade(TransitionMode.CROSSFADE).enabled)
        assertFalse(crossfade(TransitionMode.CROSSFADE).automixEnabled)
        assertTrue(crossfade(TransitionMode.AUTOMIX).automixEnabled)
    }

    @Test
    fun `unknown crossmix values fall back to the defaults`() {
        val settings = mutablePreferencesOf(CrossmixLengthKey to "GONE", CrossmixStyleKey to "GONE").transitionSettings().crossmix
        assertEquals(CrossmixLength.MEDIUM, settings.length)
        assertNull(settings.style)
    }

    @Test
    fun `offload only runs with every transition and skip silence off`() {
        assertFalse(mutablePreferencesOf().effectiveAudioOffload())
        assertTrue(mutablePreferencesOf(AudioOffload to true).effectiveAudioOffload())
        assertFalse(mutablePreferencesOf(AudioOffload to true, SkipSilenceKey to true).effectiveAudioOffload())
        assertFalse(mutablePreferencesOf(AudioOffload to true, CrossfadeEnabledKey to true).effectiveAudioOffload())
        TransitionMode.entries.forEach { mode ->
            val prefs = mutablePreferencesOf(AudioOffload to true, TransitionModeKey to mode.name)
            assertEquals(mode.name, mode == TransitionMode.OFF, prefs.effectiveAudioOffload())
        }
    }
}
