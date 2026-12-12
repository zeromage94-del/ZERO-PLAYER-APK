/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.host

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.rukamori.archivetune.extensions.SilentHandler
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

internal const val WIDGET_UPDATE_DEBOUNCE_MS = 250L
internal const val WIDGET_PROGRESS_INTERVAL_MS = 15_000L
private const val MIN_VISIBLE_PROGRESS = 0.01f
private const val MAX_PALETTE_SIDE_PX = 128

/**
 * Runs [push] some time after it is asked for. The requests that arrive meanwhile become one, and a
 * push that has started always ends before the next: cancelling it half way would cancel the Glance
 * session that is drawing the widget.
 */
internal class WidgetUpdateQueue(
    private val scope: CoroutineScope,
    private val debounceMs: Long = WIDGET_UPDATE_DEBOUNCE_MS,
    private val push: suspend () -> Unit,
) {
    private val mutex = Mutex()
    private val requested = AtomicBoolean(false)

    fun request() {
        if (!requested.compareAndSet(false, true)) return
        scope.launch(SilentHandler) {
            delay(debounceMs)
            mutex.withLock {
                requested.set(false)
                push()
            }
        }
    }

    /** Runs [block] when no push is running. */
    suspend fun exclusive(block: suspend () -> Unit) = mutex.withLock { block() }
}

/** The bar of a widget only has to move when someone can see it and it moved enough to notice. */
internal fun shouldPushWidgetProgress(
    installed: Boolean,
    interactive: Boolean,
    shown: Float,
    current: Float,
): Boolean = installed && interactive && isVisibleWidgetProgress(shown, current)

internal fun isVisibleWidgetProgress(
    shown: Float,
    current: Float,
): Boolean = abs(current - shown) >= MIN_VISIBLE_PROGRESS

/** Power of two that brings the longest side of a cover down to what the palette needs. */
internal fun paletteSampleSize(
    width: Int,
    height: Int,
    maxSide: Int = MAX_PALETTE_SIDE_PX,
): Int {
    var sample = 1
    while (maxOf(width, height) / sample > maxSide) sample *= 2
    return sample
}

/** Cover of a song ready for the widgets: the file they read and the color taken from it. */
internal data class WidgetCover(
    val file: File,
    val dominantColor: Int?,
)

/** Remembers the last covers, so that play, pause and seek do not prepare the same one again. */
internal class WidgetCoverCache(
    private val maxEntries: Int = 8,
    private val load: suspend (String) -> WidgetCover?,
) {
    private val covers = LinkedHashMap<String, WidgetCover>(maxEntries, 0.75f, true)

    suspend fun get(uri: String): WidgetCover? {
        covers[uri]?.let { if (it.file.exists()) return it else covers.remove(uri) }
        // A cover that could not be loaded is tried again on the next update.
        val cover = load(uri) ?: return null
        covers[uri] = cover
        while (covers.size > maxEntries) covers.remove(covers.keys.first())
        return cover
    }
}
