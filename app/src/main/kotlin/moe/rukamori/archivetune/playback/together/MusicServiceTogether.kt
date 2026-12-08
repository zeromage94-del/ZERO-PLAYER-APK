package moe.rukamori.archivetune.playback.together

import moe.rukamori.archivetune.playback.MusicService

import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.datastore.preferences.core.edit
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.MainActivity
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.extensions.SilentHandler
import moe.rukamori.archivetune.extensions.mediaItems
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.together.TogetherPlaybackSync
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.getAsync
import moe.rukamori.archivetune.utils.reportException
import timber.log.Timber
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

internal data class TogetherPendingGuestControl(
    val desiredIsPlaying: Boolean? = null,
    val desiredIndex: Int? = null,
    val desiredTrackId: String? = null,
    val requestedAtElapsedMs: Long,
    val expiresAtElapsedMs: Long,
)

@Volatile
internal var togetherPendingGuestControl: TogetherPendingGuestControl? = null
internal val togetherParticipantNames = ConcurrentHashMap<String, String>()
private var lastTogetherNoticeAtElapsedMs: Long = 0L
private var lastTogetherNoticeKey: String? = null

internal fun MusicService.showTogetherNotice(
    message: String,
    key: String? = null,
) {
    val now = android.os.SystemClock.elapsedRealtime()
    val normalizedKey = key ?: message
    if (normalizedKey == lastTogetherNoticeKey && now - lastTogetherNoticeAtElapsedMs < 1200L) return
    lastTogetherNoticeKey = normalizedKey
    lastTogetherNoticeAtElapsedMs = now
    scope.launch(SilentHandler) {
        Toast.makeText(this@showTogetherNotice, message, Toast.LENGTH_SHORT).show()
    }
}

internal fun MusicService.startTogetherHost(
    port: Int,
    displayName: String,
    settings: moe.rukamori.archivetune.together.TogetherRoomSettings,
) {
    // Music Together removido do ZERO PLAYER.
}

internal fun MusicService.startTogetherOnlineHost(
    displayName: String,
    settings: moe.rukamori.archivetune.together.TogetherRoomSettings,
) {
    // Music Together removido do ZERO PLAYER.
}

internal fun MusicService.joinTogether(
    rawLink: String,
    displayName: String,
) {
    // Music Together removido do ZERO PLAYER.
}

internal fun MusicService.leaveTogether() {
    ensureScopesActive()
    scope.launch(SilentHandler) {
        togetherSessionState.value = moe.rukamori.archivetune.together.TogetherSessionState.Idle
    }
    ioScope.launch(SilentHandler) { stopTogetherInternal() }
}

internal fun MusicService.updateTogetherSettings(settings: moe.rukamori.archivetune.together.TogetherRoomSettings) {
    val server = togetherServer
    val onlineHost = togetherOnlineHost
    if (server == null && onlineHost == null) return
    ioScope.launch(SilentHandler) {
        server?.updateSettings(settings)
        onlineHost?.updateSettings(settings)
    }
}

internal fun MusicService.approveTogetherParticipant(
    participantId: String,
    approved: Boolean,
) {
    val server = togetherServer
    val onlineHost = togetherOnlineHost
    if (server == null && onlineHost == null) return
    ioScope.launch(SilentHandler) {
        server?.approveParticipant(participantId, approved)
        onlineHost?.approveParticipant(participantId, approved)
    }
}

internal fun MusicService.kickTogetherParticipant(
    participantId: String,
    reason: String? = null,
) {
    val onlineHost = togetherOnlineHost ?: return
    ioScope.launch(SilentHandler) {
        onlineHost.kickParticipant(participantId, reason)
    }
}

internal fun MusicService.banTogetherParticipant(
    participantId: String,
    reason: String? = null,
) {
    val onlineHost = togetherOnlineHost ?: return
    ioScope.launch(SilentHandler) {
        onlineHost.banParticipant(participantId, reason)
    }
}

