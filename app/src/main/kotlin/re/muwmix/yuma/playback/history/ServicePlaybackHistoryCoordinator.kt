package re.muwmix.yuma.playback.history

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import re.muwmix.yuma.innertube.models.response.PlayerResponse
import java.util.concurrent.ConcurrentHashMap

internal class ServicePlaybackHistoryCoordinator {
    var nextHistorySessionToken = 0L
    @Volatile var currentHistorySessionToken = 0L
    @Volatile var currentHistoryMediaId: String? = null
    @Volatile var currentHistoryAccumulatedPlayMs = 0L
    @Volatile var currentHistoryStartedAtElapsedMs: Long? = null
    @Volatile var currentHistoryEventId: Long? = null
    @Volatile var currentHistoryRemoteRegistered = false
    @Volatile var currentHistoryImmediateAttempted = false
    @Volatile var currentHistorySessionQueued = false
    @Volatile var currentHistoryCpn: String? = null
    @Volatile var currentHistoryTracking: PlayerResponse.PlaybackTracking? = null
    var historyThresholdJob: Job? = null
    @Volatile var remoteWatchtimeJob: Job? = null
    val remoteTrackingCache = ConcurrentHashMap<String, PlayerResponse.PlaybackTracking>()
    val pendingHistoryFinalizations = mutableMapOf<String, MutableList<PendingHistoryFinalization>>()
    val historyRecordingJobs = ConcurrentHashMap<Long, Deferred<ImmediateHistoryResult>>()
}