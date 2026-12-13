/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.recovery

internal class PlaybackStreamRecoveryTracker {
    private var attemptedMediaId: String? = null
    private var refusedStreamMediaId: String? = null
    private var refusedStreamRetries = 0

    fun registerRetryAttempt(mediaId: String): Boolean {
        if (attemptedMediaId == mediaId) return false
        attemptedMediaId = mediaId
        return true
    }

    /** Each refused stream rules out one more client, so another attempt asks a different one. */
    fun registerRefusedStreamRetry(mediaId: String): Boolean {
        if (refusedStreamMediaId != mediaId) {
            refusedStreamMediaId = mediaId
            refusedStreamRetries = 0
        }
        if (refusedStreamRetries >= MAX_REFUSED_STREAM_RETRIES) return false
        refusedStreamRetries++
        return true
    }

    fun onPlaybackRecovered(mediaId: String?) {
        if (mediaId != null && attemptedMediaId == mediaId) {
            attemptedMediaId = null
        }
        if (mediaId != null && refusedStreamMediaId == mediaId) {
            refusedStreamMediaId = null
        }
    }

    fun onMediaItemChanged(currentMediaId: String?) {
        if (attemptedMediaId != currentMediaId) {
            attemptedMediaId = null
        }
        if (refusedStreamMediaId != currentMediaId) {
            refusedStreamMediaId = null
        }
    }

    private companion object {
        const val MAX_REFUSED_STREAM_RETRIES = 3
    }
}
