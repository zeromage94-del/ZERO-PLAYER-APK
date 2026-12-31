/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.recovery

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.PlaybackErrorMapper
import re.muwmix.yuma.utils.StreamClientUtils
import re.muwmix.yuma.utils.StreamUrlCache
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.isLocalMediaId
import re.muwmix.yuma.utils.reportException
import timber.log.Timber

class StreamErrorRouter(
    private val scope: CoroutineScope,
    private val playerActions: PlaybackRecoveryEngine.PlayerActions,
    private val cacheOps: PlaybackRecoveryEngine.CacheOps,
    private val networkState: PlaybackRecoveryEngine.NetworkState,
    private val loginPrompt: PlaybackRecoveryEngine.LoginPrompt,
    private val networkStallReviver: NetworkStallReviver,
    private val classifiers: PlaybackErrorClassifiers = PlaybackErrorClassifiers,
    private val getConsecutivePlaybackErr: () -> Int = { 0 },
    private val setConsecutivePlaybackErr: (Int) -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private var lastLoginRecoveryPrompt: Pair<String, Long>? = null
    private val skippedUnmatched = HashSet<String>()
    private var lastUnmatchedSkipAt = 0L
    private val missingFileRecoveryAttempted = HashMap<String, Long>()

    fun onPlayerError(error: PlaybackException): RecoveryDecision {
        val currentMediaId = playerActions.currentMediaItem?.mediaId ?: return RecoveryDecision.None
        if (SpotifyPlaceholders.isKnownUnmatched(currentMediaId)) {
            val nextIndex = playerActions.nextMediaItemIndex
            Timber.tag(TAG).i("Skipping %s: no YouTube match", currentMediaId)
            val now = System.nanoTime()
            if (now - lastUnmatchedSkipAt > UNMATCHED_RUN_GAP_NS) skippedUnmatched.clear()
            lastUnmatchedSkipAt = now
            if (nextIndex == C.INDEX_UNSET || !skippedUnmatched.add(currentMediaId)) {
                playerActions.pause()
                return RecoveryDecision.Stop
            }
            playerActions.seekTo(nextIndex, C.TIME_UNSET)
            playerActions.prepare()
            playerActions.play()
            return RecoveryDecision.SkipNext
        }
        val isLocalMedia = currentMediaId.isLocalMediaId()
        // Uma faixa do Spotify toca com o ID do YouTube: os bytes e as URLs a limpar estão sob esse ID.
        val streamMediaId = SpotifyPlaceholders.streamIdFor(currentMediaId)
        val isFullyCachedMedia = cacheOps.isTrackFullyCached(streamMediaId)
        val hasAnyCachedData =
            classifiers.hasAnyCachedData(
                mediaId = streamMediaId,
                isFullyCached = isFullyCachedMedia,
                cacheOps.downloadCache,
                cacheOps.playerCache,
            )

        val isConnectionError =
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    classifiers.isStreamEofOrTruncated(error) ||
                    ((error.cause?.cause is PlaybackException) &&
                            (error.cause?.cause as PlaybackException).errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)

        if (!isLocalMedia && !isFullyCachedMedia) {
            if (!networkState.isNetworkConnected()) {
                networkStallReviver.waitOnNetworkError()
                return RecoveryDecision.WaitForNetwork
            } else if (isConnectionError) {
                cacheOps.invalidatePlaybackUrlCache(streamMediaId)
                cacheOps.invalidateLosslessUrlCache(streamMediaId)
                if (playerActions.registerRetryAttempt(currentMediaId)) {
                    scope.launch(ioDispatcher) {
                        runCatching {
                            cacheOps.playerCache.removeResource(re.muwmix.yuma.playback.engine.ytStreamCacheKey(streamMediaId))
                            cacheOps.playerCache.removeResource(re.muwmix.yuma.playback.engine.flacStreamCacheKey(streamMediaId))
                        }
                        withContext(mainDispatcher) {
                            if (playerActions.currentMediaItem?.mediaId != currentMediaId) return@withContext
                            if (!networkStallReviver.forceRevivePlayback()) {
                                if (playerActions.shouldAutoSkipOnError()) skipOnError() else stopOnError()
                            }
                        }
                    }
                    return RecoveryDecision.Retry
                }
            }
        }

        if (error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND || classifiers.isMissingFile(error)) {
            val nowMs = System.nanoTime() / 1_000_000L
            missingFileRecoveryAttempted.entries.removeIf { (_, ts) -> nowMs - ts > MISSING_FILE_GUARD_MS }
            val firstAttemptForTrack = !missingFileRecoveryAttempted.containsKey(currentMediaId)
            if (firstAttemptForTrack) {
                missingFileRecoveryAttempted[currentMediaId] = nowMs
                val mediaItemIndex = playerActions.currentMediaItemIndex
                val resumePosition = playerActions.currentPosition.coerceAtLeast(0L)
                Timber.tag(TAG).w("Local file missing for %s: forgetting it before retrying", currentMediaId)
                scope.launch(ioDispatcher) {
                    val forgot =
                        runCatching {
                            cacheOps.onLocalFileMissing(currentMediaId)
                            cacheOps.handleStreamFailureRecovery(streamMediaId)
                        }.onFailure {
                            Timber.tag(TAG).w(it, "Could not forget the missing file of %s", currentMediaId)
                        }.isSuccess
                    withContext(mainDispatcher) {
                        if (playerActions.currentMediaItem?.mediaId != currentMediaId) return@withContext
                        if (!isLocalMedia && forgot &&
                            mediaItemIndex in 0 until playerActions.mediaItemCount &&
                            playerActions.registerRetryAttempt(currentMediaId)
                        ) {
                            playerActions.seekTo(mediaItemIndex, resumePosition)
                            playerActions.prepare()
                        } else {
                            if (playerActions.shouldAutoSkipOnError()) skipOnError() else stopOnError()
                        }
                    }
                }
                return RecoveryDecision.Retry
            }
            Timber.tag(TAG).w("Local file still missing for %s after recovery attempt; falling back", currentMediaId)
        }

        val loginTarget = classifiers.findLoginRecoveryTarget(error)
        if (loginTarget != null) {
            promptLoginRecovery(currentMediaId, loginTarget)
            return RecoveryDecision.RequireLogin(currentMediaId, loginTarget)
        }

        if (classifiers.hasLoginRequiredException(error)) {
            if (re.muwmix.yuma.BuildConfig.DEBUG) {
                re.muwmix.yuma.playback.PlaybackTiming.log(
                    "LOGIN_REQUIRED_MEDIA3_HANDLER",
                    mediaId = currentMediaId,
                    extra = "code=${error.errorCode}",
                )
            }
            return RecoveryDecision.ShowToast(R.string.playback_requires_youtube_music_confirmation)
        }

        val retryableStreamFailure = classifiers.findRetryableStreamFailure(error)
        if (retryableStreamFailure != null) {
            cacheOps.invalidatePlaybackUrlCache(streamMediaId)
            if (retryPlaybackAfterStreamFailure(currentMediaId, isFullyCachedMedia, retryableStreamFailure)) {
                return RecoveryDecision.Retry
            }
        }

        if (!isLocalMedia && classifiers.isCacheCorruptionError(error, hasAnyCachedData)) {
            val mediaItemIndex = playerActions.currentMediaItemIndex
            val resumePosition = playerActions.currentPosition.coerceAtLeast(0L)

            Timber.tag(TAG).w(
                "Cache corruption / truncated stream for %s (fullyCached=%b); purging caches then retrying",
                currentMediaId,
                isFullyCachedMedia,
            )

            YTPlayerUtils.invalidateCachedStreamUrls(streamMediaId)

            scope.launch(ioDispatcher) {
                cacheOps.handleCacheCorruptionRecovery(streamMediaId)
                withContext(mainDispatcher) {
                    if (playerActions.currentMediaItem?.mediaId != currentMediaId) return@withContext
                    if (mediaItemIndex !in 0 until playerActions.mediaItemCount) return@withContext
                    if (playerActions.registerRetryAttempt(currentMediaId)) {
                        playerActions.seekTo(mediaItemIndex, resumePosition)
                        playerActions.prepare()
                    } else {
                        if (playerActions.shouldAutoSkipOnError()) skipOnError() else stopOnError()
                    }
                }
            }
            return RecoveryDecision.Retry
        }

        if (!isLocalMedia && !isFullyCachedMedia && YTPlayerUtils.isBotDetectionException(error)) {
            cacheOps.invalidatePlaybackUrlCache(streamMediaId)
            cacheOps.removeExtractorPlaybackUrl(streamMediaId)
            YTPlayerUtils.invalidateCachedStreamUrls(streamMediaId)
            YTPlayerUtils.clearPlaybackAuthCaches()
            if (playerActions.registerRetryAttempt(currentMediaId)) {
                Timber.tag(TAG).i("Retrying playback for %s after bot-detection source error", currentMediaId)
                playerActions.prepare()
                return RecoveryDecision.Retry
            }
        }

        if (!isLocalMedia && !isFullyCachedMedia && YTPlayerUtils.isBadStreamPlayerResponseException(error)) {
            cacheOps.invalidatePlaybackUrlCache(streamMediaId)
            cacheOps.removeExtractorPlaybackUrl(streamMediaId)
            YTPlayerUtils.invalidateCachedStreamUrls(streamMediaId)
            if (playerActions.registerRetryAttempt(currentMediaId)) {
                scope.launch(ioDispatcher) {
                    runCatching {
                        YTPlayerUtils.recoverFromBadStreamPlayerResponse(streamMediaId)
                    }.onFailure {
                        Timber.tag(TAG).w(
                            it,
                            "Failed to refresh stream session for %s after all stream clients failed",
                            currentMediaId,
                        )
                        reportException(it)
                    }
                    withContext(mainDispatcher) {
                        if (playerActions.currentMediaItem?.mediaId == currentMediaId) {
                            Timber.tag(TAG).i(
                                "Retrying playback for %s after refreshing stream session",
                                currentMediaId,
                            )
                            playerActions.prepare()
                        }
                    }
                }
                return RecoveryDecision.Retry
            }
        }

        if (!isLocalMedia && !isFullyCachedMedia && classifiers.isRetryableRemoteParserFailure(error)) {
            cacheOps.invalidatePlaybackUrlCache(streamMediaId)
            cacheOps.removeExtractorPlaybackUrl(streamMediaId)
            YTPlayerUtils.invalidateCachedStreamUrls(streamMediaId)
            if (playerActions.registerRetryAttempt(currentMediaId)) {
                Timber.tag(TAG).i(
                    "Retrying playback for %s after parser source error %d",
                    currentMediaId,
                    error.errorCode,
                )
                playerActions.prepare()
                return RecoveryDecision.Retry
            }
        }

        Timber.tag(TAG).w(
            "Gave up on %s: %s, %s",
            currentMediaId,
            error.errorCodeName,
            PlaybackErrorMapper.describeFailure(error),
        )
        return if (playerActions.shouldAutoSkipOnError()) {
            skipOnError()
            RecoveryDecision.SkipNext
        } else {
            stopOnError()
            RecoveryDecision.Stop
        }
    }

    fun skipOnError() {
        val nextErr = getConsecutivePlaybackErr() + 2
        setConsecutivePlaybackErr(nextErr)
        val nextWindowIndex = playerActions.nextMediaItemIndex

        if (nextErr <= MAX_CONSECUTIVE_ERR && nextWindowIndex != C.INDEX_UNSET) {
            playerActions.seekTo(nextWindowIndex, C.TIME_UNSET)
            playerActions.prepare()
            playerActions.play()
            return
        }

        playerActions.pause()
        setConsecutivePlaybackErr(0)
    }

    fun stopOnError() {
        playerActions.pause()
    }

    fun retryPlaybackAfterStreamFailure(
        mediaId: String,
        isFullyCachedMedia: Boolean,
        responseException: HttpDataSource.InvalidResponseCodeException,
    ): Boolean {
        if (isFullyCachedMedia) return false

        val streamMediaId = SpotifyPlaceholders.streamIdFor(mediaId)
        val failedUrl = responseException.dataSpec.uri.toString()
        val requestProfile = StreamClientUtils.resolveRequestProfile(failedUrl)
        val authFingerprint = YouTube.currentPlaybackAuthState().fingerprint
        val extractorAuthFingerprint = EXTRACTOR_CACHE_FINGERPRINT_PREFIX + authFingerprint
        val cachedFailedUrl = cacheOps.getCachedFailedPlaybackUrl(streamMediaId, failedUrl)
        val cachedExtractorFailedUrl = cacheOps.getCachedExtractorFailedPlaybackUrl(streamMediaId, failedUrl)
        val failedExpiredUrl =
            YTPlayerUtils.isExpiredOrNearExpiredStreamUrl(failedUrl) ||
                (
                    cachedFailedUrl?.let {
                        !it.isValidFor(
                            authFingerprint = authFingerprint,
                            minimumRemainingMs = YTPlayerUtils.STREAM_URL_EXPIRY_SAFETY_MS,
                        )
                    } == true
                ) ||
                (
                    cachedExtractorFailedUrl?.let {
                        !it.isValidFor(
                            authFingerprint = extractorAuthFingerprint,
                            minimumRemainingMs = 0L,
                        )
                    } == true
                )

        cacheOps.invalidatePlaybackUrlCache(streamMediaId)
        cacheOps.invalidateLosslessUrlCache(streamMediaId)
        cacheOps.removeExtractorPlaybackUrl(streamMediaId)
        YTPlayerUtils.invalidateCachedStreamUrls(streamMediaId)
        val ruledOutClient =
            !failedExpiredUrl &&
                cachedExtractorFailedUrl == null &&
                StreamUrlCache.isRefusal(responseException.responseCode) &&
                failedUrl.contains("googlevideo.com/")
        if (!failedExpiredUrl && cachedExtractorFailedUrl == null && requestProfile.clientKey.isNotEmpty()) {
            YTPlayerUtils.markStreamClientFailed(streamMediaId, requestProfile.clientKey, responseException.responseCode)
        }

        val canRetry =
            if (ruledOutClient) {
                playerActions.registerRefusedStreamRetry(mediaId)
            } else {
                playerActions.registerRetryAttempt(mediaId)
            }
        Timber.tag(TAG).w(
            "Audio of %s answered HTTP %d to client %s (expired URL: %b); %s",
            mediaId,
            responseException.responseCode,
            requestProfile.variantLabel,
            failedExpiredUrl,
            if (canRetry) "trying again" else "no more attempts",
        )
        if (!canRetry) return false

        playerActions.prepare()
        return true
    }

    fun promptLoginRecovery(
        mediaId: String,
        targetUrl: String,
    ) {
        if (!loginPrompt.isAppInForeground()) return

        val now = System.currentTimeMillis()
        val lastPrompt = lastLoginRecoveryPrompt
        if (lastPrompt?.first == mediaId && now - lastPrompt.second < LOGIN_RECOVERY_DEBOUNCE_MS) return
        lastLoginRecoveryPrompt = mediaId to now

        loginPrompt.openLogin(mediaId, targetUrl)
    }

    private companion object {
        const val TAG = "StreamErrorRouter"

        const val UNMATCHED_RUN_GAP_NS = 10_000_000_000L
        const val MAX_CONSECUTIVE_ERR = 5
        const val LOGIN_RECOVERY_DEBOUNCE_MS = 10_000L
        const val MISSING_FILE_GUARD_MS = 30_000L
        const val EXTRACTOR_CACHE_FINGERPRINT_PREFIX = "archivetune_extractor:"
    }
}
