/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import java.nio.ByteBuffer

internal class UsbPass private constructor(
    private val connection: UsbDeviceConnection,
    handle: Long,
    val usbDeviceId: Int,
    override val deviceName: String,
    plan: UsbAudioDescriptors.Plan,
    unit: UsbAudioDescriptors.VolumeUnit?,
    rememberedDb: Double?,
) : PassTransport {

    private val native = NativeHandle(handle)

    override val sampleRate = plan.rate
    override val channels = plan.channels
    override val bits = plan.subslot * 8
    val validBits = plan.bitResolution
    override val capacityFrames: Long = PassNative.usbCapacity(handle).toLong()

    private val transfer = UsbTransfer { type, request, value, index, data ->
        native.use(closed = { -1 }) { live -> PassNative.usbControl(live, type, request, value, index, data) }
    }

    val volume: UsbDacVolume? = unit?.let { runCatching { UsbDacVolume.open(transfer, it) }.getOrNull() }?.also { v ->
        rememberedDb?.let { db -> v.set(transfer, minOf(db, v.originalDb)) }
    }

    @Volatile private var unplugged = false

    @Synchronized
    fun setVolume(db: Double): Double? = volume?.set(transfer, db)

    fun markUnplugged() {
        unplugged = true
    }

    override fun write(buffer: ByteBuffer): Int {
        val taken = call { handle -> PassNative.usbWrite(handle, buffer, buffer.position(), buffer.remaining()) }
        buffer.position(buffer.position() + taken)
        return taken
    }

    override fun play() = call { handle -> PassNative.usbPlay(handle, true) }

    override fun pause() = call { handle -> PassNative.usbPlay(handle, false) }

    override fun flush() = call { handle -> PassNative.usbFlush(handle) }

    override fun playedFrames(): Long = call { handle -> PassNative.usbPlayed(handle) }

    @Synchronized
    override fun release() {
        // the dac's own volume goes back while the pointer is still live; after a first release the transfer is a no-op
        if (!unplugged) runCatching { volume?.restore(transfer) }
        val handle = native.take()
        if (handle == 0L) return
        PassNative.usbClose(handle)
        runCatching { connection.close() }
    }

    private inline fun <T> call(block: (Long) -> T): T = native.use(closed = { throw PassFailure("the dac is closed") }) { handle ->
        if (unplugged) throw PassFailure("the dac was unplugged")
        try {
            block(handle)
        } catch (error: IllegalStateException) {
            throw PassFailure(error.message ?: "the dac stopped", error)
        }
    }

    companion object {
        fun open(
            usb: UsbManager,
            device: UsbDevice,
            dac: UsbAudioDescriptors.Dac,
            rate: Int,
            channels: Int,
            sourceBits: Int,
            allowFixedVolume: Boolean,
            rememberedDb: Double?,
        ): UsbPass {
            if (!PassNative.loaded) throw PassFailure("the native part didn't load")
            val plans = UsbAudioDescriptors.plans(dac, rate, channels, sourceBits).take(16)
            if (plans.isEmpty()) throw PassFailure("the dac has no setting for $rate Hz ${sourceBits}-bit")
            if (dac.volume == null && !allowFixedVolume) throw PassFailure("the dac has no volume of its own")
            val connection = usb.openDevice(device) ?: throw PassFailure("android wouldn't open the dac")
            val handle = try {
                PassNative.usbOpen(connection.fileDescriptor, encode(plans), dac.bcdUsb)
            } catch (error: IllegalStateException) {
                connection.close()
                throw PassFailure(error.message ?: "the dac wouldn't start", error)
            }
            val plan = plans[PassNative.usbChosen(handle)]
            val name = device.productName?.trim()?.takeIf { it.isNotEmpty() } ?: "USB DAC"
            val pass = UsbPass(connection, handle, device.deviceId, name, plan, dac.volume, rememberedDb)
            if (pass.volume == null && !allowFixedVolume) {
                pass.release()
                throw PassFailure("the dac's volume couldn't be turned down first")
            }
            return pass
        }

        private fun encode(plans: List<UsbAudioDescriptors.Plan>): IntArray = plans.flatMap { p ->
            listOf(
                p.controlInterface, p.streamingInterface, p.alt, if (p.uac2) 1 else 0, p.clockId, p.selectorId, p.selectorPin,
                p.endpoint, p.endpointAttributes, p.maxPacket, p.interval, if (p.rateControl) 1 else 0,
                p.feedbackEndpoint, p.feedbackMaxPacket, p.rate, p.channels, p.subslot, p.bitResolution,
            )
        }.toIntArray()
    }
}
