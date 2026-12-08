package moe.rukamori.archivetune.playback.host

import android.os.SystemClock
import moe.rukamori.archivetune.innertube.models.response.PlayerResponse
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.playback.history.ImmediateHistoryResult
import moe.rukamori.archivetune.playback.history.PendingHistoryFinalization
import moe.rukamori.archivetune.playback.history.PlaybackHistoryStore
import moe.rukamori.archivetune.playback.history.PlaybackHistoryTracker
import moe.rukamori.archivetune.playback.history.remotePlaybackTrackingUrl as storeRemotePlaybackTrackingUrl

internal fun MusicService.historyThresholdMs(): Long = PlaybackHistoryTracker(this).historyThresholdMs()
internal fun MusicService.currentHistoryPlayedMs(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long =
    PlaybackHistoryTracker(this).currentHistoryPlayedMs(nowElapsedMs)
internal fun MusicService.flushCurrentHistoryPlayedTime(nowElapsedMs: Long = SystemClock.elapsedRealtime()) =
    PlaybackHistoryTracker(this).flushCurrentHistoryPlayedTime(nowElapsedMs)

internal fun MusicService.updatePendingHistoryFinalization(
    mediaId: String,
    sessionToken: Long,
    result: ImmediateHistoryResult,
) = PlaybackHistoryStore(this).updatePendingHistoryFinalization(mediaId, sessionToken, result)
internal fun MusicService.enqueueCurrentHistorySessionForFinalization() =
    PlaybackHistoryStore(this).enqueueCurrentHistorySessionForFinalization()
internal fun MusicService.popPendingHistoryFinalization(mediaId: String): PendingHistoryFinalization? =
    PlaybackHistoryStore(this).popPendingHistoryFinalization(mediaId)

internal fun MusicService.beginHistorySession(mediaId: String?, forceNew: Boolean = false) =
    PlaybackHistoryTracker(this).beginHistorySession(mediaId, forceNew)
internal fun MusicService.updateHistoryTrackingPlaybackState() = PlaybackHistoryTracker(this).updateHistoryTrackingPlaybackState()
internal fun MusicService.syncHistoryThresholdJob() = PlaybackHistoryTracker(this).syncHistoryThresholdJob()
internal fun MusicService.maybeRecordCurrentPlaybackHistory() =
    PlaybackHistoryStore(this, PlaybackHistoryTracker(this)).maybeRecordCurrentPlaybackHistory()

internal suspend fun MusicService.insertPlaybackHistoryEvent(
    mediaId: String,
    playTimeMs: Long,
    mediaMetadata: MediaMetadata?,
): Long? = PlaybackHistoryStore(this).insertPlaybackHistoryEvent(mediaId, playTimeMs, mediaMetadata)

internal suspend fun MusicService.registerRemotePlaybackHistory(mediaId: String): Boolean =
    PlaybackHistoryStore(this).registerRemotePlaybackHistory(mediaId)

internal fun PlayerResponse.PlaybackTracking.remotePlaybackTrackingUrl(): String? =
    storeRemotePlaybackTrackingUrl()
