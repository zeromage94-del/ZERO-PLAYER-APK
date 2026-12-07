package moe.rukamori.archivetune.playback.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceAudioProfileTest {

    @Test
    fun usbDacDefaultsToPureAudioAndRoundtripsSerialization() {
        val defaults = DeviceAudioProfileMap()
        assertEquals(DeviceAudioProfileMode.PURE_AUDIO, defaults.modeFor(AudioSignalPathState.OutputDeviceKind.USB_DAC))
        assertEquals(DeviceAudioProfileMode.CUSTOM_FX, defaults.modeFor(AudioSignalPathState.OutputDeviceKind.BLUETOOTH))

        val updated = defaults
            .withMode(AudioSignalPathState.OutputDeviceKind.BLUETOOTH, DeviceAudioProfileMode.PURE_AUDIO)
            .withMode(AudioSignalPathState.OutputDeviceKind.SPEAKER, DeviceAudioProfileMode.PURE_AUDIO)

        val restored = DeviceAudioProfileMap.parse(updated.serialize())
        assertEquals(DeviceAudioProfileMode.PURE_AUDIO, restored.modeFor(AudioSignalPathState.OutputDeviceKind.USB_DAC))
        assertEquals(DeviceAudioProfileMode.PURE_AUDIO, restored.modeFor(AudioSignalPathState.OutputDeviceKind.BLUETOOTH))
        assertEquals(DeviceAudioProfileMode.PURE_AUDIO, restored.modeFor(AudioSignalPathState.OutputDeviceKind.SPEAKER))
        assertEquals(DeviceAudioProfileMode.CUSTOM_FX, restored.modeFor(AudioSignalPathState.OutputDeviceKind.WIRED))
    }

    @Test
    fun ignoresMalformedEntriesSafely() {
        val restored = DeviceAudioProfileMap.parse("INVALID=FOO,BLUETOOTH=PURE_AUDIO,BROKEN")
        assertEquals(DeviceAudioProfileMode.PURE_AUDIO, restored.modeFor(AudioSignalPathState.OutputDeviceKind.BLUETOOTH))
        assertEquals(DeviceAudioProfileMode.PURE_AUDIO, restored.modeFor(AudioSignalPathState.OutputDeviceKind.USB_DAC))
    }
}
