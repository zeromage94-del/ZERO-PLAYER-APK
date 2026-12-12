package moe.rukamori.archivetune.playback.audio.pass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UsbDacVolumeTest {

    private fun uac1(minDb: Int, maxDb: Int, curDb: Int = 0) = UsbTransfer { type, request, _, _, data ->
        if (type != 0xa1) return@UsbTransfer data.size
        val value = when (request) {
            0x81 -> curDb * 256
            0x82 -> minDb * 256
            0x83 -> maxDb * 256
            0x84 -> 256
            else -> return@UsbTransfer -1
        }
        data[0] = value.toByte()
        data[1] = (value shr 8).toByte()
        2
    }

    private val unit = UsbAudioDescriptors.VolumeUnit(controlInterface = 0, unitId = 2, uac2 = false, channels = listOf(1, 2))

    @Test
    fun minus36DbFloor_isAccepted() {
        val volume = UsbDacVolume.open(uac1(minDb = -36, maxDb = 0), unit)
        assertNotNull(volume)
        assertEquals(-36.0, volume!!.minDb, 0.001)
    }

    @Test
    fun invalidRange_returnsNull() {
        assertNull(UsbDacVolume.open(uac1(minDb = 0, maxDb = -10), unit))
    }
}
