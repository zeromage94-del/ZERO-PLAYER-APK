/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.car

import android.bluetooth.BluetoothClass
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarModeTest {
    private val car = "AA:BB:CC:DD:EE:01"
    private val headset = "AA:BB:CC:DD:EE:02"

    @After
    fun tearDown() = CarMode.close()

    @Test
    fun `without a chosen device only car audio and hands-free kits count as the car`() {
        assertTrue(isCarDevice(car, BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, emptySet()))
        assertTrue(isCarDevice(car, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE, emptySet()))
        assertFalse(isCarDevice(headset, BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES, emptySet()))
        assertFalse(isCarDevice(headset, BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET, emptySet()))
        assertFalse(isCarDevice(car, null, emptySet()))
    }

    @Test
    fun `a chosen device is the only one that counts`() {
        assertTrue(isCarDevice(car, null, setOf(car)))
        assertFalse(isCarDevice(headset, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE, setOf(car)))
        assertFalse(isCarDevice(null, BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, setOf(car)))
    }

    @Test
    fun `disconnecting closes only the screen the car opened`() {
        CarMode.onCarConnected()
        CarMode.onCarDisconnected()
        assertFalse(CarMode.isOpen.value)

        CarMode.open()
        CarMode.onCarConnected()
        CarMode.onCarDisconnected()
        assertTrue(CarMode.isOpen.value)
    }
}
