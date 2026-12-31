/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:Suppress("DEPRECATION")

package re.muwmix.yuma.playback.service

import re.muwmix.yuma.playback.EqSettings
import re.muwmix.yuma.playback.PlaybackConstants
import re.muwmix.yuma.playback.session.MusicServiceNotification

import re.muwmix.yuma.playback.MusicService

import android.app.Service
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.media3.common.Player
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.datasource.cache.Cache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import re.muwmix.yuma.playback.recovery.PlaybackRecoveryEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.app.init.SplashGate
import re.muwmix.yuma.car.CarConnectionReceiver
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.constants.AutoStartOnBluetoothKey
import re.muwmix.yuma.constants.DeviceMutePlaybackRecoveryVolumeKey
import re.muwmix.yuma.constants.LowDataModeKey
import re.muwmix.yuma.constants.MaxSongCacheSizeKey
import re.muwmix.yuma.constants.PauseOnDeviceMuteKey
import re.muwmix.yuma.constants.PersistentQueueKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.constants.PlayerVolumeKey
import re.muwmix.yuma.constants.RepeatModeKey
import re.muwmix.yuma.constants.ShowInlineLyricsKey
import re.muwmix.yuma.constants.ShowLyricsKey
import re.muwmix.yuma.constants.SkipSilenceKey
import re.muwmix.yuma.constants.SmartTrimmerKey
import re.muwmix.yuma.constants.StopMusicOnTaskClearKey
import re.muwmix.yuma.constants.WakelockKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.collect
import re.muwmix.yuma.extensions.collectLatest
import re.muwmix.yuma.extensions.currentMetadata
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.lyrics.LyricsHelper
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.crossmix.effectiveAudioOffload
import re.muwmix.yuma.utils.NetworkConnectivityObserver
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

