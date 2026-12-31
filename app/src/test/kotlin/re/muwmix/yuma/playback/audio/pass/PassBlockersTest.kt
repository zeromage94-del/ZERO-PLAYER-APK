/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import androidx.datastore.preferences.core.mutablePreferencesOf
import io.mockk.every
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import re.muwmix.yuma.audiodsp.AudioLabState
import re.muwmix.yuma.constants.AutomixEnabledKey
import re.muwmix.yuma.constants.CrossfadeEnabledKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.TransitionModeKey

class PassBlockersTest {
    @Test
    fun `every transition mode blocks the pass, and only while it is on`() {
        TransitionMode.entries.forEach { mode ->
            // the old switch says the opposite: the mode decides
            val prefs = mutablePreferencesOf(
                TransitionModeKey to mode.name,
                CrossfadeEnabledKey to (mode == TransitionMode.OFF),
            )
            val expected = if (mode == TransitionMode.OFF) emptySet() else setOf(PassBlocker.TRANSITIONS)
            assertEquals(mode.name, expected, passBlockersOf(prefs, LabSound(), playerVolume = 1f))
        }
    }

    @Test
    fun `clearing turns the transition off and restoring brings the same one back`() {
        val prefs = mutablePreferencesOf(TransitionModeKey to TransitionMode.CROSSMIX.name)
        val saved = Json.encodeToString(PassBlockersBefore.of(prefs, AudioLabState(), 1f))
        prefs.clearPassBlockers()
        assertEquals(emptySet<PassBlocker>(), passBlockersOf(prefs, LabSound(), 1f))
        prefs.restorePassBlockers(Json.decodeFromString<PassBlockersBefore>(saved))
        assertEquals(TransitionMode.CROSSMIX.name, prefs[TransitionModeKey])
    }

    @Test
    fun `the record keeps the effects that were on before clearing`() {
        val lab = AudioLabState().let {
            it.copy(
                eq = it.eq.copy(enabled = true),
                reverb = it.reverb.copy(enabled = true),
                spatial = it.spatial.copy(enabled = true, mono = true),
            )
        }
        val before = PassBlockersBefore.of(mutablePreferencesOf(), lab, 0.5f)
        assertEquals(
            listOf(true, true, true, true, false, false),
            listOf(before.eq, before.reverb, before.spatial, before.mono, before.loudness, before.eightD),
        )
        assertEquals(0.5f, before.playerVolume)
    }

    @Test
    fun `a record saved by an older version leaves the mode alone`() {
        val old = Json.decodeFromString<PassBlockersBefore>(
            """{"normalization":null,"crossfade":null,"skipSilence":null,"eq":false,"reverb":false,"loudness":false,""" +
                """"spatial":false,"mono":false,"eightD":false,"playerVolume":1.0}""",
        )
        assertNull(old.transitionMode)
        val prefs = mutablePreferencesOf(TransitionModeKey to TransitionMode.AUTOMIX.name, AutomixEnabledKey to true)
        prefs.restorePassBlockers(old)
        assertEquals(TransitionMode.AUTOMIX.name, prefs[TransitionModeKey])
    }

    @Test
    fun `speed or pitch change activates SPEED blocker and automix round-trips`() {
        val prefs = mutablePreferencesOf(
            TransitionModeKey to TransitionMode.AUTOMIX.name,
            AutomixEnabledKey to true,
        )
        assertEquals(
            setOf(PassBlocker.TRANSITIONS, PassBlocker.SPEED),
            passBlockersOf(prefs, LabSound(speed = 1.25f, pitch = 1f), playerVolume = 1f),
        )
        val saved = PassBlockersBefore.of(prefs, AudioLabState(), playerVolume = 1f, speed = 1.25f, pitch = 0.9f)
        prefs.clearPassBlockers()
        assertEquals(false, prefs[AutomixEnabledKey])
        prefs.restorePassBlockers(saved)
        assertEquals(true, prefs[AutomixEnabledKey])
        assertEquals(1.25f, saved.speed, 0.001f)
        assertEquals(0.9f, saved.pitch, 0.001f)
    }
}