internal fun MusicService.transferTogetherHostOwnership(participantId: String) {
    val targetId = participantId.trim()
    if (targetId.isBlank() || targetId == togetherHostId || targetId == togetherSelfParticipantId) return
    val server = togetherServer
    val onlineHost = togetherOnlineHost
    val client = togetherClient
    val joined = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined
    ioScope.launch(SilentHandler) {
        when {
            server != null -> {
                server.transferHostOwnership(targetId)
            }

            onlineHost != null -> {
                onlineHost.transferHostOwnership(targetId)
            }

            joined?.role is moe.rukamori.archivetune.together.TogetherRole.Host && client != null -> {
                client.transferHostOwnership(joined.sessionId, targetId)
            }
        }
    }
}

internal fun MusicService.requestTogetherControl(action: moe.rukamori.archivetune.together.ControlAction) {
    val client =
        togetherClient ?: run {
            showTogetherNotice(getString(R.string.network_unavailable), key = "TOGETHER_CLIENT_MISSING")
            return
        }
    val state = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined ?: return
    if (state.role !is moe.rukamori.archivetune.together.TogetherRole.Guest) return
    if (!state.roomState.settings.allowGuestsToControlPlayback) {
        Timber.tag("Together").i("control blocked locally (disabled) action=${action::class.java.simpleName}")
        showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_CONTROL_DISABLED_LOCAL")
        return
    }
    val now = android.os.SystemClock.elapsedRealtime()
    val lastAction = togetherLastSentControlAction
    val lastAt = togetherLastSentControlAtElapsedMs
    if (lastAction == action && now - lastAt < 350L) return
    togetherLastSentControlAction = action
    togetherLastSentControlAtElapsedMs = now

    val timeout = if (togetherIsOnlineSession) 5000L else 2000L
    togetherPendingGuestControl =
        when (action) {
            moe.rukamori.archivetune.together.ControlAction.Play -> {
                TogetherPendingGuestControl(desiredIsPlaying = true, requestedAtElapsedMs = now, expiresAtElapsedMs = now + timeout)
            }

            moe.rukamori.archivetune.together.ControlAction.Pause -> {
                TogetherPendingGuestControl(desiredIsPlaying = false, requestedAtElapsedMs = now, expiresAtElapsedMs = now + timeout)
            }

            is moe.rukamori.archivetune.together.ControlAction.SeekToIndex -> {
                TogetherPendingGuestControl(
                    desiredIndex = action.index.coerceAtLeast(0),
                    requestedAtElapsedMs = now,
                    expiresAtElapsedMs =
                        now + timeout,
                )
            }

            is moe.rukamori.archivetune.together.ControlAction.SeekToTrack -> {
                TogetherPendingGuestControl(
                    desiredTrackId = action.trackId.trim().ifBlank { null },
                    requestedAtElapsedMs = now,
                    expiresAtElapsedMs = now + timeout,
                )
            }

            else -> {
                togetherPendingGuestControl
            }
        }
    client.requestControl(state.sessionId, action)
}

internal fun MusicService.requestTogetherAddTrack(
    track: moe.rukamori.archivetune.together.TogetherTrack,
    mode: moe.rukamori.archivetune.together.AddTrackMode,
) {
    val client = togetherClient ?: return
    val state = togetherSessionState.value as? moe.rukamori.archivetune.together.TogetherSessionState.Joined ?: return
    if (state.role !is moe.rukamori.archivetune.together.TogetherRole.Guest) return
    if (!state.roomState.settings.allowGuestsToAddTracks) {
        Timber.tag("Together").i("add blocked locally (disabled) mode=$mode trackId=${track.id}")
        showTogetherNotice(getString(R.string.not_allowed), key = "GUEST_ADD_DISABLED_LOCAL")
        return
    }
    client.requestAddTrack(state.sessionId, track, mode)
}

