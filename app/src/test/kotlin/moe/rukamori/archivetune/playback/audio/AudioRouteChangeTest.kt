package moe.rukamori.archivetune.playback.audio

import android.media.AudioDeviceInfo
import moe.rukamori.archivetune.playback.EqSettings
import moe.rukamori.archivetune.playback.audio.AudioOutputs.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRouteChangeTest {
    private val flat =
        EqSettings(
            enabled = false,
            bandLevelsMb = emptyList(),
            outputGainEnabled = false,
            outputGainMb = 0,
            bassBoostEnabled = false,
            bassBoostStrength = 0,
            virtualizerEnabled = false,
            virtualizerStrength = 0,
        )

    @Test
    fun bluetoothBurstNeverReappliesTheSamePreferredDevice() {
        val gate = PreferredDeviceGate<Any>()
        val player = Any()
        // Sem saída escolhida: A2DP, SCO e BLE chegando não podem tocar no player.
        repeat(3) { assertFalse(gate.shouldApply(player, null)) }
        assertTrue(gate.shouldApply(player, 7))
        assertFalse(gate.shouldApply(player, 7))
        assertTrue(gate.shouldApply(player, null))
        assertFalse(gate.shouldApply(player, null))
        // Um player criado depois ainda recebe a saída escolhida.
        assertTrue(gate.shouldApply(player, 9))
        assertTrue(gate.shouldApply(Any(), 9))
    }

    @Test
    fun effectsAreReboundOnlyWhenSomeEffectIsInUse() {
        fun rebind(
            settings: EqSettings,
            opened: Boolean = true,
            pure: Boolean = false,
            internalEq: Boolean = false,
        ) = shouldRebindEffectsAfterRouteChange(opened, pure, internalEq, settings)

        assertFalse(rebind(flat))
        assertTrue(rebind(flat.copy(enabled = true)))
        assertTrue(rebind(flat.copy(bassBoostEnabled = true)))
        assertTrue(rebind(flat.copy(virtualizerEnabled = true)))
        assertTrue(rebind(flat.copy(outputGainEnabled = true)))
        assertFalse(rebind(flat.copy(enabled = true), pure = true))
        assertFalse(rebind(flat.copy(enabled = true), internalEq = true))
        assertFalse(rebind(flat.copy(enabled = true), opened = false))
    }

    @Test
    fun movingToBluetoothKeepsTheRateInUse() {
        assertEquals(48_000, fixedRateFor(Kind.PHONE, resampler = true, systemRate = 48_000, current = null))
        assertEquals(48_000, fixedRateFor(Kind.BLUETOOTH, resampler = true, systemRate = 48_000, current = 48_000))
        assertNull(fixedRateFor(Kind.BLUETOOTH, resampler = true, systemRate = 48_000, current = null))
        assertNull(fixedRateFor(Kind.BLUETOOTH, resampler = false, systemRate = 48_000, current = 48_000))
    }

    @Test
    fun usbDacNeverGetsAFixedRate() {
        assertNull(fixedRateFor(Kind.USB, resampler = true, systemRate = 48_000, current = 48_000))
        assertNull(fixedRateFor(Kind.HDMI, resampler = true, systemRate = 48_000, current = 48_000))
        assertNull(fixedRateFor(null, resampler = true, systemRate = 48_000, current = 48_000))
    }

    @Test
    fun callChannelIsNotAMusicOutput() {
        assertNull(AudioOutputs.kindOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertEquals(Kind.BLUETOOTH, AudioOutputs.kindOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
    }
}
