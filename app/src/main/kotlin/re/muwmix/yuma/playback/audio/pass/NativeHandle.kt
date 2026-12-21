/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.audio.pass

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * A pointer owned by the native side. Calls share the read lock; [take] waits for the ones already inside and zeroes the
 * pointer before anyone deletes it, so no thread can hand a freed pointer to JNI.
 */
internal class NativeHandle(initial: Long) {

    private val value = AtomicLong(initial)
    private val lock = ReentrantReadWriteLock()

    /** Runs [block] with the live pointer, or [closed] once it was taken. */
    inline fun <T> use(closed: () -> T, block: (Long) -> T): T = lock.read {
        val handle = value.get()
        if (handle == 0L) closed() else block(handle)
    }

    /** The pointer, exactly once: whoever gets a non-zero value is the one who has to close it. */
    fun take(): Long = lock.write { value.getAndSet(0L) }
}