internal suspend fun MusicService.handleTogetherHostEvent(
    event: moe.rukamori.archivetune.together.TogetherServerEvent,
    currentSettings: suspend () -> moe.rukamori.archivetune.together.TogetherRoomSettings,
) {
    when (event) {
        is moe.rukamori.archivetune.together.TogetherServerEvent.ControlRequested -> {
            val settings = currentSettings()
            if (!settings.allowGuestsToControlPlayback) return
            applyHostControl(event.request.action)
        }

        is moe.rukamori.archivetune.together.TogetherServerEvent.AddTrackRequested -> {
            val settings = currentSettings()
            if (!settings.allowGuestsToAddTracks) return
            applyHostAddTrack(event.request.track, event.request.mode)
        }

        is moe.rukamori.archivetune.together.TogetherServerEvent.ParticipantJoined -> {
            val participant = event.participant
            if (!participant.isHost && !participant.isPending) {
                togetherParticipantNames[participant.id] = participant.name
                showTogetherParticipantNotification(participant.name, joined = true)
            }
        }

        is moe.rukamori.archivetune.together.TogetherServerEvent.ParticipantLeft -> {
            val participantName =
                togetherParticipantNames.remove(event.participantId)
                    ?: return
            showTogetherParticipantNotification(participantName, joined = false)
        }

        is moe.rukamori.archivetune.together.TogetherServerEvent.HostTransferred -> {
            handleTogetherHostTransferred(event.participantId)
        }

        is moe.rukamori.archivetune.together.TogetherServerEvent.RoomStateReceived -> {
            if (event.state.hostId != togetherHostId) {
                togetherSelfParticipantId = togetherHostId
                applyRemoteRoomState(event.state, force = true)
            }
        }

        is moe.rukamori.archivetune.together.TogetherServerEvent.Error -> {
            val current = togetherSessionState.value
            if (current is moe.rukamori.archivetune.together.TogetherSessionState.Idle) return
            togetherSessionState.value =
                moe.rukamori.archivetune.together.TogetherSessionState.Error(
                    message = event.message,
                    recoverable = true,
                )
            ioScope.launch(SilentHandler) { stopTogetherInternal() }
        }

        else -> {
            Unit
        }
    }
}

internal fun MusicService.markTogetherHostParticipant(
    state: moe.rukamori.archivetune.together.TogetherRoomState,
    hostId: String,
): moe.rukamori.archivetune.together.TogetherRoomState =
    state.copy(
        hostId = hostId,
        participants =
            state.participants.map { participant ->
                participant.copy(isHost = participant.id == hostId)
            },
    )

internal fun MusicService.handleTogetherHostTransferred(participantId: String) {
    togetherAuthorityParticipantId = participantId
    if (participantId != togetherHostId) {
        togetherSelfParticipantId = togetherHostId
    }
    scope.launch(SilentHandler) {
        when (val current = togetherSessionState.value) {
            is moe.rukamori.archivetune.together.TogetherSessionState.Hosting -> {
                val roomState = current.roomState?.let { markTogetherHostParticipant(it, participantId) }
                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.Joined(
                        role =
                            if (participantId == togetherHostId) {
                                moe.rukamori.archivetune.together.TogetherRole.Host
                            } else {
                                moe.rukamori.archivetune.together.TogetherRole.Guest
                            },
                        sessionId = current.sessionId,
                        selfParticipantId = togetherHostId,
                        roomState =
                            roomState
                                ?: moe.rukamori.archivetune.together.TogetherRoomState(
                                    sessionId = current.sessionId,
                                    hostId = participantId,
                                ),
                    )
            }

            is moe.rukamori.archivetune.together.TogetherSessionState.HostingOnline -> {
                val roomState = current.roomState?.let { markTogetherHostParticipant(it, participantId) }
                togetherSessionState.value =
                    moe.rukamori.archivetune.together.TogetherSessionState.Joined(
                        role =
                            if (participantId == togetherHostId) {
                                moe.rukamori.archivetune.together.TogetherRole.Host
                            } else {
                                moe.rukamori.archivetune.together.TogetherRole.Guest
                            },
                        sessionId = current.sessionId,
                        selfParticipantId = togetherHostId,
                        roomState =
                            roomState
                                ?: moe.rukamori.archivetune.together.TogetherRoomState(
                                    sessionId = current.sessionId,
                                    hostId = participantId,
                                ),
                    )
            }

            is moe.rukamori.archivetune.together.TogetherSessionState.Joined -> {
                togetherSessionState.value =
                    current.copy(
                        role =
                            if (current.selfParticipantId == participantId) {
                                moe.rukamori.archivetune.together.TogetherRole.Host
                            } else {
                                moe.rukamori.archivetune.together.TogetherRole.Guest
                            },
                        roomState = markTogetherHostParticipant(current.roomState, participantId),
                    )
            }

            else -> {
                Unit
            }
        }
    }
}

