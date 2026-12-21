/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import android.media.AudioDeviceInfo
import android.os.Build
import java.nio.ByteBuffer

internal class ExclusivePass private constructor(
    handle: Long,
    override val sampleRate: Int,
    override val channels: Int,
    override val bits: Int,
    override val deviceName: String,
) : PassTransport {

    private val native = NativeHandle(handle)

    override val capacityFrames: Long = PassNative.exclusiveCapacity(handle).toLong()

    override fun write(buffer: ByteBuffer): Int {
        val taken = call { handle -> PassNative.exclusiveWrite(handle, buffer, buffer.position(), buffer.remaining()) }
        buffer.position(buffer.position() + taken)
        return taken
    }

    override fun play() = call { handle -> PassNative.exclusivePlay(handle, true) }

    override fun pause() = call { handle -> PassNative.exclusivePlay(handle, false) }

    override fun flush() = call { handle -> PassNative.exclusiveFlush(handle) }

    override fun playedFrames(): Long = call { handle -> PassNative.exclusivePlayed(handle) }

    override fun release() {
        val handle = native.take()
        if (handle != 0L) PassNative.exclusiveClose(handle)
    }

    private inline fun <T> call(block: (Long) -> T): T = native.use(closed = { throw PassFailure("the output is closed") }) { handle ->
        try {
            block(handle)
        } catch (error: IllegalStateException) {
            throw PassFailure(error.message ?: "the output went away", error)
        }
    }

    companion object {
        fun containerFor(sourceBits: Int): Int? = when {
            sourceBits <= 16 -> 16
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> null
            sourceBits <= 24 -> 24
            else -> 32
        }

        fun open(device: AudioDeviceInfo, rate: Int, channels: Int, sourceBits: Int): ExclusivePass {
            if (!PassNative.loaded) throw PassFailure("the native part didn't load")
            val bits = containerFor(sourceBits) ?: throw PassFailure("this android only opens 16-bit exclusively")
            val handle = try {
                PassNative.exclusiveOpen(rate, channels, bits, device.id)
            } catch (error: IllegalStateException) {
                throw PassFailure(error.message ?: "no exclusive output", error)
            }
            val name = device.productName?.toString()?.removePrefix("USB-Audio - ")?.trim().orEmpty().ifEmpty { "DAC" }
            return ExclusivePass(handle, rate, channels, bits, name)
        }
    }
}
