package re.muwmix.yuma.playback.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioRouteDiagnosticsTest {
    @Test
    fun `detects Android mixer resampling honestly when source differs from output`() {
        val snap = AudioRouteDiagnostics.buildSnapshot(
            sourceMime = "audio/flac",
            sourceSampleRateHz = 96_000,
            sourceBitDepth = 24,
            dspActive = false,
            activeDevice = AudioOutputs.Device(
                id = 1,
                type = 2,
                name = "Speaker",
                kind = AudioOutputs.Kind.PHONE,
                isActive = true,
                isChosen = false,
                maxSampleRate = 48_000,
            ),
            mixer = null,
            bluetoothState = BluetoothCodecWatcher.State.None,
        )
        assertTrue(snap.isPureBypass)
        assertTrue(snap.sourceLabel.contains("24-bit"))
        assertTrue(snap.sourceLabel.contains("96 kHz"))
        assertNotNull(snap.resampleWarning)
        assertTrue(snap.resampleWarning!!.contains("48 kHz"))
    }

    @Test
    fun `reports clean Bit-Exact USB DAC path without resample warning`() {
        val snap = AudioRouteDiagnostics.buildSnapshot(
            sourceMime = "audio/flac",
            sourceSampleRateHz = 96_000,
            sourceBitDepth = 24,
            dspActive = false,
            activeDevice = AudioOutputs.Device(
                id = 9,
                type = 22,
                name = "FiiO KA13",
                kind = AudioOutputs.Kind.USB,
                isActive = true,
                isChosen = true,
                maxSampleRate = 384_000,
            ),
            mixer = AudioOutputs.Mixer(
                deviceName = "FiiO KA13",
                sampleRate = 96_000,
                encoding = 21,
                bitPerfect = true,
            ),
            bluetoothState = BluetoothCodecWatcher.State.None,
        )
        assertTrue(snap.outputLabel.contains("USB DAC"))
        assertTrue(snap.outputLabel.contains("Bit-Exact"))
        assertNull(snap.resampleWarning)
    }

    @Test
    fun `reports DSP active when equalizer or effects are enabled`() {
        val snap = AudioRouteDiagnostics.buildSnapshot(
            sourceMime = "audio/mpeg",
            sourceSampleRateHz = 44_100,
            sourceBitDepth = 16,
            dspActive = true,
            activeDevice = null,
            mixer = null,
            bluetoothState = BluetoothCodecWatcher.State.LeAudio("Galaxy Buds"),
        )
        assertFalse(snap.isPureBypass)
        assertTrue(snap.processingLabel.contains("DSP"))
    }

    @Test
    fun `bluetooth uses negotiated A2DP codec rate instead of inflated AudioDeviceInfo maxSampleRate`() {
        val snap = AudioRouteDiagnostics.buildSnapshot(
            sourceMime = "audio/flac",
            sourceSampleRateHz = 96_000,
            sourceBitDepth = 24,
            dspActive = false,
            activeDevice = AudioOutputs.Device(
                id = 5,
                type = 8,
                name = "HUAWEI FreeClip 2",
                kind = AudioOutputs.Kind.BLUETOOTH,
                isActive = true,
                isChosen = false,
                maxSampleRate = 96_000,
            ),
            mixer = null,
            bluetoothState = BluetoothCodecWatcher.State.Known(
                device = "HUAWEI FreeClip 2",
                codec = BluetoothCodec(
                    name = "AAC",
                    sampleRate = 44_100,
                    bits = 16,
                    ldac = null,
                    alternatives = listOf("SBC"),
                ),
            ),
        )
        assertTrue(snap.outputLabel.contains("Bluetooth (AAC)"))
        assertTrue(snap.outputLabel.contains("44.1 kHz"))
        assertNotNull(snap.resampleWarning)
        assertTrue(snap.resampleWarning!!.contains("44.1 kHz"))
    }
}
