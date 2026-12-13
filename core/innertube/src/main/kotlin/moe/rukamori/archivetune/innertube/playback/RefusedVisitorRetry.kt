/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.innertube.playback

import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.rukamori.archivetune.innertube.network.PlaybackAuthState

/**
 * YouTube answers every VISIONOS player request of some visitor ids with 400 FAILED_PRECONDITION, whatever
 * the song. The same request works with another visitor id, so this looks for one and keeps using it.
 * The account's own visitor id is not changed: VISIONOS requests don't carry the account.
 */
internal class RefusedVisitorRetry(
    private val isRefusal: (Throwable) -> Boolean = ::isPreconditionFailure,
    private val newVisitorData: suspend () -> String?,
) {
    private data class Replacement(
        val refused: String?,
        val visitorData: String,
    )

    private val mutex = Mutex()

    @Volatile
    private var replacement: Replacement? = null

    suspend fun <T> run(
        authState: PlaybackAuthState,
        request: suspend (PlaybackAuthState) -> T,
    ): T {
        val first = replacementFor(authState) ?: authState
        val refusal =
            try {
                return request(first)
            } catch (e: Throwable) {
                if (!isRefusal(e)) throw e
                e
            }

        return mutex.withLock {
            // Another song may have found a working visitor id while this one waited.
            replacementFor(authState)?.takeIf { it.visitorData != first.visitorData }?.let { found ->
                try {
                    return@withLock request(found)
                } catch (e: Throwable) {
                    if (!isRefusal(e)) throw e
                }
            }
            repeat(MAX_NEW_VISITORS) {
                val visitorData = newVisitorData()?.takeIf { it.isNotBlank() } ?: throw refusal
                try {
                    val result = request(authState.copy(visitorData = visitorData))
                    replacement = Replacement(refused = authState.visitorData, visitorData = visitorData)
                    return@withLock result
                } catch (e: Throwable) {
                    if (!isRefusal(e)) throw e
                }
            }
            throw refusal
        }
    }

    private fun replacementFor(authState: PlaybackAuthState): PlaybackAuthState? =
        replacement
            ?.takeIf { it.refused == authState.visitorData }
            ?.let { authState.copy(visitorData = it.visitorData) }

    private companion object {
        const val MAX_NEW_VISITORS = 5
    }
}

internal fun isPreconditionFailure(failure: Throwable): Boolean =
    failure is ClientRequestException &&
        failure.response.status == HttpStatusCode.BadRequest &&
        failure.message.contains("FAILED_PRECONDITION")
