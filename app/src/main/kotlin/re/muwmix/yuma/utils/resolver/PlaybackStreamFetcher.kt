/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils.resolver

import android.net.ConnectivityManager
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.PlayerStreamClient
import re.muwmix.yuma.innertube.network.PlaybackAuthState
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.response.PlayerResponse
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.YTPlayerUtils.BotDetectionPlaybackException
import re.muwmix.yuma.utils.YTPlayerUtils.LoginRequiredForPlaybackException
import re.muwmix.yuma.utils.YTPlayerUtils.PlaybackData
import re.muwmix.yuma.utils.resolver.fetcher.PlaybackFallbackLadderResolver
import re.muwmix.yuma.utils.resolver.fetcher.PlaybackMetadataFetcher
import timber.log.Timber

object PlaybackStreamFetcher {
    private const val logTag = "PlaybackStreamFetcher"
    private val inFlightRequests = ConcurrentHashMap<String, CompletableDeferred<Result<PlaybackData>>>()

    /**
     * Custom player response intended to use for playback.
     * Metadata like audioConfig and videoDetails are from [PlaybackClientSelector.MAIN_CLIENT].
     * Format & stream can be from [PlaybackClientSelector.MAIN_CLIENT] or [PlaybackClientSelector.STREAM_FALLBACK_CLIENTS].
     */
    suspend fun playerResponseForPlayback(
        videoId: String,
        playlistId: String? = null,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        preferredStreamClient: PlayerStreamClient = PlayerStreamClient.ANDROID_VR,
        // if provided, this preference overrides ConnectivityManager.isActiveNetworkMetered
        networkMetered: Boolean? = null,
        pinnedFormat: PinnedStreamFormat? = null,
        allowVisionOs: Boolean = true,
    ): Result<PlaybackData> {
        val coalesceKey = "$videoId:$audioQuality:$preferredStreamClient:$networkMetered:${pinnedFormat?.itag}:$allowVisionOs"
        while (true) {
            val deferred = CompletableDeferred<Result<PlaybackData>>()
            val existing = inFlightRequests.putIfAbsent(coalesceKey, deferred)
            if (existing != null) {
                try {
                    return existing.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Only propagate cancellation if THIS caller was cancelled; if an earlier coalesced
                    // leader (e.g. StreamPrefetcher) was cancelled, re-fetch cleanly for active playback.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }

            return try {
                val result =
                    fetchPlayerResponseForPlayback(
                        videoId = videoId,
                        playlistId = playlistId,
                        audioQuality = audioQuality,
                        connectivityManager = connectivityManager,
                        preferredStreamClient = preferredStreamClient,
                        networkMetered = networkMetered,
                        pinnedFormat = pinnedFormat,
                        allowVisionOs = allowVisionOs,
                    )
                inFlightRequests.remove(coalesceKey, deferred)
                deferred.complete(result)
                result
            } catch (e: kotlinx.coroutines.CancellationException) {
                inFlightRequests.remove(coalesceKey, deferred)
                deferred.cancel(e)
                throw e
            } catch (e: Throwable) {
                inFlightRequests.remove(coalesceKey, deferred)
                deferred.complete(Result.failure(e))
                throw e
            } finally {
                inFlightRequests.remove(coalesceKey, deferred)
            }
        }
    }

    private suspend fun fetchPlayerResponseForPlayback(
        videoId: String,
        playlistId: String?,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        preferredStreamClient: PlayerStreamClient,
        networkMetered: Boolean?,
        pinnedFormat: PinnedStreamFormat?,
        allowVisionOs: Boolean,
    ): Result<PlaybackData> {
        return try {
            val attempts =
                when (audioQuality) {
                    AudioQuality.HIGHEST -> listOf(AudioQuality.HIGHEST, AudioQuality.HIGH, AudioQuality.LOW)
                    AudioQuality.HIGH -> listOf(AudioQuality.HIGH, AudioQuality.LOW)
                    AudioQuality.AUTO -> listOf(AudioQuality.AUTO, AudioQuality.HIGH, AudioQuality.LOW)
                    AudioQuality.LOW -> listOf(AudioQuality.LOW, AudioQuality.HIGH, AudioQuality.AUTO)
                }.distinct()

            var lastError: Throwable? = null
            var didRefreshIpRotationAfterBotDetection = false
            for ((attemptIndex, attempt) in attempts.withIndex()) {
                val attemptResult =
                    try {
                        Result.success(
                            playerResponseForPlaybackOnce(
                                videoId = videoId,
                                playlistId = playlistId,
                                audioQuality = attempt,
                                connectivityManager = connectivityManager,
                                preferredStreamClient = preferredStreamClient,
                                networkMetered = networkMetered,
                                pinnedFormat = pinnedFormat,
                                allowVisionOs = allowVisionOs,
                            )
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                if (attemptResult.isSuccess) return Result.success(attemptResult.getOrThrow())
                lastError = attemptResult.exceptionOrNull()
                if (lastError is kotlinx.coroutines.CancellationException) {
                    throw lastError
                }
                if (
                    !didRefreshIpRotationAfterBotDetection &&
                    lastError is BotDetectionPlaybackException &&
                    PlaybackAuthCoordinator.refreshIpRotationForBotDetection(videoId, lastError)
                ) {
                    didRefreshIpRotationAfterBotDetection = true
                    val rotatedAttemptResult =
                        try {
                            Result.success(
                                playerResponseForPlaybackOnce(
                                    videoId = videoId,
                                    playlistId = playlistId,
                                    audioQuality = attempt,
                                    connectivityManager = connectivityManager,
                                    preferredStreamClient = preferredStreamClient,
                                    networkMetered = networkMetered,
                                    pinnedFormat = pinnedFormat,
                                    allowVisionOs = allowVisionOs,
                                )
                            )
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Result.failure(e)
                        }
                    if (rotatedAttemptResult.isSuccess) return Result.success(rotatedAttemptResult.getOrThrow())
                    lastError = rotatedAttemptResult.exceptionOrNull()
                    if (lastError is kotlinx.coroutines.CancellationException) {
                        throw lastError
                    }
                }

                val isTerminalLogin = lastError is LoginRequiredForPlaybackException ||
                    lastError is YTPlayerUtils.InvalidPlaybackLoginContextException

                if (isTerminalLogin) {
                    if (attemptIndex < attempts.lastIndex) {
                        if (re.muwmix.yuma.BuildConfig.DEBUG) {
                            re.muwmix.yuma.playback.PlaybackTiming.log(
                                "FALLBACK_LADDER_TERMINAL_LOGIN",
                                attemptId = re.muwmix.yuma.playback.PlaybackTiming.getAttemptId(videoId),
                                mediaId = videoId,
                                extra = "prevented_rerun=${attemptIndex + 1} remaining=${attempts.size - attemptIndex - 1} reason=${lastError.message.orEmpty()}",
                            )
                        }
                    }
                    break
                }

                if (lastError is BotDetectionPlaybackException) {
                    break
                }

                if (attemptIndex >= 1 && attemptIndex < attempts.lastIndex) {
                    if (re.muwmix.yuma.BuildConfig.DEBUG) {
                        re.muwmix.yuma.playback.PlaybackTiming.log(
                            "FALLBACK_LADDER_RETRY_BOUNDED",
                            attemptId = re.muwmix.yuma.playback.PlaybackTiming.getAttemptId(videoId),
                            mediaId = videoId,
                            extra = "prevented_rerun=${attemptIndex + 1} err=${lastError?.javaClass?.simpleName}",
                        )
                    }
                    break
                }
            }
            throw lastError ?: IllegalStateException("Failed to resolve stream")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun playerResponseForDownload(
        videoId: String,
        playlistId: String? = null,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        networkMetered: Boolean? = null,
        pinnedFormat: PinnedStreamFormat? = null,
    ): Result<PlaybackData> {
        return try {
            Timber.tag(logTag).i("Fetching download response for videoId: $videoId, playlistId: $playlistId")
            var lastError: Throwable? = null

            for (preferredStreamClient in PlaybackClientSelector.downloadPreferredStreamClientAttempts) {
                val attemptResult =
                    playerResponseForPlayback(
                        videoId = videoId,
                        playlistId = playlistId,
                        audioQuality = audioQuality,
                        connectivityManager = connectivityManager,
                        preferredStreamClient = preferredStreamClient,
                        networkMetered = networkMetered,
                        pinnedFormat = pinnedFormat,
                        allowVisionOs = true,
                    )

                if (attemptResult.isSuccess) return Result.success(attemptResult.getOrThrow())

                lastError = attemptResult.exceptionOrNull()
                if (lastError is kotlinx.coroutines.CancellationException) {
                    throw lastError
                }
                Timber.tag(logTag).w(
                    lastError,
                    "Download stream resolution failed with preferred client %s for %s",
                    preferredStreamClient.name,
                    videoId,
                )
                // Cada tentativa já percorre todos os 17 clientes: repetir durante um bloqueio, restrição de login
                // ou falha total da escada (BadStreamPlayerResponseException) só estoura o timeout do download.
                if (lastError is BotDetectionPlaybackException ||
                    lastError is LoginRequiredForPlaybackException ||
                    lastError is YTPlayerUtils.InvalidPlaybackLoginContextException ||
                    lastError is YTPlayerUtils.BadStreamPlayerResponseException
                ) {
                    break
                }
            }

            throw lastError ?: IllegalStateException("Failed to resolve download stream for $videoId")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    internal suspend fun playerResponseForPlaybackOnce(
        videoId: String,
        playlistId: String?,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        preferredStreamClient: PlayerStreamClient,
        networkMetered: Boolean?,
        pinnedFormat: PinnedStreamFormat? = null,
        allowVisionOs: Boolean = true,
    ): PlaybackData {
        return PlaybackFallbackLadderResolver.resolve(
            videoId = videoId,
            playlistId = playlistId,
            audioQuality = audioQuality,
            connectivityManager = connectivityManager,
            preferredStreamClient = preferredStreamClient,
            networkMetered = networkMetered,
            pinnedFormat = pinnedFormat,
            allowVisionOs = allowVisionOs,
        )
    }

    /**
     * Simple player response intended to use for metadata only.
     * Stream URLs of this response might not work so don't use them.
     */
    suspend fun playerResponseForMetadata(
        videoId: String,
        playlistId: String? = null,
        authState: PlaybackAuthState = YouTube.currentPlaybackAuthState(),
    ): Result<PlayerResponse> {
        return PlaybackMetadataFetcher.fetchMetadataOnly(
            videoId = videoId,
            playlistId = playlistId,
            authState = authState,
        )
    }
}
