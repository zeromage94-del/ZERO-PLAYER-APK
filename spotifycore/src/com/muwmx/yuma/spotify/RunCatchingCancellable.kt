/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * [runCatching] for suspending work: when the caller itself was cancelled, the cancellation goes on instead of
 * turning into a failed [Result]. One that comes from elsewhere (a closed client) is still an ordinary failure.
 */
internal suspend inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: Throwable) {
        if (e is CancellationException) currentCoroutineContext().ensureActive()
        Result.failure(e)
    }
