package moe.rukamori.archivetune.download

/** Keeps at least [intervalMs] between updates. Not thread-safe: use it from a single thread. */
internal class UpdateThrottle(
    private val intervalMs: Long,
) {
    private var lastUpdateMs: Long? = null

    /** Milliseconds left until the next update is allowed; 0 when it can happen at [nowMs]. */
    fun delayFrom(nowMs: Long): Long = lastUpdateMs?.let { (it + intervalMs - nowMs).coerceIn(0L, intervalMs) } ?: 0L

    fun onUpdated(nowMs: Long) {
        lastUpdateMs = nowMs
    }
}
