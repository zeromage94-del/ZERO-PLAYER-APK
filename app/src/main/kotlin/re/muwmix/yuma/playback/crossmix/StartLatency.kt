/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.crossmix

import kotlin.math.roundToLong

private const val MIN_START_LATENCY_MS = 0L
private const val MAX_START_LATENCY_MS = 800L

/** Learnt latency as it is written to the preferences; null when the reading is not a number. */
internal fun startLatencyToStore(ms: Double): Long? =
    if (ms.isFinite()) ms.roundToLong().coerceIn(MIN_START_LATENCY_MS, MAX_START_LATENCY_MS) else null

/** Stored latency as the director uses it; null while nothing has been learnt. */
internal fun startLatencyFromStore(stored: Long?): Double? =
    stored?.coerceIn(MIN_START_LATENCY_MS, MAX_START_LATENCY_MS)?.toDouble()