@OptIn(FlowPreview::class)
class MusicServiceLifecycle(
    private val scope: CoroutineScope,
    private val ioScope: CoroutineScope,
    private val delegate: Delegate,
) {
    interface Delegate {
        val dataStore: DataStore<Preferences>
        val player: Player
        val localPlayer: ExoPlayer
        val secondaryCrossfadePlayer: ExoPlayer?
        val serviceBinder: IBinder
        val mediaLibrarySession: MediaLibrarySession
        fun releaseSession() = mediaLibrarySession.release()

        val playerVolume: MutableStateFlow<Float>
        val normalizeFactor: MutableStateFlow<Float>
        val audioFocusVolumeFactor: MutableStateFlow<Float>
        fun computeEffectivePlayerVolume(volume: Float, factor: Float, focus: Float): Float
        fun applyEffectiveVolume(volume: Float)
        fun updateAudioOffload(enabled: Boolean)

        val currentSong: StateFlow<Song?>
        val currentMediaMetadata: MutableStateFlow<MediaMetadata?>
        val currentFormat: Flow<FormatEntity?>
        fun updateNotification()
        fun updateWidgetImmediate() {}
        fun updateCurrentMediaMetadata(metadata: MediaMetadata?)
        fun isAppInForeground(): Boolean
        fun handleMediaNotificationDismissedWhilePausedInBackground()
        fun stopDownloadsOnTaskRemoved()

        val database: MusicDatabase
        val lyricsHelper: LyricsHelper
        fun initLyricsPreloadManager()

        val desiredEqSettings: MutableStateFlow<EqSettings>
        fun parseEqSettings(prefs: Preferences): EqSettings
        fun applyEqSettings(settings: EqSettings)
        fun resolveAudioNormalizationFactor(mediaId: String?, format: FormatEntity?, normalizeAudio: Boolean): Float
        var audioNormalizationEnabled: Boolean

        var currentPlaybackSource: PlaybackSource
        var isLowDataEnabled: Boolean
        var pauseOnDeviceMuteEnabled: Boolean
        var wasAutoPausedByDeviceMute: Boolean
        var deviceMutePlaybackRecoveryVolumePercent: Int
        fun onDeviceMuteChanged()
        fun removeMuteRecoveryObserver()

        fun cancelPlayerCrossfade(resetVolume: Boolean, resetPauseAtEnd: Boolean)

        val downloadCache: Cache
        fun registerCacheListener(key: String)
        suspend fun performTrimPlayerCache(limitBytes: Long)

        val playerInitialized: StateFlow<Boolean>
        val queueRestoreCompleted: MutableStateFlow<Boolean>
        var isRestoringPersistentState: Boolean
        suspend fun restorePersistentState()
        fun cancelRestoredQueueHydration()
        fun clearQueuePersistenceFiles()
        suspend fun saveQueueToStorage()

        /** Lê a fila na thread principal e grava em segundo plano, sem travar (onDestroy/onTaskRemoved). */
        fun saveFinalQueueDetached()

        fun startForegroundPlaybackService(): Boolean
        fun stopForegroundService()
        fun stopSelfService()
        fun startSelfService()
        fun registerBluetoothReceiver(receiver: BroadcastReceiver)
        fun unregisterBluetoothReceiver(receiver: BroadcastReceiver)
        fun hasBluetoothConnectPermission(): Boolean
        fun isCarAudioReady(): Boolean
        fun showCarTapToPlayFallback(deviceName: String? = null) {}
        fun acquireWakeLock()
        fun releaseWakeLock()
        fun isWakeLockHeld(): Boolean
        fun registerAudioDeviceCallback()
        fun unregisterAudioDeviceCallback()
        val connectivityObserver: NetworkConnectivityObserver
        val connectivityManager: android.net.ConnectivityManager
        val playbackRecoveryEngine: PlaybackRecoveryEngine
        val isNetworkConnected: MutableStateFlow<Boolean>

        fun cancelStreamPrefetch()
        fun cancelEffectiveVolumeRamp()
        fun cancelAudioRouteRecovery()
        fun abandonPlaybackAudioFocus()
        fun releaseServiceAudioEffects()
        fun releaseReserveAndTransitionDecks()
        fun removeDjFilterFromLocalPlayer()
        fun removePlayerListeners()
        fun releasePlayer()
        fun releaseAllCacheListeners()
        fun cancelScopeJob()

        fun stopAndClearPlaybackSession(clearPersistentState: Boolean)
    }

    var autoStartOnBluetoothEnabled: Boolean = false
        private set
    private var bluetoothReceiverRegistered = false

    private var wakelockEnabled = false
    private var audioDeviceCallbackRegistered = false

    @Volatile
    internal var persistentQueueEnabled: Boolean = true
        private set

    @Volatile
    internal var stopMusicOnTaskClearEnabled: Boolean = false
        private set

    var hasBoundClients: Boolean = false
        private set

    private var idleStopJob: Job? = null
    private var hasCalledStartForeground = false

    /** O serviço já foi iniciado (não só vinculado) e ainda não pediu para parar. */
    var isStarted = false
        private set

    private val bluetoothReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
                if (!autoStartOnBluetoothEnabled) return

                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return

                val isAudioDevice =
                    try {
                        val majorClass = device.bluetoothClass?.majorDeviceClass
                        majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
                            majorClass == BluetoothClass.Device.Major.WEARABLE
                    } catch (_: SecurityException) {
                        true
                    }

                if (!isAudioDevice) return

                scope.launch {
                    delay(1500)
                    handleBluetoothAutoStart()
                }
            }
        }

    private fun handleBluetoothAutoStart() {
        val player = delegate.player

        if (player.currentMediaItem != null &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        ) {
            if (!player.playWhenReady) {
                player.play()
            }
            return
        }

        if (player.mediaItemCount > 0) {
            // No fim da fila, play() sozinho não toca nada.
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.prepare()
            player.play()
        }
    }

    private var carAutoplayJob: Job? = null

    /** Espera a fila salva voltar e o som passar para o carro; se o Android 17 bloquear em segundo plano, exibe notificação interativa. */
    private fun startCarAutoplay(deviceName: String? = null) {
        if (carAutoplayJob?.isActive == true) return
        carAutoplayJob =
            scope.launch {
                delegate.queueRestoreCompleted.first { it }
                val isReady =
                    withTimeoutOrNull(CAR_AUDIO_WAIT_MS) {
                        while (!delegate.isCarAudioReady()) delay(CAR_AUDIO_POLL_MS)
                        true
                    } == true
                if (isReady && delegate.player.mediaItemCount > 0) {
                    // A central do carro corta o começo do som logo depois de conectar.
                    delay(1500)
                    handleBluetoothAutoStart()
                    // Android 17 (set-hardening enable): verifica se a reprodução realmente iniciou
                    // quando o app está em segundo plano; caso bloqueada, oferece notificação 1-toque.
                    delay(1200)
                    val player = delegate.player
                    val startedPlaying =
                        player.isPlaying ||
                            (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
                    if (!startedPlaying && !delegate.isAppInForeground()) {
                        Timber.tag("CarMode").w("Background car autoplay did not start; posting tap-to-play fallback")
                        delegate.showCarTapToPlayFallback(deviceName)
                    }
                } else {
                    scheduleStopIfIdle()
                }
            }
    }

    private fun registerBluetoothReceiver() {
        if (bluetoothReceiverRegistered) return
        if (!delegate.hasBluetoothConnectPermission()) return

        delegate.registerBluetoothReceiver(bluetoothReceiver)
        bluetoothReceiverRegistered = true
    }

    private fun unregisterBluetoothReceiver() {
        if (!bluetoothReceiverRegistered) return
        delegate.unregisterBluetoothReceiver(bluetoothReceiver)
        bluetoothReceiverRegistered = false
    }

    fun updateWakeLock(renew: Boolean = false) {
        val state = delegate.player.playbackState
        val isActivePlayback =
            delegate.player.isPlaying ||
                (delegate.player.playWhenReady && state == Player.STATE_BUFFERING)
        val shouldHold = wakelockEnabled && isActivePlayback
        if (shouldHold) {
            if (renew || !delegate.isWakeLockHeld()) {
                delegate.acquireWakeLock()
            }
        } else if (delegate.isWakeLockHeld()) {
            delegate.releaseWakeLock()
        }
    }

    fun ensureStartedAsForeground() {
        if (hasCalledStartForeground) return
        val started = delegate.startForegroundPlaybackService()
        if (started) {
            hasCalledStartForeground = true
        }
    }

    fun promoteToStartedService() {
        delegate.startSelfService()
    }

    fun cancelIdleStop() {
        idleStopJob?.cancel()
        idleStopJob = null
    }

    fun hasResumablePlaybackNotification(): Boolean =
        MusicServiceNotification.hasResumablePlaybackNotification(delegate.player)

    private fun stopForegroundAndSelf() {
        cancelIdleStop()
        delegate.stopForegroundService()
        hasCalledStartForeground = false
        isStarted = false
        delegate.stopSelfService()
    }

    fun scheduleStopIfIdle() {
        if (hasBoundClients) return
        if (hasResumablePlaybackNotification()) {
            cancelIdleStop()
            promoteToStartedService()
            ensureStartedAsForeground()
            return
        }

        val state = delegate.player.playbackState
        val delayMs =
            when (state) {
                Player.STATE_ENDED, Player.STATE_IDLE -> 30_000L
                else -> 60_000L
            }

        cancelIdleStop()
        idleStopJob =
            scope.launch {
                delay(delayMs)
                if (hasBoundClients) return@launch
                if (hasResumablePlaybackNotification()) return@launch
                stopForegroundAndSelf()
            }
    }

    fun onCreate() {
        ioScope.launch {
            SplashGate.awaitSplashDone(5000L)
            delay(4000L)
            runCatching { delegate.downloadCache.keys }.getOrNull()?.forEach { key ->
                delegate.registerCacheListener(key)
            }
        }

        delegate.registerAudioDeviceCallback()
        audioDeviceCallbackRegistered = true

        // Sem startForeground incondicional: acordado por bind (widget/MediaBrowser/Auto) em background,
        // o Android 14+ lançaria ForegroundServiceStartNotAllowedException. A promoção acontece em
        // onStartCommand (startForegroundService) e ao iniciar reprodução.

        delegate.updateNotification()

        scope.launch(Dispatchers.IO) {
            val prefs = delegate.dataStore.data.first()
            val repeatMode = prefs[RepeatModeKey] ?: REPEAT_MODE_OFF
            val volume = (prefs[PlayerVolumeKey] ?: 1f).coerceIn(0f, 1f)
            val offload = prefs.effectiveAudioOffload()
            withContext(Dispatchers.Main) {
                delegate.player.repeatMode = repeatMode
                delegate.playerVolume.value = volume
                delegate.updateAudioOffload(offload)
            }
        }

        scope.launch {
            delegate.connectivityObserver.networkStatus.collect { isConnected ->
                delegate.isNetworkConnected.value = isConnected
                val currentNetwork = runCatching { delegate.connectivityManager.activeNetwork }.getOrNull()
                delegate.playbackRecoveryEngine.onNetworkStatusChanged(isConnected, currentNetwork)
            }
        }

        scope.launch {
            delegate.dataStore.data
                .map { (it[PlaybackSourceKey]?.toEnum(PlaybackSource.YT_MUSIC) ?: PlaybackSource.YT_MUSIC) to (it[LowDataModeKey] ?: false) }
                .collect { (source, lowData) ->
                    delegate.currentPlaybackSource = source
                    delegate.isLowDataEnabled = lowData
                }
        }

        combine(delegate.playerVolume, delegate.normalizeFactor, delegate.audioFocusVolumeFactor) { playerVolume, normalizeFactor, audioFocusVolumeFactor ->
            delegate.computeEffectivePlayerVolume(playerVolume, normalizeFactor, audioFocusVolumeFactor)
        }.collectLatest(scope) { finalVolume ->
            delegate.applyEffectiveVolume(finalVolume)
        }

        delegate.playerVolume.debounce(1000).collect(ioScope) { volume ->
            delegate.dataStore.edit { settings ->
                settings[PlayerVolumeKey] = volume
            }
        }

        delegate.currentSong.collect(scope) {
            delegate.updateNotification()
        }

        combine(
            delegate.currentMediaMetadata.distinctUntilChangedBy { it?.id },
            delegate.dataStore.data.map { (it[ShowLyricsKey] ?: false) || (it[ShowInlineLyricsKey] ?: true) }.distinctUntilChanged(),
            CarMode.isOpen,
        ) { mediaMetadata, showLyrics, carModeOpen ->
            Triple(mediaMetadata, showLyrics, carModeOpen)
        }.collectLatest(ioScope) { (mediaMetadata, showLyrics, carModeOpen) ->
            if (!carModeOpen && showLyrics && mediaMetadata != null && delegate.database
                    .lyrics(mediaMetadata.id)
                    .first() == null
            ) {
                val lyrics = delegate.lyricsHelper.getLyrics(mediaMetadata)
                if (lyrics.isNotBlank()) {
                    delegate.database.query {
                        insertLyricsIfAbsent(
                            id = mediaMetadata.id,
                            lyrics = lyrics,
                        )
                    }
                }
            }
        }

        delegate.dataStore.data
            .map { it[SkipSilenceKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { requestedSkip ->
                delegate.localPlayer.skipSilenceEnabled = requestedSkip
                delegate.secondaryCrossfadePlayer?.skipSilenceEnabled = requestedSkip
            }

        delegate.dataStore.data
            .map { it[PauseOnDeviceMuteKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                delegate.pauseOnDeviceMuteEnabled = enabled
                if (!enabled) {
                    delegate.wasAutoPausedByDeviceMute = false
                    delegate.removeMuteRecoveryObserver()
                } else {
                    delegate.onDeviceMuteChanged()
                }
            }

        delegate.dataStore.data
            .map { (it[DeviceMutePlaybackRecoveryVolumeKey] ?: 0).coerceIn(0, 100) }
            .distinctUntilChanged()
            .collectLatest(scope) { percent ->
                delegate.deviceMutePlaybackRecoveryVolumePercent = percent
            }

        delegate.dataStore.data
            .map { it[AutoStartOnBluetoothKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                autoStartOnBluetoothEnabled = enabled
                if (enabled) {
                    registerBluetoothReceiver()
                } else {
                    unregisterBluetoothReceiver()
                }
            }

        delegate.dataStore.data
            .map { it.effectiveAudioOffload() }
            .distinctUntilChanged()
            .collectLatest(scope) { delegate.updateAudioOffload(it) }

        delegate.dataStore.data
            .map { (it[PersistentQueueKey] ?: true) to (it[StopMusicOnTaskClearKey] ?: false) }
            .distinctUntilChanged()
            .collectLatest(scope) { (persistentQueue, stopOnTaskClear) ->
                persistentQueueEnabled = persistentQueue
                stopMusicOnTaskClearEnabled = stopOnTaskClear
            }

        delegate.dataStore.data
            .map { it[WakelockKey] ?: false }
            .distinctUntilChanged()
            .collectLatest(scope) { enabled ->
                wakelockEnabled = enabled
                updateWakeLock()
            }

        delegate.initLyricsPreloadManager()

        delegate.dataStore.data
            .map { prefs -> delegate.parseEqSettings(prefs) }
            .distinctUntilChanged()
            .collectLatest(scope) { settings ->
                delegate.desiredEqSettings.value = settings
                delegate.applyEqSettings(settings)
            }

        combine(
            delegate.currentMediaMetadata
                .map { it?.id }
                .distinctUntilChanged(),
            delegate.currentFormat,
            delegate.dataStore.data
                .map { it[AudioNormalizationKey] ?: false }
                .distinctUntilChanged(),
        ) { mediaId, format, normalizeAudio ->
            normalizeAudio to delegate.resolveAudioNormalizationFactor(mediaId, format, normalizeAudio)
        }.distinctUntilChanged()
            .collectLatest(scope) { (normalizeAudio, factor) ->
                delegate.audioNormalizationEnabled = normalizeAudio
                delegate.normalizeFactor.value = factor
            }

        delegate.dataStore.data
            .map { prefs ->
                (prefs[SmartTrimmerKey] ?: false) to (prefs[MaxSongCacheSizeKey] ?: 1024)
            }.debounce(300)
            .distinctUntilChanged()
            .collectLatest(ioScope) { (enabled, maxSongCacheSizeMb) ->
                if (!enabled) return@collectLatest
                if (maxSongCacheSizeMb <= 0 || maxSongCacheSizeMb == -1) return@collectLatest
                SplashGate.awaitSplashDone(5000L)
                delay(4000L)
                val bytesPerMb = 1024L * 1024L
                val safeSizeMb = maxSongCacheSizeMb.toLong().coerceAtMost(Long.MAX_VALUE / bytesPerMb)
                val limitBytes = safeSizeMb * bytesPerMb
                delegate.performTrimPlayerCache(limitBytes)
            }

        scope.launch(Dispatchers.IO) {
            runCatching {
                val shouldRestore = delegate.dataStore.data.first()[PersistentQueueKey] ?: true
                persistentQueueEnabled = shouldRestore
                if (shouldRestore) {
                    delegate.playerInitialized.first { it }
                    delegate.restorePersistentState()
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                Timber.tag(PlaybackConstants.TAG).w(error, "Failed to restore persisted queue, clearing data")
                delegate.isRestoringPersistentState = false
                delegate.cancelRestoredQueueHydration()
                delegate.clearQueuePersistenceFiles()
            }
            withContext(Dispatchers.Main) {
                delegate.queueRestoreCompleted.value = true
            }
        }

        scope.launch {
            delegate.playerInitialized.first { it }
            callbackFlow {
                val listener =
                    object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            trySend(isPlaying)
                        }
                    }
                trySend(delegate.player.isPlaying)
                delegate.player.addListener(listener)
                awaitClose { delegate.player.removeListener(listener) }
            }.distinctUntilChanged().collectLatest { playing ->
                if (!playing) return@collectLatest
                while (isActive) {
                    delay(10.seconds)
                    if (persistentQueueEnabled && delegate.player.isPlaying && delegate.player.mediaItemCount > 0) {
                        delegate.saveQueueToStorage()
                    }
                }
            }
        }
    }

    /**
     * Última gravação da fila sem bloquear a thread principal (antes: runBlocking com timeout, risco de
     * ANR): o estado é lido agora e o disco é escrito num escopo que sobrevive ao serviço.
     */
    private fun saveQueueFinal(caller: String) {
        if (!persistentQueueEnabled || delegate.player.mediaItemCount <= 0) return
        runCatching { delegate.saveFinalQueueDetached() }
            .onFailure { error -> Timber.tag(PlaybackConstants.TAG).w(error, "Final queue save failed in %s", caller) }
    }

    fun onDestroy(callSuper: () -> Unit) {
        delegate.cancelStreamPrefetch()
        callSuper()
        delegate.cancelEffectiveVolumeRamp()
        delegate.cancelPlayerCrossfade(resetVolume = false, resetPauseAtEnd = true)
        delegate.cancelAudioRouteRecovery()
        if (audioDeviceCallbackRegistered) {
            delegate.unregisterAudioDeviceCallback()
            audioDeviceCallbackRegistered = false
        }
        unregisterBluetoothReceiver()
        delegate.removeMuteRecoveryObserver()
        try {
            delegate.connectivityObserver.unregister()
        } catch (_: Exception) {
        }
        delegate.abandonPlaybackAudioFocus()
        try {
            delegate.releaseServiceAudioEffects()
        } catch (_: Exception) {
        }
        saveQueueFinal("onDestroy")
        try {
            delegate.releaseSession()
        } catch (_: Exception) {
        }
        try {
            if (delegate.isWakeLockHeld()) delegate.releaseWakeLock()
        } catch (_: Exception) {
        }
        try {
            delegate.releaseReserveAndTransitionDecks()
            delegate.removeDjFilterFromLocalPlayer()
            delegate.removePlayerListeners()
            delegate.releasePlayer()
            delegate.releaseAllCacheListeners()
        } catch (_: Exception) {
        }
        delegate.cancelScopeJob()
    }

    fun onBind(intent: Intent?, superBinder: IBinder?): IBinder? {
        hasBoundClients = true
        cancelIdleStop()
        val result = superBinder ?: delegate.serviceBinder
        val player = delegate.player
        if (player.mediaItemCount > 0 && player.currentMediaItem != null) {
            delegate.updateCurrentMediaMetadata(player.currentMetadata)
            scope.launch {
                delay(50)
                delegate.updateNotification()
            }
        }
        return result
    }

    fun onUnbind(intent: Intent?) {
        hasBoundClients = false
        scheduleStopIfIdle()
    }

    fun onRebind(intent: Intent?) {
        hasBoundClients = true
        cancelIdleStop()
    }

    fun onTaskRemoved(rootIntent: Intent?) {
        delegate.stopDownloadsOnTaskRemoved()
        val stopMusicOnTaskClear = stopMusicOnTaskClearEnabled

        try {
            if (PlaybackConstants.shouldStopServiceOnTaskRemoved(stopMusicOnTaskClear)) {
                runCatching { delegate.stopAndClearPlaybackSession(clearPersistentState = true) }
                stopForegroundAndSelf()
                return
            }

            saveQueueFinal("onTaskRemoved")
        } catch (_: Exception) {
        }
    }

    fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession =
        delegate.mediaLibrarySession

    private fun handleMediaNotificationDismissed(intent: Intent) {
        MusicServiceNotification.handleMediaNotificationDismissed(
            intent = intent,
            isPlaying = delegate.player.isPlaying,
            isForeground = delegate.isAppInForeground(),
            onDismissedWhilePausedInBackground = {
                delegate.handleMediaNotificationDismissedWhilePausedInBackground()
            },
        )
    }

    fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
        callSuper: () -> Unit,
    ): Int {
        isStarted = true
        if (intent?.action == MusicServiceNotification.ACTION_MEDIA_NOTIFICATION_DISMISSED) {
            handleMediaNotificationDismissed(intent)
            return Service.START_NOT_STICKY
        }

        if (intent?.action == CarConnectionReceiver.ACTION_CAR_CONNECTED) {
            val deviceName = runCatching { intent.getStringExtra(CarConnectionReceiver.EXTRA_CAR_DEVICE_NAME) }.getOrNull()
            // Sempre de novo: pausado, o serviço pode ter saído do primeiro plano e o sistema exige voltar.
            val promoted = delegate.startForegroundPlaybackService()
            hasCalledStartForeground = promoted || hasCalledStartForeground
            if (!promoted && !delegate.isAppInForeground()) {
                delegate.showCarTapToPlayFallback(deviceName)
            }
            startCarAutoplay(deviceName)
            callSuper()
            return Service.START_NOT_STICKY
        }

        val widgetAction = intent?.action?.takeIf { it.startsWith("re.muwmix.yuma.WIDGET_") }
        if (widgetAction != null) {
            // Como no carro: com a fila parada o serviço já saiu do primeiro plano, e quem chega por
            // startForegroundService sem voltar a ele derruba o app.
            hasCalledStartForeground = delegate.startForegroundPlaybackService() || hasCalledStartForeground
        } else {
            ensureStartedAsForeground()
        }
        if (widgetAction != null && !delegate.queueRestoreCompleted.value) {
            // App fechado: o widget acorda o serviço antes da fila salva voltar; tocar agora não faria nada.
            scope.launch {
                delegate.queueRestoreCompleted.first { it }
                handleWidgetAction(widgetAction)
            }
        } else if (widgetAction != null) {
            handleWidgetAction(widgetAction)
        }
        callSuper()
        return Service.START_NOT_STICKY
    }

    private fun handleWidgetAction(action: String) {
        val player = delegate.player
        when (action) {
            "re.muwmix.yuma.WIDGET_PLAY_PAUSE" -> {
                if (player.mediaItemCount > 0) player.togglePlayPause()
            }

            "re.muwmix.yuma.WIDGET_SKIP_NEXT" -> {
                if (player.hasNextMediaItem()) {
                    player.seekToNext()
                    player.prepare()
                    player.play()
                }
            }

            "re.muwmix.yuma.WIDGET_SKIP_PREV" -> {
                if (player.hasPreviousMediaItem()) {
                    player.seekToPrevious()
                    player.prepare()
                    player.play()
                }
            }
        }
        delegate.updateWidgetImmediate()
        if (!hasResumablePlaybackNotification()) {
            // Nada para tocar: tira o aviso provisório em vez de deixá-lo preso na barra.
            delegate.stopForegroundService()
            hasCalledStartForeground = false
            scheduleStopIfIdle()
        }
    }

    fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
        callSuper: (Boolean) -> Unit,
    ) {
        val keepInForeground = startInForegroundRequired || hasResumablePlaybackNotification()
        if (keepInForeground && !hasCalledStartForeground) {
            ensureStartedAsForeground()
        }
        callSuper(keepInForeground)
    }

    companion object {
        /** O Android Auto sem fio demora a assumir o som depois que o Bluetooth conecta. */
        private const val CAR_AUDIO_WAIT_MS = 45_000L
        private const val CAR_AUDIO_POLL_MS = 1_000L
    }
}
