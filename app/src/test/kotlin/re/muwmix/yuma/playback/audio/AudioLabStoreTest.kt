/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.audiodsp.AudioLabEqSettings
import re.muwmix.yuma.audiodsp.AudioLabState
import re.muwmix.yuma.car.CarAudioProfiles
import re.muwmix.yuma.constants.AudioLabStateJsonKey
import re.muwmix.yuma.playback.audio.pass.SilencedByOutput
import re.muwmix.yuma.playback.audio.pass.clearPassBlockers

class AudioLabStoreTest {
    private val ownBands = List(10) { it.toFloat() }
    private val ownEq = AudioLabEqSettings(enabled = true, presetId = "custom", bandGainsDb = ownBands)
    private val equalizer = EqualizerService()

    /** A leitura só termina quando [gate] abre, como um DataStore lento na abertura do app. */
    private class SlowDataStore(private val prefs: Preferences, private val gate: CompletableDeferred<Unit>) :
        DataStore<Preferences> {
        override val data: Flow<Preferences> = flow {
            gate.await()
            emit(prefs)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = transform(prefs)
    }

    private fun store(gate: CompletableDeferred<Unit> = CompletableDeferred(Unit)) = AudioLabStore(
        SlowDataStore(mutablePreferencesOf(AudioLabStateJsonKey to AudioLabStateCodec.encode(AudioLabState(eq = ownEq))), gate),
        equalizer,
        AudioFxService(),
    )

    @Test
    fun `a headphone curve applied after the saved state gives the own eq back`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val store = store(gate)
        assertFalse(store.state.value.eq.enabled)
        gate.complete(Unit)
        store.awaitState()
        store.applyCarProfile(CarAudioProfiles.HuaweiFreeClip2, "FreeClip 2")
        assertEquals(CarAudioProfiles.HuaweiFreeClip2.gainsDb, store.state.value.eq.bandGainsDb)
        assertEquals(ownEq, store.ownState.eq)
        store.applyCarProfile(null)
        assertEquals(ownEq, store.state.value.eq)
    }

    @Test
    fun `turning everything off ends the curve, and disconnecting does not bring an eq back`() = runBlocking {
        val store = store()
        store.awaitState()
        store.applyCarProfile(CarAudioProfiles.HuaweiFreeClip2, "FreeClip 2")
        assertTrue(equalizer.isEnabled())

        store.clearPassBlockers()
        assertNull(store.activeCarProfile.value)
        assertEquals("FreeClip 2", store.connectedCarName.value)
        assertEquals(ownEq.copy(enabled = false), store.state.value.eq)
        assertFalse(equalizer.isEnabled())

        store.applyCarProfile(null)
        assertFalse(store.state.value.eq.enabled)
        assertFalse(equalizer.isEnabled())
    }

    @Test
    fun `effects given back during a headphone curve survive the disconnection`() = runBlocking {
        val store = store()
        store.awaitState()
        val silenced = SilencedByOutput.of(mutablePreferencesOf(), store.ownState)
        store.clearPassBlockers()
        store.applyCarProfile(CarAudioProfiles.HuaweiFreeClip2, "FreeClip 2")
        store.giveBack(silenced)
        assertEquals(CarAudioProfiles.HuaweiFreeClip2.gainsDb, store.state.value.eq.bandGainsDb)
        store.applyCarProfile(null)
        assertEquals(ownEq, store.state.value.eq)
    }

    @Test
    fun `updating a custom headphone curve with the same profile id applies the new gains immediately`() = runBlocking {
        val store = store()
        store.awaitState()
        val first = CarAudioProfiles.SavedDeviceEqCurve("FreeClip 2", -4.5f, listOf(4f, 3f, 2f, 1f, 0f, 0f, 1f, 1f, 0f, 0f))
            .toProfile("AA:BB:CC:DD:EE:FF", "FreeClip 2")
        val updated = CarAudioProfiles.SavedDeviceEqCurve("FreeClip 2", -3.0f, listOf(2f, 2f, 1f, 0f, 0f, 0f, 2f, 2f, 1f, 0f))
            .toProfile("AA:BB:CC:DD:EE:FF", "FreeClip 2")
        assertEquals(first.id, updated.id)

        store.applyCarProfile(first, null)
        assertEquals(first.gainsDb, store.state.value.eq.bandGainsDb)

        store.applyCarProfile(updated, null)
        assertEquals(updated.gainsDb, store.state.value.eq.bandGainsDb)
        assertEquals(updated.preampDb, store.state.value.eq.preampDb, 0.001f)
    }
}