internal fun MusicService.handleTogetherClientHostTransferred(transfer: moe.rukamori.archivetune.together.HostTransferred) {
    val participantId = transfer.participantId
    handleTogetherHostTransferred(participantId)
    val client = togetherClient ?: return
    if (participantId != togetherSelfParticipantId) return
    startTogetherAuthorityBroadcast(transfer.sessionId, participantId, client)
}

internal fun MusicService.startTogetherAuthorityBroadcast(
    sessionId: String,
    participantId: String,
    client: moe.rukamori.archivetune.together.TogetherClient,
) {
    togetherBroadcastJob?.cancel()
    togetherBroadcastJob =
        ioScope.launch(SilentHandler) {
            while (togetherClient === client && togetherAuthorityParticipantId == participantId) {
                val state = buildTogetherRoomState(sessionId = sessionId, hostId = participantId)
                client.sendRoomState(state)
                kotlinx.coroutines.delay(TogetherPlaybackSync.BroadcastIntervalMs)
            }
        }
}

internal fun MusicService.startTogetherHeartbeat(
    sessionId: String,
    client: moe.rukamori.archivetune.together.TogetherClient,
) {
    togetherHeartbeatJob?.cancel()
    togetherHeartbeatJob =
        ioScope.launch(SilentHandler) {
            var pingId = 0L
            while (togetherClient === client) {
                val now = android.os.SystemClock.elapsedRealtime()
                client.sendHeartbeat(sessionId = sessionId, pingId = pingId++, clientElapsedRealtimeMs = now)
                kotlinx.coroutines.delay(2000)
            }
        }
}

internal suspend fun MusicService.stopTogetherInternal() {
    togetherBroadcastJob?.cancel()
    togetherBroadcastJob = null

    togetherOnlineConnectJob?.cancel()
    togetherOnlineConnectJob = null

    togetherClientEventsJob?.cancel()
    togetherClientEventsJob = null

    togetherHeartbeatJob?.cancel()
    togetherHeartbeatJob = null

    togetherClock = null
    togetherSelfParticipantId = null
    togetherAuthorityParticipantId = null
    togetherParticipantNames.clear()
    togetherLastAppliedQueueHash = null
    togetherIsOnlineSession = false
    togetherApplyingRemote = false
    togetherSuppressEchoUntilElapsedMs = 0L
    togetherLastAppliedRoomStateSentAtElapsedMs = 0L
    togetherLastRemoteAppliedPlayWhenReady = null
    togetherLastRemoteAppliedIndex = -1
    togetherLastSentControlAtElapsedMs = 0L
    togetherLastSentControlAction = null
    togetherPendingGuestControl = null

    try {
        togetherClient?.disconnect()
    } catch (_: Exception) {
    }
    togetherClient = null

    try {
        togetherOnlineHost?.disconnect()
    } catch (_: Exception) {
    }
    togetherOnlineHost = null

    try {
        togetherServer?.stop()
    } catch (_: Exception) {
    }
    togetherServer = null
}

internal fun moe.rukamori.archivetune.together.TogetherTrack.toMediaMetadata(): moe.rukamori.archivetune.models.MediaMetadata =
    moe.rukamori.archivetune.models.MediaMetadata(
        id = id,
        title = title,
        artists =
            artists.map { name ->
                moe.rukamori.archivetune.models.MediaMetadata
                    .Artist(id = null, name = name)
            },
        duration = durationSec,
        thumbnailUrl = thumbnailUrl,
        album = null,
        setVideoId = null,
        explicit = false,
        liked = false,
        likedDate = null,
        inLibrary = null,
    )

internal fun MusicService.getLocalIpv4Address(): String? =
    runCatching {
        java.net.NetworkInterface
            .getNetworkInterfaces()
            .toList()
            .asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<java.net.Inet4Address>()
            .map { it.hostAddress }
            .firstOrNull { it?.isNotBlank() == true && it != "127.0.0.1" }
    }.getOrNull()
