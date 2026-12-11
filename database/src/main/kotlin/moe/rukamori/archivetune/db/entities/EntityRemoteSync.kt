package moe.rukamori.archivetune.db.entities

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fire-and-forget remote sync triggered by entity toggles (like/subscribe).
 * Failures (offline, auth, parsing) are logged and never crash the app.
 */
internal object EntityRemoteSync {
    private const val TAG = "EntityRemoteSync"

    private val scope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO +
                CoroutineExceptionHandler { _, throwable -> Log.w(TAG, "Remote sync failed", throwable) },
        )

    fun launch(
        action: String,
        block: suspend () -> Unit,
    ): Job =
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Remote sync '$action' failed", e)
            }
        }
}
