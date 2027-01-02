/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:Suppress("DEPRECATION")

package re.muwmix.yuma.playback

import kotlinx.coroutines.flow.drop
import re.muwmix.yuma.App
import re.muwmix.yuma.constants.CrossmixStartLatencyMsKey
import re.muwmix.yuma.constants.CustomThemeColorKey
import re.muwmix.yuma.constants.DynamicThemeKey
import re.muwmix.yuma.playback.audio.PreferredDeviceGate
import re.muwmix.yuma.audiodsp.CustomEqualizerAudioProcessor
import re.muwmix.yuma.audiodsp.EightDAudioProcessor
import re.muwmix.yuma.audiodsp.LoudnessAudioProcessor
import re.muwmix.yuma.audiodsp.ReverbAudioProcessor
import re.muwmix.yuma.audiodsp.SpatialAudioProcessor
import re.muwmix.yuma.playback.crossmix.startLatencyFromStore
import re.muwmix.yuma.playback.crossmix.startLatencyToStore
import re.muwmix.yuma.playback.engine.ExoDeck
import re.muwmix.yuma.playback.engine.ExoDeckController
import re.muwmix.yuma.playback.engine.SafeTrackSelectionFactory
import re.muwmix.yuma.playback.recovery.PlaybackRecoveryEngine
import re.muwmix.yuma.playback.recovery.PlaybackStreamRecoveryTracker
import re.muwmix.yuma.playback.resolvers.updateActualPlaybackSources
import re.muwmix.yuma.playback.audio.*
import re.muwmix.yuma.playback.engine.*
import re.muwmix.yuma.playback.host.*
import re.muwmix.yuma.playback.listeners.*
import re.muwmix.yuma.playback.queue.*
import re.muwmix.yuma.playback.service.*
import re.muwmix.yuma.playback.tile.PlaybackTileState
import re.muwmix.yuma.playback.session.*

import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.net.ConnectivityManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.getSystemService
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Player.REPEAT_MODE_OFF
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.PlaybackStats
import androidx.media3.exoplayer.analytics.PlaybackStatsListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import dagger.hilt.android.AndroidEntryPoint
import re.muwmix.yuma.utils.PreferenceStore
import re.muwmix.yuma.widget.widgetTheme
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import re.muwmix.yuma.audiodsp.AudioDeck
import re.muwmix.yuma.audiodsp.AutomixPlan
import re.muwmix.yuma.audiodsp.shouldUseLegacyPath
import re.muwmix.yuma.playback.audio.syncCarAudioProfileForActiveOutput
import re.muwmix.yuma.ui.component.quality.audioQualityOf
import re.muwmix.yuma.playback.crossmix.TransitionSettings
import re.muwmix.yuma.playback.crossmix.transitionSettings
import re.muwmix.yuma.audiodsp.CrossfadeTarget
import re.muwmix.yuma.audiodsp.DeckController
import re.muwmix.yuma.audiodsp.DjFilterAudioProcessor
import re.muwmix.yuma.audiodsp.DualForwardingPlayer
import re.muwmix.yuma.constants.AudioPassFixedVolumeKey
import re.muwmix.yuma.constants.AudioPassMode
import re.muwmix.yuma.constants.AudioPassModeKey
import re.muwmix.yuma.constants.AudioPassRestoreKey
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.CarBluetoothAddressesKey
import re.muwmix.yuma.constants.CarEqAutoEnabledKey
import re.muwmix.yuma.constants.CarEqCustomCurvesJsonKey
import re.muwmix.yuma.constants.CarEqDefaultProfileKey
import re.muwmix.yuma.constants.CarEqDeviceMapJsonKey
import re.muwmix.yuma.constants.HiFiResamplerKey
import re.muwmix.yuma.constants.SleepTimerFadeKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlayerStreamClient
import re.muwmix.yuma.constants.PreferUsbDacKey
import re.muwmix.yuma.constants.TransitionMode
import re.muwmix.yuma.constants.DefaultPureSound
import re.muwmix.yuma.constants.PureSoundAppliedKey
import re.muwmix.yuma.constants.PureSoundKey
import re.muwmix.yuma.playback.audio.PureSound
import re.muwmix.yuma.playback.audio.applyPureSound
import re.muwmix.yuma.constants.ScreenOffVolumeSkipKey
import re.muwmix.yuma.constants.UsbPassthroughKey
import re.muwmix.yuma.playback.session.ScreenOffVolumeKeys
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.di.DownloadCache
import re.muwmix.yuma.di.PlayerCache
import re.muwmix.yuma.extensions.collect
import re.muwmix.yuma.extensions.currentMetadata
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.extensions.setOffloadEnabled
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.lyrics.LyricsHelper
import re.muwmix.yuma.car.isCarAudioReady
import re.muwmix.yuma.lyrics.LyricsPreloadManager
import re.muwmix.yuma.lyrics.language.LyricsTranslationUseCaseImpl
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.PersistPlayerState
import androidx.media3.common.Format
import re.muwmix.yuma.constants.AudioNormalizationKey
import re.muwmix.yuma.db.entities.codecLabel
import re.muwmix.yuma.playback.audio.AudioOutputs
import re.muwmix.yuma.playback.audio.AudioSignalPathState
import re.muwmix.yuma.playback.audio.BluetoothCodecWatcher
import re.muwmix.yuma.playback.audio.ServiceAudioPolicyHolder
import re.muwmix.yuma.playback.audio.SincResampler
import re.muwmix.yuma.playback.audio.StreamInspector
import re.muwmix.yuma.playback.audio.pass.AudioPass
import re.muwmix.yuma.playback.audio.pass.LabSound
import re.muwmix.yuma.playback.audio.pass.PassBlocker
import re.muwmix.yuma.playback.audio.pass.PassBlockersBefore
import re.muwmix.yuma.playback.audio.pass.SilencedByOutput
import re.muwmix.yuma.playback.audio.pass.clearPassBlockers
import re.muwmix.yuma.playback.audio.pass.enterPureOutput
import re.muwmix.yuma.playback.audio.pass.leavePureOutput
import re.muwmix.yuma.playback.audio.pass.passBlockersOf
import re.muwmix.yuma.playback.audio.pass.restorePassBlockers
import re.muwmix.yuma.playback.crossfade.isFullyCached
import re.muwmix.yuma.playback.crossfade.kickOffTrackAnalysis
import re.muwmix.yuma.playback.crossfade.kickOffUpcomingTrackAnalysis
import re.muwmix.yuma.playback.crossfade.registerCacheListenerForKey
import re.muwmix.yuma.playback.crossfade.unregisterAllCacheListeners
import re.muwmix.yuma.playback.crossmix.CrossmixDirector
import re.muwmix.yuma.playback.crossmix.CrossmixSettings
import re.muwmix.yuma.playback.crossmix.CrossmixTransitionAudioProcessor
import re.muwmix.yuma.playback.engine.PlayerEngineHolder
import re.muwmix.yuma.playback.history.PlaybackHistoryStore
import re.muwmix.yuma.playback.host.ServiceConfigCollector
import re.muwmix.yuma.playback.queues.EmptyQueue
import re.muwmix.yuma.playback.queues.Queue
import re.muwmix.yuma.playback.queues.SpotifyQueue
import re.muwmix.yuma.playback.session.ServiceSessionHolder
import re.muwmix.yuma.playback.smart.TrackAnalyzer
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.utils.NetworkConnectivityObserver
import re.muwmix.yuma.utils.ProxyAuth
import re.muwmix.yuma.utils.SyncUtils
import re.muwmix.yuma.utils.YTPlayerUtils
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.get
import re.muwmix.yuma.utils.isLocalMediaId
import re.muwmix.yuma.utils.reportException
import re.muwmix.yuma.widget.LoadWidgetInsightsUseCase
import okhttp3.OkHttpClient

internal typealias PendingHistoryFinalization = re.muwmix.yuma.playback.history.PendingHistoryFinalization
internal typealias ImmediateHistoryResult = re.muwmix.yuma.playback.history.ImmediateHistoryResult

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class, UnstableApi::class)
@AndroidEntryPoint
class MusicService :
    MediaLibraryService(),
    MusicServiceLifecycle.Delegate {
    @Inject
    override lateinit var database: MusicDatabase

    @Inject
    override lateinit var lyricsHelper: LyricsHelper

    @Inject
    lateinit var syncUtils: SyncUtils

    @Inject
    internal lateinit var downloadCanceller: dagger.Lazy<re.muwmix.yuma.download.DownloadCanceller>

    @Inject
    internal lateinit var downloadedTrackCatalog: dagger.Lazy<re.muwmix.yuma.download.DownloadedTrackCatalog>

    @Inject
    lateinit var dislikeStore: re.muwmix.yuma.utils.DislikeStore

    @Inject
    lateinit var mediaLibrarySessionCallback: MediaLibrarySessionCallback

    @Inject
    internal lateinit var losslessStreamResolver: re.muwmix.yuma.playback.resolvers.LosslessStreamResolver

    @Inject
    internal lateinit var loadWidgetInsightsUseCase: LoadWidgetInsightsUseCase

    @Inject
    lateinit var equalizerService: EqualizerService

    @Inject
    lateinit var audioFxService: AudioFxService

    @Inject
    lateinit var audioLabStore: AudioLabStore

    val isEqualizerServiceActive: Boolean
        get() = runCatching { equalizerService.isEnabled() }.getOrDefault(false)

    fun releaseEqualizerService() {
        runCatching { equalizerService.release() }
    }

    internal var scopeJob = newScopeJob()
    internal var scope = CoroutineScope(Dispatchers.Main + scopeJob)
    internal var ioScope = CoroutineScope(Dispatchers.IO + scopeJob)

    val audioOutputs by lazy { AudioOutputs(this) }
    val bluetoothCodecWatcher by lazy { BluetoothCodecWatcher(this) }
    val audioPass by lazy { AudioPass(this, audioOutputs) }

    private val _passBlockers = MutableStateFlow<Set<PassBlocker>>(emptySet())
    val passBlockers: StateFlow<Set<PassBlocker>> = _passBlockers.asStateFlow()

    var preferredDeviceId: Int? = null
        private set

    fun setPreferredAudioDevice(deviceId: Int?) {
        preferredDeviceId = deviceId
        audioOutputs.select(deviceId)
    }

    private val preferredDeviceGate = PreferredDeviceGate<ExoPlayer>()

    private fun applyOutputRoute(device: AudioDeviceInfo?) {
        val players = listOfNotNull(if (playerEngineHolder.isLocalPlayerInitialized) localPlayer else null, secondaryCrossfadePlayer)
        players.filter { preferredDeviceGate.shouldApply(it, device?.id) }.forEach { it.setPreferredAudioDevice(device) }
    }

    internal val playbackParametersFlow = MutableStateFlow(PlaybackParameters.DEFAULT)
    internal var activePlaybackStatsListener: PlaybackStatsListener? = null

    internal fun transferPlaybackStatsListener(
        incoming: ExoPlayer,
        outgoing: ExoPlayer,
    ) {
        activePlaybackStatsListener?.let { old ->
            runCatching { outgoing.removeAnalyticsListener(old) }
        }
        val next = PlaybackStatsListener(false, playerListeners)
        activePlaybackStatsListener = next
        incoming.addAnalyticsListener(next)
    }

    fun clearPassBlockers() {
        // Lido antes de limpar: a gravação roda depois, e guardaria o equalizador já desligado.
        val lab = audioLabStore.ownState
        val volume = playerVolume.value
        val params = playbackParametersFlow.value
        scope.launch {
            dataStore.edit { prefs ->
                prefs[AudioPassRestoreKey] =
                    passJson.encodeToString(PassBlockersBefore.of(prefs, lab, volume, params.speed, params.pitch))
                prefs.clearPassBlockers()
            }
        }
        audioLabStore.clearPassBlockers()
        playerVolume.value = 1f
        if (playerEngineHolder.isLocalPlayerInitialized) {
            localPlayer.playbackParameters = PlaybackParameters.DEFAULT
            playbackParametersFlow.value = PlaybackParameters.DEFAULT
        }
    }

    fun restorePassBlockers() {
        scope.launch {
            var before: PassBlockersBefore? = null
            dataStore.edit { prefs ->
                before = prefs[AudioPassRestoreKey]?.let { runCatching { passJson.decodeFromString<PassBlockersBefore>(it) }.getOrNull() }
                before?.let(prefs::restorePassBlockers)
                prefs.remove(AudioPassRestoreKey)
            }
            before?.let {
                audioLabStore.restorePassBlockers(it)
                playerVolume.value = it.playerVolume
                if (playerEngineHolder.isLocalPlayerInitialized) {
                    val restoredParams = PlaybackParameters(it.speed, it.pitch)
                    localPlayer.playbackParameters = restoredParams
                    playbackParametersFlow.value = restoredParams
                }
            }
        }
    }

    /**
     * Liga/desliga o "Áudio Puro". Ligar desliga equalizador, efeitos, normalização, pular silêncio,
     * transições e economia de dados, volta velocidade/tom a 1x e pede a qualidade máxima.
     */
    fun setPureSound(enabled: Boolean) {
        if (!enabled) {
            scope.launch { dataStore.edit { it[PureSoundKey] = false } }
            return
        }
        scope.launch {
            audioLabStore.awaitState()
            dataStore.edit { it.applyPureSound() }
            audioLabStore.clearPassBlockers()
        }
        if (playerEngineHolder.isLocalPlayerInitialized) {
            localPlayer.playbackParameters = PlaybackParameters.DEFAULT
            playbackParametersFlow.value = PlaybackParameters.DEFAULT
        }
    }

    /** Aplica o áudio puro uma vez nas instalações que já existiam e mantém o interruptor honesto. */
    private fun observePureSound() {
        scope.launch {
            audioLabStore.awaitState()
            val prefs = dataStore.data.first()
            if (prefs[PureSoundAppliedKey] != true && (prefs[PureSoundKey] ?: DefaultPureSound)) {
                setPureSound(true)
            }
        }
        val labSound = combine(audioLabStore.state, playbackParametersFlow) { state, params ->
            LabSound.of(state, params.speed, params.pitch)
        }
        combine(dataStore.data, labSound) { prefs, lab ->
            (prefs[PureSoundKey] ?: DefaultPureSound) && prefs[PureSoundAppliedKey] == true && PureSound.brokenBy(prefs, lab)
        }.distinctUntilChanged()
            .collect(scope) { broken ->
                // o usuário ligou um efeito por conta própria: o som deixa de ser puro, e o interruptor mostra isso
                if (broken) dataStore.edit { it[PureSoundKey] = false }
            }
    }

    val canRestorePassBlockers: Flow<Boolean> by lazy {
        dataStore.data.map { it[AudioPassRestoreKey] != null }.distinctUntilChanged()
    }

    internal val currentPlaybackSourceFlow = MutableStateFlow(PlaybackSource.YT_MUSIC)
    override var currentPlaybackSource: PlaybackSource
        get() = currentPlaybackSourceFlow.value
        set(value) { currentPlaybackSourceFlow.value = value }

    internal val actualPlaybackSources = MutableStateFlow<Map<String, PlaybackSource>>(emptyMap())
    internal var flacUpgradeJob: Job? = null

    @Volatile
    internal var isPlayerPlayingSnapshot: Boolean = false

    internal fun isPlayerPlayingThreadSafe(): Boolean =
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            val playing = if (playerInitialized.value) player.isPlaying else false
            isPlayerPlayingSnapshot = playing
            playing
        } else {
            isPlayerPlayingSnapshot
        }

    internal fun setActualPlaybackSource(mediaId: String, source: PlaybackSource) {
        if (mediaId.isBlank()) return
        val currentPlayingId =
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper() && playerInitialized.value) {
                player.currentMediaItem?.mediaId ?: currentMediaMetadata.value?.id
            } else {
                currentMediaMetadata.value?.id
            }
        actualPlaybackSources.update { current ->
            updateActualPlaybackSources(current, mediaId, source, currentPlayingId)
        }
    }

    private var isBecomingNoisyRegistered = false
    private val becomingNoisyReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            if (intent.action == android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                player.pause()
            }
        }
    }

    internal val configCollector by lazy {
        ServiceConfigCollector(
            context = this,
            scope = scope,
            database = database,
            dataStore = dataStore,
            actualPlaybackSources = actualPlaybackSources,
            onFlacStreamingQualityChanged = {
                losslessUrlCache.clear()
                losslessStreamResolver.clearNegativeCache()
                upgradeCurrentTrackToFlac()
            },
        )
    }

    internal val audioPolicyHolder by lazy {
        ServiceAudioPolicyHolder(
            context = this,
            scope = scope,
            ioScope = ioScope,
            dataStore = dataStore,
            ensureAudioEffects = { ensureAudioEffects(it, forceForUi = true) },
            desiredEqSettings = configCollector.desiredEqSettings,
        )
    }

    internal val playerEngineHolder = PlayerEngineHolder()
    internal val serviceSessionHolder = ServiceSessionHolder()

    internal var audioManager: AudioManager get() = audioPolicyHolder.audioManager; set(v) { audioPolicyHolder.audioManager = v }
    internal var audioFocusRequest: AudioFocusRequest? get() = audioPolicyHolder.audioFocusRequest; set(v) { audioPolicyHolder.audioFocusRequest = v }
    internal var lastAudioFocusState: Int get() = audioPolicyHolder.lastAudioFocusState; set(v) { audioPolicyHolder.lastAudioFocusState = v }
    internal var wasPlayingBeforeAudioFocusLoss: Boolean get() = audioPolicyHolder.wasPlayingBeforeAudioFocusLoss; set(v) { audioPolicyHolder.wasPlayingBeforeAudioFocusLoss = v }
    override var pauseOnDeviceMuteEnabled: Boolean get() = audioPolicyHolder.pauseOnDeviceMuteEnabled; set(v) { audioPolicyHolder.pauseOnDeviceMuteEnabled = v }
    override var deviceMutePlaybackRecoveryVolumePercent: Int get() = audioPolicyHolder.deviceMutePlaybackRecoveryVolumePercent; set(v) { audioPolicyHolder.deviceMutePlaybackRecoveryVolumePercent = v }
    override var wasAutoPausedByDeviceMute: Boolean get() = audioPolicyHolder.wasAutoPausedByDeviceMute; set(v) { audioPolicyHolder.wasAutoPausedByDeviceMute = v }
    internal var muteRecoveryObserver: ContentObserver? get() = audioPolicyHolder.muteRecoveryObserver; set(v) { audioPolicyHolder.muteRecoveryObserver = v }
    internal var lastDeviceMutePlaybackNoticeAtElapsedMs: Long get() = audioPolicyHolder.lastDeviceMutePlaybackNoticeAtElapsedMs; set(v) { audioPolicyHolder.lastDeviceMutePlaybackNoticeAtElapsedMs = v }
    internal var hasAudioFocus: Boolean get() = audioPolicyHolder.hasAudioFocus; set(v) { audioPolicyHolder.hasAudioFocus = v }
    internal val autoStartOnBluetoothEnabled: Boolean get() = serviceLifecycle.autoStartOnBluetoothEnabled
    private var wakeLock: PowerManager.WakeLock? = null
    internal var audioRouteRecoveryJob: Job? get() = audioPolicyHolder.audioRouteRecoveryJob; set(v) { audioPolicyHolder.audioRouteRecoveryJob = v }
    internal var audiblePlaybackRecoveryJob: Job? get() = audioPolicyHolder.audiblePlaybackRecoveryJob; set(v) { audioPolicyHolder.audiblePlaybackRecoveryJob = v }
    internal var lastAudioOutputDeviceSignature: String? get() = audioPolicyHolder.lastAudioOutputDeviceSignature; set(v) { audioPolicyHolder.lastAudioOutputDeviceSignature = v }

    internal val serviceLifecycle: MusicServiceLifecycle by lazy {
        MusicServiceLifecycle(
            scope = scope,
            ioScope = ioScope,
            delegate = this,
        )
    }
    private val binder = MusicBinder()

    override lateinit var connectivityManager: ConnectivityManager
    override lateinit var connectivityObserver: NetworkConnectivityObserver
    override val isNetworkConnected = MutableStateFlow(false)
    val waitingForNetworkConnection: MutableStateFlow<Boolean> get() = playbackRecoveryEngine.waitingForNetworkConnection
    internal var networkStallRecoveryJob: Job? get() = playbackRecoveryEngine.networkStallRecoveryJob; set(value) { playbackRecoveryEngine.networkStallRecoveryJob = value }

    override val playbackRecoveryEngine: PlaybackRecoveryEngine by lazy {
        createPlaybackRecoveryEngine()
    }

    internal val audioQuality: AudioQuality get() = configCollector.audioQuality
    internal val preferredStreamClient: PlayerStreamClient get() = configCollector.preferredStreamClient
    internal val enableMemoryCache: Boolean get() = configCollector.enableMemoryCache
    internal val losslessUrlCache get() = playerEngineHolder.losslessUrlCache
    @Volatile override var isLowDataEnabled: Boolean = true
    internal val extractorPlaybackUrlCache get() = playerEngineHolder.extractorPlaybackUrlCache
    internal val remotePlaybackTrackingUrlCache get() = playerEngineHolder.remotePlaybackTrackingUrlCache
    internal val contentLengthCache get() = playerEngineHolder.contentLengthCache
    internal fun invalidatePlaybackUrlCache(mediaId: String) = playerEngineHolder.invalidatePlaybackUrlCache(mediaId)
    internal fun invalidateLosslessUrlCache(mediaId: String) = playerEngineHolder.invalidateLosslessUrlCache(mediaId)
    internal val streamingExtractionManager get() = playerEngineHolder.streamingExtractionManager
    internal val mediaOkHttpClient: OkHttpClient get() = playerEngineHolder.mediaOkHttpClient
    internal val extractorMediaOkHttpClient: OkHttpClient get() = playerEngineHolder.extractorMediaOkHttpClient

    internal var currentQueue: Queue = EmptyQueue
    var queueTitle: String? = null
    var queueOriginRoute: String? = null
    @Volatile
    internal var isInitializingQueue = false

    @Volatile
    override var isRestoringPersistentState = false

    @Volatile
    internal var isHydratingRestoredQueue = false
    internal val restoredQueueHydrationGeneration = AtomicLong(0L)
    internal var restoredQueueBackfillJob: Job? = null

    @Volatile
    internal var suppressAutoPlayback = false

    internal val playbackStreamRecoveryTracker = PlaybackStreamRecoveryTracker()
    internal val queuePersistenceStore: QueuePersistenceStore by lazy {
        createQueuePersistenceStore()
    }
    internal val historyCoordinator = re.muwmix.yuma.playback.history.ServicePlaybackHistoryCoordinator()

    override val currentMediaMetadata: MutableStateFlow<re.muwmix.yuma.models.MediaMetadata?> get() = configCollector.currentMediaMetadata
    override val queueRestoreCompleted = MutableStateFlow(false)
    val infiniteQueueLoading = MutableStateFlow(false)
    val previousQueueLoading = MutableStateFlow(false)
    internal var infiniteQueueJob: Job? = null
    override val playerInitialized = MutableStateFlow(false)
    override val currentSong: StateFlow<Song?> get() = configCollector.currentSong
    override val currentFormat: kotlinx.coroutines.flow.Flow<FormatEntity?> get() = configCollector.currentFormat

    override val normalizeFactor: MutableStateFlow<Float> get() = audioPolicyHolder.normalizeFactor
    internal val audioNormalizationFactorCache: ConcurrentHashMap<String, Float> get() = audioPolicyHolder.audioNormalizationFactorCache
    override var audioNormalizationEnabled: Boolean get() = audioPolicyHolder.audioNormalizationEnabled; set(v) { audioPolicyHolder.audioNormalizationEnabled = v }
    override var playerVolume: MutableStateFlow<Float> get() = audioPolicyHolder.playerVolume; set(v) { audioPolicyHolder.playerVolume = v }
    override val audioFocusVolumeFactor: MutableStateFlow<Float> get() = audioPolicyHolder.audioFocusVolumeFactor
    internal var sleepFadeFactor: Float get() = audioPolicyHolder.sleepFadeFactor; set(v) { audioPolicyHolder.sleepFadeFactor = v }
    internal var effectiveVolumeRampJob: Job? get() = audioPolicyHolder.effectiveVolumeRampJob; set(v) { audioPolicyHolder.effectiveVolumeRampJob = v }
    internal var crossfadeEnabled = false
    internal var automixEnabled = false
    internal var automixTransitionPreset = "auto"
    internal var activeAutomixPlan: AutomixPlan? = null
    internal var crossfadeDurationMs = 0L
    internal var crossfadeGapless = false
    internal var crossfadeTriggerJob: Job? = null
    internal var upcomingAnalysisDebounceJob: Job? = null
    internal var activeCrossfadeScheduledKey: Pair<String, CrossfadeTarget>? = null
    internal var crossfadeJob: Job? = null
    internal var controller: DeckController get() = playerEngineHolder.controller; set(v) { playerEngineHolder.controller = v }
    val isControllerInitialized: Boolean get() = playerEngineHolder.isControllerInitialized
    val activeDeck: AudioDeck get() = playerEngineHolder.activeDeck
    val transitionDeck: AudioDeck? get() = playerEngineHolder.transitionDeck

    override val secondaryCrossfadePlayer: ExoPlayer? get() = playerEngineHolder.secondaryCrossfadePlayer
    internal var secondaryCrossfadeTarget: CrossfadeTarget? get() = playerEngineHolder.secondaryCrossfadeTarget; set(v) { playerEngineHolder.secondaryCrossfadeTarget = v }

    internal var secondaryPreparationFailedMediaId: String? = null
    internal var hasPreparedSecondaryPlayer: Boolean = false
    private val isCrossfadingFlow = MutableStateFlow(false)
    internal var isCrossfading = false
        set(value) {
            field = value
            isCrossfadingFlow.value = value
        }
    internal var crossfadeHandoffInProgress = false
    internal var crossfadeBaseVolume = 1f
    internal var crossfadeIncomingBaseVolume = 1f
    internal var crossfadeProgress = 0f
    internal var crossfadePlaybackRequested = false
    internal val djFilterByPlayer: ConcurrentHashMap<ExoPlayer, DjFilterAudioProcessor> get() = playerEngineHolder.djFilterByPlayer
    val crossmixProcessorByPlayer: ConcurrentHashMap<ExoPlayer, CrossmixTransitionAudioProcessor>
        get() = playerEngineHolder.crossmixProcessorByPlayer

    fun crossmixProcessorFor(player: Player?): CrossmixTransitionAudioProcessor? =
        playerEngineHolder.crossmixProcessorFor(player)

    var transitionMode: TransitionMode = TransitionMode.OFF
        internal set

    var crossmixSettings: CrossmixSettings = CrossmixSettings.Default
        internal set

    lateinit var crossmixDirector: CrossmixDirector

    val isCrossmixDirectorInitialized: Boolean get() = ::crossmixDirector.isInitialized

    private val _crossmixStatus = MutableStateFlow<String?>(null)
    val crossmixStatus: StateFlow<String?> = _crossmixStatus.asStateFlow()

    val crossmixMixing = MutableStateFlow(false)

    val isMixing: StateFlow<Boolean> =
        combine(crossmixMixing, isCrossfadingFlow) { crossmix, crossfade ->
            crossmix || crossfade
        }.stateIn(scope, SharingStarted.Eagerly, false)

    internal data class StreamProcessingSnapshot(
        val isResampling: Boolean = false,
        val inRate: Int = 0,
        val outRate: Int = 0,
        val dithered: Boolean = false,
    )

    internal data class PlayerStreamTelemetry(
        val sourceFormat: Format? = null,
        val sinkFormat: Format? = null,
        val processing: StreamProcessingSnapshot = StreamProcessingSnapshot(),
    )

    internal inner class DeckStreamInspector : StreamInspector {
        @Volatile
        var owner: ExoPlayer? = null

        @Volatile
        var snapshot = PlayerStreamTelemetry()

        /** o equalizador deste deck, registrado no [equalizerService] até o deck ser liberado */
        var equalizer: CustomEqualizerAudioProcessor? = null

        override fun onSourceFormatChanged(format: Format?) {
            snapshot = snapshot.copy(sourceFormat = format)
            if (isPlayerInitialized() && owner === localPlayer) {
                streamSourceFormatFlow.value = format
            }
        }

        override fun onSinkConfigured(format: Format) {
            snapshot = snapshot.copy(sinkFormat = format)
            if (isPlayerInitialized() && owner === localPlayer) {
                streamSinkFormatFlow.value = format
            }
        }

        override fun onProcessing(resampler: SincResampler?, dithered: Boolean) {
            val proc = StreamProcessingSnapshot(
                isResampling = resampler != null,
                inRate = resampler?.inRate ?: 0,
                outRate = resampler?.outRate ?: 0,
                dithered = dithered,
            )
            snapshot = snapshot.copy(processing = proc)
            if (isPlayerInitialized() && owner === localPlayer) {
                streamProcessingFlow.value = proc
            }
        }

        override fun onHiResReconfigureNeeded() {
            if (isPlayerInitialized() && owner === localPlayer) {
                scope.launch(Dispatchers.Main) {
                    reconfigurePlayerForHiResIfNeeded()
                }
            }
        }
    }

    private val streamSourceFormatFlow = MutableStateFlow<Format?>(null)
    private val streamSinkFormatFlow = MutableStateFlow<Format?>(null)
    private val streamProcessingFlow = MutableStateFlow(StreamProcessingSnapshot())
    private val streamInspectorsByPlayer = ConcurrentHashMap<ExoPlayer, DeckStreamInspector>()

    internal fun createDeckStreamInspector(): DeckStreamInspector = DeckStreamInspector()

    internal fun registerStreamInspector(player: ExoPlayer, inspector: DeckStreamInspector) {
        inspector.owner = player
        streamInspectorsByPlayer[player] = inspector
    }

    /** O deck vai ser liberado: solta tudo o que foi registrado para ele. */
    internal fun unregisterStreamInspector(player: ExoPlayer) {
        val inspector = streamInspectorsByPlayer.remove(player) ?: return
        inspector.owner = null
        inspector.equalizer?.let(equalizerService::removeAudioProcessor)
        inspector.equalizer = null
    }

    internal fun publishStreamTelemetry(player: ExoPlayer) {
        val snapshot = streamInspectorsByPlayer[player]?.snapshot ?: PlayerStreamTelemetry()
        streamSourceFormatFlow.value = snapshot.sourceFormat
        streamSinkFormatFlow.value = snapshot.sinkFormat
        streamProcessingFlow.value = snapshot.processing
    }

    private val _audioSignalPath = MutableStateFlow(AudioSignalPathState())
    val audioSignalPath: StateFlow<AudioSignalPathState> = _audioSignalPath.asStateFlow()

    private val _transitionMarker = MutableStateFlow<TransitionMarker?>(null)
    val transitionMarker: StateFlow<TransitionMarker?> = _transitionMarker.asStateFlow()

    internal fun updateTransitionMarker(marker: TransitionMarker?) {
        val blocked = when (transitionMode) {
            TransitionMode.OFF -> true
            TransitionMode.CROSSMIX -> isCrossmixLogicallyBlocked() || isCrossfading
            TransitionMode.CROSSFADE, TransitionMode.AUTOMIX -> !crossfadeEnabled
        }
        _transitionMarker.value = if (blocked) null else marker?.takeIf { it.mediaId.isNotBlank() && it.positionMs > 0L }
    }

    internal fun isCrossmixLogicallyBlocked(): Boolean =
        !isPlayerInitialized() ||
            player.repeatMode == Player.REPEAT_MODE_ONE ||
            sleepTimer.pauseWhenSongEnd.value

    fun testCrossmix() {
        if (::crossmixDirector.isInitialized) {
            crossmixDirector.testMix()
        }
    }
    internal var lyricsPreloadManager: LyricsPreloadManager? = null
    internal var streamPrefetcher: StreamPrefetcher? = null
    internal val placeholderLookahead by lazy { SpotifyPlaceholderLookahead(this) }
    internal val musicVideoSongSwapper by lazy { re.muwmix.yuma.playback.queue.MusicVideoSongSwapper(this) }
    internal lateinit var playerListeners: MusicServicePlayerListeners

    internal val secondaryCrossfadeListener: Player.Listener get() = playerListeners.secondaryCrossfadeListener

    override fun isAppInForeground(): Boolean {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val appProcesses = activityManager.runningAppProcesses ?: return false
        return appProcesses.any { processInfo ->
            processInfo.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND &&
                processInfo.processName == packageName
        }
    }

    internal fun promptLoginRecovery(
        mediaId: String,
        targetUrl: String,
    ) {
        playbackRecoveryEngine.promptLoginRecovery(mediaId, targetUrl)
    }

    lateinit var sleepTimer: AdvancedSleepTimer

    internal fun isSleepTimerStoppingAtSongEnd(): Boolean =
        ::sleepTimer.isInitialized && sleepTimer.pauseWhenSongEnd.value

    @Inject
    @PlayerCache
    lateinit var playerCache: Cache

    // Copia thread-safe dos metadados da fila, atualizada na main thread a cada mudanca de timeline.
    // O resolver de FLAC le daqui no thread do loader, sem pular para a main thread (risco de ANR/deadlock).
    internal val queueMetadataSnapshot = ConcurrentHashMap<String, MediaMetadata>()

    private fun refreshQueueMetadataSnapshot() {
        val current = player
        val fresh = HashMap<String, MediaMetadata>(current.mediaItemCount)
        for (i in 0 until current.mediaItemCount) {
            val item = runCatching { current.getMediaItemAt(i) }.getOrNull() ?: continue
            item.metadata?.let { fresh[item.mediaId] = it }
        }
        queueMetadataSnapshot.keys.retainAll(fresh.keys)
        queueMetadataSnapshot.putAll(fresh)
    }

    @Inject
    @DownloadCache
    override lateinit var downloadCache: Cache

    internal val registeredCacheKeys: MutableSet<String> get() = playbackRecoveryEngine.registeredCacheKeys

    internal val automixCacheListener: Cache.Listener by lazy {
        playbackRecoveryEngine.createAutomixCacheListener(
            tag = PlaybackConstants.TAG,
            flacCacheKeyPrefix = FLAC_CACHE_KEY_PREFIX,
        ) { cache, key, mediaId ->
            if (secondaryPreparationFailedMediaId == mediaId) {
                secondaryPreparationFailedMediaId = null
                scope.launch { scheduleCrossfade() }
            }
            if (cache !== playerCache && isFullyCached(cache, key)) {
                if (!TrackAnalyzer.hasCached(mediaId)) {
                    kickOffTrackAnalysis(mediaId)
                }
            }
        }
    }

    override var localPlayer: ExoPlayer get() = playerEngineHolder.localPlayer; internal set(value) { playerEngineHolder.localPlayer = value }
    override var player: Player get() = playerEngineHolder.player; internal set(value) { playerEngineHolder.player = value }

    internal fun transferAudioEffects(to: ExoPlayer) {
        playerEngineHolder.transferAudioEffects(to, audioEffectPlayerListener)
    }
    internal val mediaSession: MediaLibrarySession get() = serviceSessionHolder.mediaSession

    internal var isAudioEffectSessionOpened: Boolean get() = audioPolicyHolder.isAudioEffectSessionOpened; set(v) { audioPolicyHolder.isAudioEffectSessionOpened = v }
    internal var openedAudioSessionId: Int? get() = audioPolicyHolder.openedAudioSessionId; set(v) { audioPolicyHolder.openedAudioSessionId = v }
    val eqCapabilities: MutableStateFlow<EqCapabilities?> get() = audioPolicyHolder.eqCapabilities

    fun ensureAudioEffectsForUi() {
        if (!isPlayerInitialized()) return
        val sessionId = localPlayer.audioSessionId
        if (sessionId > 0) {
            ensureAudioEffects(sessionId, forceForUi = true)
        }
    }
    override val desiredEqSettings: MutableStateFlow<EqSettings> get() = audioPolicyHolder.desiredEqSettings
    internal var audioEffectsSessionId: Int? get() = audioPolicyHolder.audioEffectsSessionId; set(v) { audioPolicyHolder.audioEffectsSessionId = v }
    internal var audioEffectsInitializationJob: Job? get() = audioPolicyHolder.audioEffectsInitializationJob; set(v) { audioPolicyHolder.audioEffectsInitializationJob = v }
    internal var equalizer: Equalizer? get() = audioPolicyHolder.equalizer; set(v) { audioPolicyHolder.equalizer = v }
    internal var bassBoost: BassBoost? get() = audioPolicyHolder.bassBoost; set(v) { audioPolicyHolder.bassBoost = v }
    internal var virtualizer: Virtualizer? get() = audioPolicyHolder.virtualizer; set(v) { audioPolicyHolder.virtualizer = v }
    internal var loudnessEnhancer: LoudnessEnhancer? get() = audioPolicyHolder.loudnessEnhancer; set(v) { audioPolicyHolder.loudnessEnhancer = v }
    internal val audioEffectPlayerListener: Player.Listener get() = playerListeners.audioEffectPlayerListener

    internal lateinit var widgetUpdater: MusicServiceWidgetUpdater

    val autoAddedMediaIds: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    internal var consecutivePlaybackErr: Int get() = playbackRecoveryEngine.consecutivePlaybackErrorCount; set(value) { playbackRecoveryEngine.consecutivePlaybackErr = value }

    val maxSafeGainFactor: Float get() = audioPolicyHolder.maxSafeGainFactor

    internal fun ensureStartedAsForeground() = serviceLifecycle.ensureStartedAsForeground()
    internal fun promoteToStartedService() = serviceLifecycle.promoteToStartedService()
    internal fun cancelIdleStop() = serviceLifecycle.cancelIdleStop()
    internal fun hasResumablePlaybackNotification(): Boolean = serviceLifecycle.hasResumablePlaybackNotification()
    internal fun scheduleStopIfIdle() = serviceLifecycle.scheduleStopIfIdle()

    override fun onCreate() {
        super.onCreate()
        SpotifyPlaceholders.isOnline = { isNetworkConnected.value }
        SpotifyPlaybackResolver.attachDatabase(database)
        val timingStartNanos = if (re.muwmix.yuma.BuildConfig.DEBUG) {
            val t = PlaybackTiming.nowNanos()
            PlaybackTiming.log("SERVICE_CREATE_START", startNanos = PlaybackTiming.processStartNanos.takeIf { it > 0L } ?: t)
            t
        } else 0L
        ProxyAuth.init()
        ensureScopesActive()
        // Aquece o catálogo de FLAC/MP3 baixados em segundo plano para o Local-First responder em <1 ms na Busca.
        scope.launch(Dispatchers.IO) { runCatching { downloadedTrackCatalog.get().current() } }

        try {
            MusicServiceNotification.createNotificationChannels(
                context = this,
                notificationManager = getSystemService(NotificationManager::class.java),
            )
        } catch (e: Exception) {
            reportException(e)
        }

        audioOutputs.onRouteChanged = ::applyOutputRoute
        audioOutputs.preferUsb = dataStore.get(PreferUsbDacKey, false)
        audioOutputs.passthrough = dataStore.get(UsbPassthroughKey, false)
        audioOutputs.resampler = dataStore.get(HiFiResamplerKey, false)
        audioOutputs.start()
        bluetoothCodecWatcher.start()
        scope.launch {
            bluetoothCodecWatcher.state.collect { btState ->
                val codec = (btState as? BluetoothCodecWatcher.State.Known)?.codec
                audioOutputs.updateBluetoothCodec(codec?.sampleRate, codec?.bits)
            }
        }
        audioPass.start()
        scope.launch {
            dataStore.data
                .map { prefs ->
                    listOf(
                        prefs[PureSoundKey] ?: DefaultPureSound,
                        prefs[CarEqAutoEnabledKey] ?: true,
                        prefs[CarEqDefaultProfileKey] ?: re.muwmix.yuma.car.CarAudioProfiles.AUTO_DETECT_ID,
                        prefs[CarEqDeviceMapJsonKey].orEmpty(),
                        prefs[CarEqCustomCurvesJsonKey].orEmpty(),
                        prefs[CarBluetoothAddressesKey].orEmpty(),
                    )
                }.distinctUntilChanged()
                .collect { syncCarAudioProfileForActiveOutput() }
        }

        val localDjFilter = DjFilterAudioProcessor()
        val localCrossmixProcessor = CrossmixTransitionAudioProcessor()
        val localInspector = createDeckStreamInspector()
        playerListeners = createMusicServicePlayerListeners()
        localPlayer =
            ExoPlayer
                .Builder(applicationContext)
                .setMediaSourceFactory(createMediaSourceFactory())
                .setRenderersFactory(createRenderersFactory(localDjFilter, localCrossmixProcessor, localInspector))
                .setLoadControl(createPrimaryLoadControl())
                .setTrackSelector(DefaultTrackSelector(this, SafeTrackSelectionFactory()))
                .setHandleAudioBecomingNoisy(false)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setAudioAttributes(
                    playbackAudioAttributes(),
                    false,
                ).setSeekBackIncrementMs(5000)
                .setSeekForwardIncrementMs(5000)
                .build()
                .apply {
                    val statsListener = PlaybackStatsListener(false, playerListeners)
                    activePlaybackStatsListener = statsListener
                    addAnalyticsListener(statsListener)
                    addListener(playerListeners.audioEffectPlayerListener)
                    setOffloadEnabled(false)
                }
        registerStreamInspector(localPlayer, localInspector)
        djFilterByPlayer[localPlayer] = localDjFilter
        crossmixProcessorByPlayer[localPlayer] = localCrossmixProcessor
        if (re.muwmix.yuma.BuildConfig.DEBUG) {
            PlaybackTiming.log("PLAYER_CREATED", startNanos = timingStartNanos)
        }
        val initialDualForwardingPlayer = DualForwardingPlayer(localPlayer)
        val initialDeck = ExoDeck(player = localPlayer, djFilter = localDjFilter)
        controller =
            ExoDeckController(
                service = this,
                initialDeck = initialDeck,
                dualForwardingPlayer = initialDualForwardingPlayer,
            )
        player =
            initialDualForwardingPlayer.apply {
                addListener(playerListeners)
                sleepTimer =
                    AdvancedSleepTimer(
                        scope = scope,
                        player = this,
                        fadeEnabled = { dataStore.get(SleepTimerFadeKey, true) },
                        onFade = { factor ->
                            sleepFadeFactor = factor
                            applyEffectiveVolumeImmediately()
                        },
                    )
                addListener(sleepTimer)
                addListener(object : Player.Listener {
                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        reason: Int,
                    ) {
                        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                            if (::crossmixDirector.isInitialized && transitionMode == TransitionMode.CROSSMIX) {
                                crossmixDirector.onUserSeek()
                            }
                        }
                    }

                    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                        refreshQueueMetadataSnapshot()
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (::crossmixDirector.isInitialized && transitionMode == TransitionMode.CROSSMIX) {
                            crossmixDirector.onItemChanged()
                            crossmixDirector.schedule()
                        }
                    }

                    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                        playbackParametersFlow.value = playbackParameters
                        timber.log.Timber.tag("AudioPipelineDiag").i(
                            "playbackParameters speed=%.3f pitch=%.3f",
                            playbackParameters.speed,
                            playbackParameters.pitch,
                        )
                        if (::crossmixDirector.isInitialized && transitionMode == TransitionMode.CROSSMIX) {
                            crossmixDirector.onPlaybackParametersChanged()
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        isPlayerPlayingSnapshot = isPlaying
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        isPlayerPlayingSnapshot = player.isPlaying
                        if (::crossmixDirector.isInitialized && transitionMode == TransitionMode.CROSSMIX) {
                            crossmixDirector.schedule()
                        }
                    }

                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        isPlayerPlayingSnapshot = player.isPlaying
                        if (::crossmixDirector.isInitialized && transitionMode == TransitionMode.CROSSMIX) {
                            crossmixDirector.schedule()
                        }
                    }
                })
            }
        playerInitialized.value = true
        scope.launch {
            dataStore.data.map { it[ScreenOffVolumeSkipKey] ?: false }.distinctUntilChanged().collect { enabled ->
                screenOffVolumeKeys?.release()
                screenOffVolumeKeys = if (enabled) ScreenOffVolumeKeys(this@MusicService, player) else null
            }
        }
        crossmixDirector = CrossmixDirector(scope = scope, host = CrossmixHost())
        observeTransitionSettings()
        queueManager
        widgetUpdater =
            MusicServiceWidgetUpdater(
                service = this,
                player = player,
                scope = scope,
                loadWidgetInsights = loadWidgetInsightsUseCase,
            )
        dataStore.data
            .map { widgetTheme(it[DynamicThemeKey], it[CustomThemeColorKey]) }
            .distinctUntilChanged()
            .drop(1)
            .collect(scope) { widgetUpdater.update() }

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            audioManager.setAllowedCapturePolicy(android.media.AudioAttributes.ALLOW_CAPTURE_BY_ALL)
        }
        wakeLock = createPlaybackWakeLock(getSystemService(Context.POWER_SERVICE) as PowerManager)
        setupAudioFocusRequest()

        mediaLibrarySessionCallback.apply {
            toggleLike = ::toggleLike
            toggleStartRadio = ::toggleStartRadio
            toggleLibrary = ::toggleLibrary
            moveInShuffleOrder = ::moveInShuffleOrderInternal
        }
        serviceSessionHolder.buildMediaLibrarySession(
            service = this,
            player = player,
            callback = mediaLibrarySessionCallback,
            scope = scope,
        )
        setMediaNotificationProvider(
            serviceSessionHolder.createNotificationProvider(this),
        )

        player.repeatMode = REPEAT_MODE_OFF

        serviceSessionHolder.initSessionTokenAndController(this, MusicService::class.java)

        connectivityManager = getSystemService()!!
        connectivityObserver = NetworkConnectivityObserver(this)

        if (!isBecomingNoisyRegistered) {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            isBecomingNoisyRegistered = true
        }

        scope.launch {
            equalizerService.isActiveFlow.collect {
                applyEqSettings(desiredEqSettings.value)
            }
        }

        serviceLifecycle.onCreate()
        observeAudioPassSettings()
        observeAudioSignalPath()
        observeDeviceAudioProfiles()
    }

    /**
     * Perfil por dispositivo (Áudio Lab): ao entrar numa saída marcada como PURE_AUDIO (padrão: USB DAC),
     * desliga efeitos, normalização e transições — com a tela do Áudio Lab aberta ou não — e devolve tudo ao sair.
     * Só reage à troca de saída/perfil; o que o usuário religar depois naquela saída é respeitado.
     */
    private fun observeDeviceAudioProfiles() {
        combine(
            // Lista vazia: as saídas ainda não foram lidas, e tratá-la como alto-falante devolveria os efeitos cedo demais.
            audioOutputs.devices.filter { it.isNotEmpty() }
                .map { devices -> outputDeviceKindOf(devices.firstOrNull { it.isActive }?.kind) }
                .distinctUntilChanged(),
            dataStore.data.map { it[re.muwmix.yuma.constants.DeviceAudioProfilesKey].orEmpty() }.distinctUntilChanged(),
        ) { kind, raw ->
            re.muwmix.yuma.playback.audio.DeviceAudioProfileMap.parse(raw).modeFor(kind) ==
                re.muwmix.yuma.playback.audio.DeviceAudioProfileMode.PURE_AUDIO
        }.distinctUntilChanged()
            .collect(scope) { pure ->
                audioLabStore.awaitState()
                if (pure) {
                    val lab = audioLabStore.ownState
                    dataStore.edit { it.enterPureOutput(lab) }
                    audioLabStore.clearPassBlockers()
                } else {
                    var silenced: SilencedByOutput? = null
                    dataStore.edit { silenced = it.leavePureOutput() }
                    silenced?.let(audioLabStore::giveBack)
                }
            }
    }

    private fun observeAudioPassSettings() {
        observePureSound()
        val labSound = combine(audioLabStore.state, playbackParametersFlow) { state, params ->
            LabSound.of(state, params.speed, params.pitch)
        }
        combine(dataStore.data, labSound, playerVolume) { prefs, lab, volume ->
            passBlockersOf(prefs, lab, volume)
        }.distinctUntilChanged()
            .collect(scope) { blockers ->
                _passBlockers.value = blockers
            }

        // Saída Hi-Res (HiResOutputKey): 24/32-bit/float só chega ao AudioTrack quando nenhum DSP 16-bit
        // está ativo (EQ, efeitos, transições, pular silêncio; velocidade/tom no PrecisionSink); volume/normalização são ganho
        // do AudioTrack e funcionam em float. O MediaCodec continua sem receber KEY_PCM_ENCODING=FLOAT
        // (PrecisionSink mascara), então o quirk dos decoders Samsung c2.sec.* não volta.
        var previousHiResAllowed: Boolean? = null
        combine(
            dataStore.data,
            labSound,
            audioLabStore.bypassed,
        ) { prefs, lab, bypassed ->
            PureSound.hiResAllowed(prefs, lab, bypassed)
        }.distinctUntilChanged()
            .collect(scope) { allowed ->
                val restoredHiRes = previousHiResAllowed == false && allowed
                previousHiResAllowed = allowed
                audioOutputs.floatAllowed = allowed
                if (restoredHiRes) {
                    reconfigurePlayerForHiResIfNeeded()
                }
            }

        combine(dataStore.data, passBlockers) { prefs, blockers ->
            PassSettings(
                enabled = prefs[UsbPassthroughKey] ?: false,
                mode = prefs[AudioPassModeKey].toEnum(AudioPassMode.Default),
                blocked = blockers.isNotEmpty(),
                fixedVolume = prefs[AudioPassFixedVolumeKey] ?: false,
            )
        }.distinctUntilChanged().collect(scope) {
            val wasEngaged = audioPass.engaged
            audioPass.update(it.enabled, it.mode, it.blocked, it.fixedVolume)
            refreshAudioOffload()
            applyEqSettings(desiredEqSettings.value)
            if (!wasEngaged && audioPass.engaged) {
                reconfigurePlayerForHiResIfNeeded()
            }
        }

        dataStore.data
            .map { Triple(it[PreferUsbDacKey] ?: false, it[UsbPassthroughKey] ?: false, it[HiFiResamplerKey] ?: false) }
            .distinctUntilChanged()
            .collect(scope) { (preferUsb, passthrough, resampler) ->
                audioOutputs.preferUsb = preferUsb
                audioOutputs.passthrough = passthrough
                audioOutputs.resampler = resampler
            }
    }

    private fun observeAudioSignalPath() {
        val streamFlow = combine(
            streamSourceFormatFlow,
            streamSinkFormatFlow,
            streamProcessingFlow,
            currentFormat,
        ) { sourceFmt, sinkFmt, proc, dbFmt ->
            SignalStreamTelemetry(sourceFmt, sinkFmt, proc, dbFmt)
        }
        val routeFlow = combine(
            audioPass.status,
            audioOutputs.devices,
            audioOutputs.mixer,
        ) { status, devices, mixer ->
            SignalRouteTelemetry(status, devices, mixer)
        }
        val dspFlow = combine(
            audioLabStore.state,
            audioLabStore.bypassed,
            dataStore.data.map { (it[AudioNormalizationKey] ?: false) to it.activeSystemEffects().isNotEmpty() }
                .distinctUntilChanged(),
            isMixing,
            playerVolume,
        ) { labState, bypassed, (normalizeAudio, systemEffects), mixing, volume ->
            SignalDspTelemetry(labState, bypassed, normalizeAudio, systemEffects, mixing, volume)
        }

        combine(streamFlow, routeFlow, dspFlow) { stream, route, dsp ->
            buildAudioSignalPathState(stream, route, dsp)
        }.collect(scope) { state ->
            val previousQuality = audioQualityOf(_audioSignalPath.value.source)
            _audioSignalPath.value = state
            if (::widgetUpdater.isInitialized && audioQualityOf(state.source) != previousQuality) {
                widgetUpdater.update()
            }
        }
    }

    private fun buildAudioSignalPathState(
        stream: SignalStreamTelemetry,
        route: SignalRouteTelemetry,
        dsp: SignalDspTelemetry,
    ): AudioSignalPathState {
        val dbFormat = stream.dbFormat
        val sourceFmt = stream.sourceFormat
        val sinkFmt = stream.sinkFormat
        val proc = stream.processing

        val codec = dbFormat?.codecLabel()?.takeIf { it.isNotBlank() }
            ?: sourceFmt?.codecs?.takeIf { it.isNotBlank() }
            ?: sourceFmt?.sampleMimeType?.substringAfter("/")?.uppercase().orEmpty()
        val mimeType = dbFormat?.mimeType?.takeIf { it.isNotBlank() }
            ?: sourceFmt?.sampleMimeType.orEmpty()
        val bitrateBps = dbFormat?.bitrate?.takeIf { it > 0 }
            ?: sourceFmt?.bitrate?.takeIf { it > 0 }
            ?: 0
        val sourceRate = dbFormat?.sampleRate?.takeIf { it > 0 }
            ?: sourceFmt?.sampleRate?.takeIf { it > 0 }
            ?: sinkFmt?.sampleRate?.takeIf { it > 0 }
            ?: 0
        val sourceBits = dbFormat?.bitsPerSample?.takeIf { it > 0 }
            ?: bitDepthOfPcmEncoding(sourceFmt?.pcmEncoding)
        val sourceChannels = sourceFmt?.channelCount?.takeIf { it > 0 }
            ?: sinkFmt?.channelCount?.takeIf { it > 0 }
            ?: 0
        val isLossless = codec in LosslessCodecs ||
            mimeType.contains("flac", ignoreCase = true) ||
            mimeType.contains("alac", ignoreCase = true)

        val sourceStage = AudioSignalPathState.SourceStage(
            codec = codec,
            mimeType = mimeType,
            bitrateBps = bitrateBps,
            sampleRateHz = sourceRate,
            bitsPerSample = sourceBits,
            channels = sourceChannels,
            isLossless = isLossless,
        )

        val decoderRate = sinkFmt?.sampleRate?.takeIf { it > 0 } ?: sourceRate
        val decoderFloat = sinkFmt?.pcmEncoding == C.ENCODING_PCM_FLOAT
        val decoderBits = bitDepthOfPcmEncoding(sinkFmt?.pcmEncoding).takeIf { it > 0 } ?: 16
        val decoderChannels = sinkFmt?.channelCount?.takeIf { it > 0 } ?: sourceChannels
        val decoderStage = AudioSignalPathState.DecoderStage(
            sampleRateHz = decoderRate,
            bitDepth = decoderBits,
            isFloat = decoderFloat,
            channels = decoderChannels,
        )

        val passStatus = route.status
        val mixer = route.mixer
        val resamplerStage = when {
            passStatus is AudioPass.Status.Playing -> AudioSignalPathState.ResamplerStage(
                isActive = false,
                inputSampleRateHz = decoderRate,
                outputSampleRateHz = passStatus.sampleRate,
                resamplerType = AudioSignalPathState.ResamplerType.NONE,
                isDithered = false,
                isFloatOutput = decoderFloat,
            )
            proc.isResampling -> AudioSignalPathState.ResamplerStage(
                isActive = true,
                inputSampleRateHz = proc.inRate,
                outputSampleRateHz = proc.outRate,
                resamplerType = AudioSignalPathState.ResamplerType.SINC,
                isDithered = proc.dithered,
                isFloatOutput = !proc.dithered && (decoderFloat || audioOutputs.floatAllowed),
            )
            else -> {
                val mixerRate =
                    mixer?.sampleRate
                        ?: audioOutputs.fixedOutputRate
                        ?: phoneMixerRate(route.devices.firstOrNull { it.isActive }?.kind, audioOutputs.systemMixerRate)
                        ?: 0
                val androidResampling = mixerRate > 0 && decoderRate > 0 && mixerRate != decoderRate
                AudioSignalPathState.ResamplerStage(
                    isActive = androidResampling,
                    inputSampleRateHz = decoderRate,
                    outputSampleRateHz = if (mixerRate > 0) mixerRate else decoderRate,
                    resamplerType = if (androidResampling) {
                        AudioSignalPathState.ResamplerType.ANDROID_MIXER
                    } else {
                        AudioSignalPathState.ResamplerType.NONE
                    },
                    isDithered = proc.dithered,
                    isFloatOutput = decoderFloat,
                )
            }
        }

        val activeProcessors = buildList {
            if (!dsp.bypassed) {
                if (dsp.labState.eq.enabled) add(AudioSignalPathState.DspProcessor.CUSTOM_EQ)
                if (dsp.labState.spatial.enabled) add(AudioSignalPathState.DspProcessor.SPATIAL)
                if (dsp.labState.reverb.enabled) add(AudioSignalPathState.DspProcessor.REVERB)
                if (dsp.labState.loudness.enabled) add(AudioSignalPathState.DspProcessor.LOUDNESS)
                if (dsp.labState.eightD.enabled) add(AudioSignalPathState.DspProcessor.EIGHT_D)
            }
            if (dsp.mixing) add(AudioSignalPathState.DspProcessor.CROSSMIX)
            // O bypass do Áudio Lab não alcança a normalização: ela é ganho do player.
            if (dsp.normalizeAudio && passStatus !is AudioPass.Status.Playing) {
                add(AudioSignalPathState.DspProcessor.NORMALIZATION)
            }
            // O equalizador do Áudio Lab e a saída exclusiva soltam os efeitos do Android.
            val labEqActive = dsp.labState.eq.enabled && !dsp.bypassed
            if (dsp.systemEffects && !labEqActive && passStatus !is AudioPass.Status.Playing) {
                add(AudioSignalPathState.DspProcessor.SYSTEM_EFFECTS)
            }
        }
        val dspStage = AudioSignalPathState.DspStage(
            activeProcessors = activeProcessors,
            isBitPerfect = activeProcessors.isEmpty() && passStatus is AudioPass.Status.Playing && passStatus.exact,
        )

        val activeDevice = route.devices.firstOrNull { it.isActive }
        val deviceKind = outputDeviceKindOf(activeDevice?.kind)
        val deviceName = when (passStatus) {
            is AudioPass.Status.Playing -> passStatus.device
            else -> activeDevice?.name?.takeIf { it.isNotBlank() } ?: mixer?.deviceName.orEmpty()
        }
        // Sem mixer do DAC nem saída exclusiva, só a taxa do próprio telefone é conhecida: em fio, USB e Bluetooth
        // o Android converte sem avisar, e repetir a taxa da música ali seria um palpite.
        val outputKnown = isOutputSignalKnown(passStatus, mixer != null, activeDevice?.kind)
        val outputRate = when (passStatus) {
            is AudioPass.Status.Playing -> passStatus.sampleRate
            else -> mixer?.sampleRate ?: if (outputKnown) resamplerStage.outputSampleRateHz else 0
        }
        val outputBits = when (passStatus) {
            is AudioPass.Status.Playing -> passStatus.bits
            else -> bitDepthOfPcmEncoding(mixer?.encoding).takeIf { it > 0 }
                ?: if (!outputKnown) 0 else if (resamplerStage.isFloatOutput) 32 else decoderBits
        }
        val outputFloat = passStatus !is AudioPass.Status.Playing && outputKnown &&
            (mixer?.encoding == C.ENCODING_PCM_FLOAT || (mixer == null && resamplerStage.isFloatOutput))
        val outputBitPerfect = isOutputBitPerfect(
            passStatus = passStatus,
            mixerBitPerfect = mixer?.bitPerfect == true,
            processorsActive = activeProcessors.isNotEmpty(),
            reworked = proc.isResampling || proc.dithered,
            playerVolume = dsp.playerVolume,
        )

        val outputStage = AudioSignalPathState.OutputDeviceStage(
            deviceName = deviceName,
            deviceKind = deviceKind,
            passStatus = passStatus,
            sampleRateHz = outputRate,
            bitDepth = outputBits,
            isFloat = outputFloat,
            isBitPerfect = outputBitPerfect,
        )

        return AudioSignalPathState(
            source = sourceStage,
            decoder = decoderStage,
            resampler = resamplerStage,
            dsp = dspStage,
            output = outputStage,
        )
    }

    private fun bitDepthOfPcmEncoding(encoding: Int?): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_24BIT -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
        else -> 0
    }

    private data class SignalStreamTelemetry(
        val sourceFormat: Format?,
        val sinkFormat: Format?,
        val processing: StreamProcessingSnapshot,
        val dbFormat: FormatEntity?,
    )

    private data class SignalRouteTelemetry(
        val status: AudioPass.Status,
        val devices: List<AudioOutputs.Device>,
        val mixer: AudioOutputs.Mixer?,
    )

    private data class SignalDspTelemetry(
        val labState: re.muwmix.yuma.audiodsp.AudioLabState,
        val bypassed: Boolean,
        val normalizeAudio: Boolean,
        val systemEffects: Boolean,
        val mixing: Boolean,
        val playerVolume: Float,
    )

    companion object {
        /** Só se o App ainda não existir: grava a fila final fora do escopo do serviço, que é cancelado. */
        private val finalSaveFallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Supervisor: com um Job comum, a falha de uma única coroutine cancelava o escopo inteiro sem derrubar o
         * app, e o serviço seguia vivo sem fila, widget nem karaokê até ser reiniciado.
         */
        internal fun newScopeJob(): CompletableJob = SupervisorJob()

        private val LosslessCodecs = setOf("FLAC", "ALAC", "WAV", "PCM", "AIFF")
        internal const val WAKELOCK_TAG = "ZeroPlayer:Playback"
        internal const val WAKELOCK_TIMEOUT_MS = 15 * 60 * 1000L

        internal fun createPlaybackWakeLock(powerManager: PowerManager): PowerManager.WakeLock =
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
                setReferenceCounted(false)
            }

        internal fun acquirePlaybackWakeLock(
            wakeLock: PowerManager.WakeLock?,
            timeoutMs: Long = WAKELOCK_TIMEOUT_MS,
        ) {
            runCatching {
                val wl = wakeLock ?: return
                // Non-reference-counted: acquire(timeout) renova o timeout de forma idempotente sem empilhar contagem.
                wl.acquire(timeoutMs)
            }
        }

        internal fun releasePlaybackWakeLock(wakeLock: PowerManager.WakeLock?) {
            runCatching {
                val wl = wakeLock ?: return
                if (wl.isHeld) wl.release()
            }
        }
    }
    internal fun ensureScopesActive() {
        if (!scopeJob.isActive) scopeJob = newScopeJob()
        if (!scope.isActive) scope = CoroutineScope(Dispatchers.Main + scopeJob)
        if (!ioScope.isActive) ioScope = CoroutineScope(Dispatchers.IO + scopeJob)
    }

    override fun cancelRestoredQueueHydration() {
        queuePersistenceStore.cancelRestoredQueueHydration()
        restoredQueueHydrationGeneration.incrementAndGet()
        restoredQueueBackfillJob?.cancel()
        restoredQueueBackfillJob = null
        isHydratingRestoredQueue = false
    }

    internal fun calculateAudioNormalizationFactor(format: FormatEntity?, normalizeAudio: Boolean): Float =
        re.muwmix.yuma.playback.audio.calculateAudioNormalizationFactor(format, normalizeAudio)

    override fun resolveAudioNormalizationFactor(mediaId: String?, format: FormatEntity?, normalizeAudio: Boolean): Float =
        re.muwmix.yuma.playback.audio.resolveAudioNormalizationFactor(mediaId, format, normalizeAudio)

    override fun hasBluetoothConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun isCarAudioReady(): Boolean = (this as Context).isCarAudioReady()

    override fun showCarTapToPlayFallback(deviceName: String?) {
        re.muwmix.yuma.car.CarConnectionNotification.showTapToPlay(this, deviceName)
    }

    override fun registerBluetoothReceiver(receiver: BroadcastReceiver) {
        val filter = IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) registerReceiver(receiver, filter, RECEIVER_EXPORTED) else registerReceiver(receiver, filter)
    }

    override fun unregisterBluetoothReceiver(receiver: BroadcastReceiver) { runCatching { unregisterReceiver(receiver) } }

    internal fun forceRevivePlayback(): Boolean = playbackRecoveryEngine.forceRevivePlayback()
    internal fun evictMediaConnectionPools() = playerEngineHolder.evictMediaConnectionPools()

    override fun updateNotification() {
        serviceSessionHolder.updateNotification(
            context = this, player = player, mediaMetadata = currentMediaMetadata.value ?: player.currentMetadata,
            hasMetadata = currentMediaMetadata.value != null || player.currentMediaItem != null, isLiked = currentSong.value?.song?.liked == true,
        )
    }

    fun refreshPlaybackNotification() {
        serviceSessionHolder.refreshPlaybackNotification(
            context = this, player = player, mediaMetadata = currentMediaMetadata.value ?: player.currentMetadata,
            hasMetadata = currentMediaMetadata.value != null || player.currentMediaItem != null, isLiked = currentSong.value?.song?.liked == true,
            onUpdateNotification = ::onUpdateNotification,
        )
    }

    private val activeRecoveryJobs = ConcurrentHashMap<String, Job>()

    internal suspend fun recoverSong(mediaId: String, playbackData: YTPlayerUtils.PlaybackData? = null) {
        val currentJob = currentCoroutineContext()[Job]
        if (currentJob == null) {
            playbackRecoveryEngine.recoverSong(mediaId, playbackData)
            return
        }
        while (true) {
            val existing = activeRecoveryJobs.putIfAbsent(mediaId, currentJob)
            if (existing == null) break
            if (existing.isActive) return
            activeRecoveryJobs.remove(mediaId, existing)
        }
        try {
            playbackRecoveryEngine.recoverSong(mediaId, playbackData)
        } finally {
            activeRecoveryJobs.remove(mediaId, currentJob)
        }
    }

    fun playQueue(queue: Queue, playWhenReady: Boolean = true) {
        playQueueInternal(queue, playWhenReady)
    }

    private var screenOffVolumeKeys: ScreenOffVolumeKeys? = null
    fun startRadioSeamlessly() = startRadioSeamlesslyInternal()
    fun clearQueue() = clearQueueInternal()
    fun onInfiniteQueueDisabled() = onInfiniteQueueDisabledInternal()
    fun onInfiniteQueueEnabled() = onInfiniteQueueEnabledInternal()
    fun requestQueuePagination() {
        playerListeners.triggerPagination(isPlaybackEnded = false)
    }
    fun requestPreviousQueuePage(): Boolean = playerListeners.triggerBackwardPagination()
    fun hasPreviousQueuePage(): Boolean {
        val queue = currentQueue as? SpotifyQueue ?: return false
        return queue.hasPreviousPage() || playerListeners.hasPendingBackwardBatch()
    }
    fun stopAndClearPlayback(clearPersistentState: Boolean = false) = stopAndClearPlaybackInternal(clearPersistentState)
    fun playNext(items: List<MediaItem>) = playNextInternal(items)
    fun addToQueue(items: List<MediaItem>) = addToQueueInternal(items)
    fun playFromVoiceSearch(
        query: String,
        onFeedback: ((String) -> Unit)? = null,
    ) = playFromVoiceSearchInternal(query, onFeedback)
    internal fun toggleLibrary() = toggleLibraryInternal()
    fun toggleLike() = toggleLikeInternal()
    fun toggleDislike(songId: String) = toggleDislikeInternal(songId)
    fun setDislike(songId: String, disliked: Boolean) = setDislikeInternal(songId, disliked)
    fun toggleStartRadio() = toggleStartRadioInternal()

    internal fun decodeBandLevelsMb(raw: String?): List<Int> = audioPolicyHolder.decodeBandLevelsMb(raw)
    internal fun encodeBandLevelsMb(levelsMb: List<Int>): String = audioPolicyHolder.encodeBandLevelsMb(levelsMb)
    fun applyEqFlatPreset() = audioPolicyHolder.applyEqFlatPreset()
    fun applySystemEqPreset(presetIndex: Int) = audioPolicyHolder.applySystemEqPreset(presetIndex) { localPlayer.audioSessionId }

    internal fun isCurrentPlaybackItemLocal(currentMediaMetadata: MediaMetadata): Boolean =
        currentSong.value?.song?.isLocal == true || currentMediaMetadata.id.trim().isLocalMediaId() || player.currentMediaItem?.localConfiguration?.uri?.shouldBypassPlayerCache() == true

    internal fun onPlayerError(error: PlaybackException) {
        updateWakeLock()
        playbackRecoveryEngine.onPlayerError(error)
    }

    private var reconfiguringHiRes = false

    internal fun isCurrentSourceHiRes(): Boolean {
        val sourceFmt = streamSourceFormatFlow.value
        if (sourceFmt != null && androidx.media3.common.util.Util.isEncodingHighResolutionPcm(sourceFmt.pcmEncoding)) {
            return true
        }
        val headerBits = sourceFmt?.initializationData?.firstOrNull()
            ?.let { re.muwmix.yuma.download.LibraryCheck.parseStreamInfo(it)?.bitsPerSample }
        if (headerBits != null && headerBits > 16) return true
        val sourceStage = audioSignalPath.value.source
        if (sourceStage.bitsPerSample > 16) return true
        if (sourceStage.isLossless && sourceStage.sampleRateHz > 48_000) return true
        return false
    }

    internal fun reconfigurePlayerForHiResIfNeeded() {
        if (reconfiguringHiRes || !audioOutputs.floatAllowed || !isPlayerInitialized()) return
        val state = localPlayer.playbackState
        if (localPlayer.currentMediaItem == null || state == Player.STATE_IDLE || state == Player.STATE_ENDED) return
        if (!isCurrentSourceHiRes()) return
        val sinkEnc = streamSinkFormatFlow.value?.pcmEncoding ?: Format.NO_VALUE
        // Quando o decoder já entrega PCM Hi-Res (float/24/32-bit), o PrecisionSink volta para 24-bit no
        // próximo buffer sem reiniciar o player nem interromper o áudio.
        if (androidx.media3.common.util.Util.isEncodingHighResolutionPcm(sinkEnc)) return

        val index = localPlayer.currentMediaItemIndex
        if (index < 0) return
        val positionMs = localPlayer.currentPosition.coerceAtLeast(0L)
        val shouldPlay = localPlayer.playWhenReady
        reconfiguringHiRes = true
        try {
            // Garante que o bypass do EQ já esteja aplicado antes de reabrir o decoder/sink em 24-bit/float.
            applyEqSettings(desiredEqSettings.value)
            timber.log.Timber.tag("AudioPipelineDiag").i(
                "reconfigureHiRes mid-track index=%d posMs=%d sinkEnc=%d sourceBits=%d",
                index,
                positionMs,
                sinkEnc,
                audioSignalPath.value.source.bitsPerSample,
            )
            localPlayer.stop()
            localPlayer.seekTo(index, positionMs)
            localPlayer.prepare()
            localPlayer.playWhenReady = shouldPlay
        } finally {
            reconfiguringHiRes = false
        }
    }

    private var audioOffloadWanted = false

    override fun updateAudioOffload(enabled: Boolean) {
        audioOffloadWanted = enabled
        refreshAudioOffload()
    }

    /** O pass-through ou o modo de transição mudou: o que foi pedido nas preferências é reavaliado. */
    private fun refreshAudioOffload() {
        playerEngineHolder.updateAudioOffload(
            enabled = audioOffloadWanted,
            transitionsEnabled = transitionMode != TransitionMode.OFF,
            passEngaged = audioPass.engaged,
        )
    }

    internal fun updateWakeLock(renew: Boolean = false) = serviceLifecycle.updateWakeLock(renew)

    override fun acquireWakeLock() {
        acquirePlaybackWakeLock(wakeLock)
    }

    override fun releaseWakeLock() {
        releasePlaybackWakeLock(wakeLock)
    }

    override fun isWakeLockHeld(): Boolean = wakeLock?.isHeld == true

    private fun createPrimaryLoadControl(): DefaultLoadControl = playerEngineHolder.createPrimaryLoadControl()

    internal fun createCrossfadeLoadControl(): DefaultLoadControl = playerEngineHolder.createCrossfadeLoadControl()

    internal fun createRenderersFactory(
        djFilter: DjFilterAudioProcessor,
        crossmixProcessor: CrossmixTransitionAudioProcessor? = null,
        streamInspector: StreamInspector? = null,
    ): androidx.media3.exoplayer.DefaultRenderersFactory {
        val eq = CustomEqualizerAudioProcessor()
        if (::equalizerService.isInitialized) {
            equalizerService.addAudioProcessor(eq)
            (streamInspector as? DeckStreamInspector)?.equalizer = eq
        }
        val spatial = if (::audioFxService.isInitialized) SpatialAudioProcessor(audioFxService) else null
        val reverb = if (::audioFxService.isInitialized) ReverbAudioProcessor(audioFxService) else null
        val loudness = if (::audioFxService.isInitialized) LoudnessAudioProcessor(audioFxService) else null
        val eightD = if (::audioFxService.isInitialized) EightDAudioProcessor(audioFxService) else null
        return playerEngineHolder.createRenderersFactory(
            context = this,
            djFilter = djFilter,
            customEq = eq,
            spatial = spatial,
            reverb = reverb,
            loudness = loudness,
            eightD = eightD,
            audioOutputs = audioOutputs,
            audioPass = audioPass,
            crossmixProcessor = crossmixProcessor,
            streamInspector = streamInspector,
        )
    }

    internal fun djFilterFor(player: ExoPlayer?): DjFilterAudioProcessor? = playerEngineHolder.djFilterFor(player)

    internal fun resetDjFilters(vararg players: ExoPlayer?) {
        playerEngineHolder.resetDjFilters(*players)
    }

    internal fun handlePlaybackStatsReady(
        eventTime: AnalyticsListener.EventTime,
        playbackStats: PlaybackStats,
    ) = PlaybackHistoryStore(this).handlePlaybackStatsReady(eventTime, playbackStats)

    internal fun createTransientSongFromMedia(media: MediaMetadata): Song =
        re.muwmix.yuma.playback.resolvers.createTransientSongFromMedia(media)

    override fun onDestroy() {
        screenOffVolumeKeys?.release()
        screenOffVolumeKeys = null
        if (::mediaLibrarySessionCallback.isInitialized) {
            mediaLibrarySessionCallback.release()
        }
        if (::crossmixDirector.isInitialized) {
            crossmixDirector.release(immediate = true)
        }
        audioOutputs.release()
        bluetoothCodecWatcher.stop()
        audioPass.release()
        if (isBecomingNoisyRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            isBecomingNoisyRegistered = false
        }
        SpotifyPlaceholders.isOnline = { true }
        PlaybackTileState.current.value = PlaybackTileState()
        serviceLifecycle.onDestroy {
            super.onDestroy()
        }
    }

    override fun onBind(intent: Intent?): android.os.IBinder? =
        serviceLifecycle.onBind(intent, super.onBind(intent))

    override fun onUnbind(intent: Intent?): Boolean {
        serviceLifecycle.onUnbind(intent)
        return super.onUnbind(intent)
    }

    override fun onRebind(intent: Intent?) {
        serviceLifecycle.onRebind(intent)
        super.onRebind(intent)
    }

    override fun stopDownloadsOnTaskRemoved() {
        downloadCanceller.get().onTaskRemoved()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        serviceLifecycle.onTaskRemoved(rootIntent)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession =
        serviceLifecycle.onGetSession(controllerInfo)

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int =
        serviceLifecycle.onStartCommand(intent, flags, startId) {
            super.onStartCommand(intent, flags, startId)
        }

    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) {
        serviceLifecycle.onUpdateNotification(session, startInForegroundRequired) { keepInForeground ->
            try {
                super.onUpdateNotification(session, keepInForeground)
            } catch (e: IllegalStateException) {
                reportException(e)
            } catch (e: Exception) {
                reportException(e)
            }
        }
    }

    override val dataStore: DataStore<Preferences> get() = (this as Context).dataStore

    override val serviceBinder: IBinder get() = binder

    override val mediaLibrarySession: MediaLibrarySession get() = mediaSession

    override fun releaseSession() = serviceSessionHolder.releaseSession()

    override fun computeEffectivePlayerVolume(volume: Float, factor: Float, focus: Float): Float = this.calculateEffectivePlayerVolume(volume, factor, focus)
    override fun applyEffectiveVolume(volume: Float) = this.updateEffectiveVolume(volume)
    override fun updateCurrentMediaMetadata(metadata: MediaMetadata?) { currentMediaMetadata.value = metadata }
    override fun handleMediaNotificationDismissedWhilePausedInBackground() = Unit

    override fun initLyricsPreloadManager() {
        lyricsPreloadManager = LyricsPreloadManager(context = this, database = database, networkConnectivity = connectivityObserver, lyricsHelper = lyricsHelper, translationUseCase = LyricsTranslationUseCaseImpl(this))
    }

    override fun parseEqSettings(prefs: Preferences): EqSettings = this.readEqSettingsFromPrefs(prefs)
    override fun applyEqSettings(settings: EqSettings) = this.applyEqSettingsToEffects(settings)
    override fun onDeviceMuteChanged() = this.handleDeviceMuteStateChanged(playbackRequestedWhileMuted = false)
    override fun removeMuteRecoveryObserver() = this.unregisterMuteRecoveryObserver()
    override fun cancelPlayerCrossfade(resetVolume: Boolean, resetPauseAtEnd: Boolean) = this.cancelCrossfade(resetVolume = resetVolume, resetPauseAtEnd = resetPauseAtEnd)
    override fun registerCacheListener(key: String) = this.registerCacheListenerForKey(key)
    override suspend fun performTrimPlayerCache(limitBytes: Long) = playbackRecoveryEngine.trimPlayerCacheToBytes(limitBytes)

    override suspend fun restorePersistentState() {
        val persistedQueue = readPersistedQueue()
        val persistedPlayerState = readPersistentObject<PersistPlayerState>(QueuePersistenceStore.PERSISTENT_PLAYER_STATE_FILE)
        if (persistedQueue != null || persistedPlayerState != null) isRestoringPersistentState = true
        var restoredQueue = false
        try {
            persistedQueue?.let { queue -> restorePersistentQueue(queue); restoredQueue = true }
            persistedPlayerState?.let { playerState -> restorePersistentPlayerState(playerState, restoredQueue) }
        } finally {
            isRestoringPersistentState = false
        }
    }

    override fun clearQueuePersistenceFiles() = this.clearPersistedQueueFiles()
    override suspend fun saveQueueToStorage() = this.saveQueueToDisk(immediate = true)
    override fun saveFinalQueueDetached() {
        queuePersistenceStore.saveFinalQueueDetached(App.applicationScopeOrNull() ?: finalSaveFallbackScope)
    }
    // O app e a Media3 iniciam este serviço de novo a cada play ou aviso. Com o app fechado, o Android 17 trata
    // esse início como vindo do segundo plano, tira a permissão "em uso" dada pelo toque no widget e corta o som.
    override fun startService(service: Intent): ComponentName? =
        if (isRedundantSelfStart(service)) service.component else super.startService(service)

    override fun startForegroundService(service: Intent): ComponentName? =
        if (isRedundantSelfStart(service)) service.component else super.startForegroundService(service)

    private fun isRedundantSelfStart(intent: Intent): Boolean =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
            intent.component?.className == MusicService::class.java.name &&
            serviceLifecycle.isStarted &&
            foregroundServiceType != android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE

    override fun startForegroundPlaybackService(): Boolean = serviceSessionHolder.startForegroundPlaybackService(this)
    override fun stopForegroundService() = serviceSessionHolder.stopForegroundService(this)
    override fun stopSelfService() = stopSelf()
    override fun startSelfService() { runCatching { startService(Intent(this, MusicService::class.java)) }.onFailure { reportException(it) } }
    override fun registerAudioDeviceCallback() {
        lastAudioOutputDeviceSignature = currentAudioOutputDeviceSignature()
        audioOutputs.onDevicesChanged = { onAudioOutputDeviceChanged() }
    }
    override fun unregisterAudioDeviceCallback() { audioOutputs.onDevicesChanged = {} }
    override fun cancelStreamPrefetch() = this.cancelPrefetch()
    override fun cancelEffectiveVolumeRamp() = audioPolicyHolder.cancelEffectiveVolumeRamp()
    override fun cancelAudioRouteRecovery() = audioPolicyHolder.cancelAudioRouteRecovery()
    override fun abandonPlaybackAudioFocus() = this.abandonAudioFocus()
    override fun releaseServiceAudioEffects() = this.releaseAudioEffects()
    override fun releaseReserveAndTransitionDecks() = playerEngineHolder.releaseReserveAndTransitionDecks()
    override fun removeDjFilterFromLocalPlayer() = playerEngineHolder.removeDjFilterFromLocalPlayer()
    override fun removePlayerListeners() {
        localPlayer.removeListener(playerListeners.audioEffectPlayerListener)
        player.removeListener(playerListeners)
        player.removeListener(sleepTimer)
    }

    override fun releasePlayer() {
        val lastDeck = localPlayer
        try {
            playerEngineHolder.releasePlayer()
        } finally {
            unregisterStreamInspector(lastDeck)
            crossmixProcessorByPlayer.remove(lastDeck)
        }
    }

    override fun releaseAllCacheListeners() = this.unregisterAllCacheListeners()
    override fun cancelScopeJob() = scopeJob.cancel()
    override fun stopAndClearPlaybackSession(clearPersistentState: Boolean) = this.stopAndClearPlayback(clearPersistentState)

    // ── Widget Support ────────────────────────────────────────────────────────────

    /** Única fonte do modo de transição e das opções de Crossfade, Automix e Crossmix. */
    private fun observeTransitionSettings() {
        var applied: TransitionSettings? = null
        dataStore.data
            .map { it.transitionSettings() }
            .distinctUntilChanged()
            .collect(scope) { settings ->
                val previous = applied
                applied = settings
                transitionMode = settings.mode
                crossmixSettings = settings.crossmix
                crossfadeEnabled = settings.crossfade.enabled
                automixEnabled = settings.crossfade.automixEnabled
                crossfadeDurationMs = settings.crossfade.durationMs
                crossfadeGapless = settings.crossfade.gapless
                automixTransitionPreset = settings.crossfade.preset
                refreshAudioOffload()

                when (settings.mode) {
                    TransitionMode.CROSSMIX -> {
                        // duração e gapless do crossfade são lidos na hora de planejar: não refazem um plano em andamento
                        if (previous?.mode == settings.mode && previous.crossmix == settings.crossmix) return@collect
                        updateTransitionMarker(null)
                        cancelPlayerCrossfade(resetVolume = true, resetPauseAtEnd = true)
                        if (isControllerInitialized) (controller as? ExoDeckController)?.releaseReserveDeck()
                        crossmixDirector.onSettingsChanged()
                    }
                    TransitionMode.CROSSFADE, TransitionMode.AUTOMIX -> {
                        updateTransitionMarker(null)
                        crossmixDirector.release()
                        _crossmixStatus.value = null
                        if (shouldUseLegacyPath(crossfadeDurationMs)) {
                            cancelPlayerCrossfade(resetVolume = true, resetPauseAtEnd = true)
                        } else {
                            scheduleCrossfade()
                        }
                    }
                    TransitionMode.OFF -> {
                        updateTransitionMarker(null)
                        crossmixDirector.release()
                        _crossmixStatus.value = null
                        cancelPlayerCrossfade(resetVolume = true, resetPauseAtEnd = true)
                        if (isControllerInitialized) (controller as? ExoDeckController)?.releaseReserveDeck()
                    }
                }
            }
    }

    private inner class CrossmixHost : CrossmixDirector.Host {
        override val currentPlayer: ExoPlayer get() = localPlayer

        /** quem pausa e retoma cada deck que está saindo junto com o que entrou no lugar dele */
        private val followedOutgoing = HashMap<ExoPlayer, Follower>()

        private fun stopFollowing(outgoing: ExoPlayer) {
            followedOutgoing.remove(outgoing)?.let { it.incoming.removeListener(it.listener) }
        }

        override fun processorFor(player: Player): CrossmixTransitionAudioProcessor? =
            playerEngineHolder.crossmixProcessorFor(player)

        override fun createIncoming(index: Int, positionMs: Long, parameters: PlaybackParameters): ExoPlayer {
            val incomingDjFilter = DjFilterAudioProcessor()
            val incomingCrossmixProcessor = CrossmixTransitionAudioProcessor()
            val incomingInspector = createDeckStreamInspector()
            val incoming = ExoPlayer
                .Builder(applicationContext)
                .setMediaSourceFactory(createMediaSourceFactory())
                .setRenderersFactory(createRenderersFactory(incomingDjFilter, incomingCrossmixProcessor, incomingInspector))
                .setLoadControl(createPrimaryLoadControl())
                .setTrackSelector(DefaultTrackSelector(this@MusicService, SafeTrackSelectionFactory()))
                .setHandleAudioBecomingNoisy(false)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setAudioAttributes(playbackAudioAttributes(), false)
                .setSeekBackIncrementMs(5000)
                .setSeekForwardIncrementMs(5000)
                .build()
                .apply {
                    setOffloadEnabled(false)
                    skipSilenceEnabled = localPlayer.skipSilenceEnabled
                    audioOutputs.preferredDevice()?.let { setPreferredAudioDevice(it) }
                }
            registerStreamInspector(incoming, incomingInspector)
            djFilterByPlayer[incoming] = incomingDjFilter
            crossmixProcessorByPlayer[incoming] = incomingCrossmixProcessor

            val queueItems = (0 until player.mediaItemCount).mapNotNull {
                runCatching { player.getMediaItemAt(it) }.getOrNull()
            }
            incoming.setMediaItems(queueItems, index.coerceIn(0, (queueItems.size - 1).coerceAtLeast(0)), positionMs)
            incoming.repeatMode = localPlayer.repeatMode
            incoming.shuffleModeEnabled = localPlayer.shuffleModeEnabled
            // So copia a ordem de shuffle se ela cobre exatamente a fila do deck novo (senao IllegalArgumentException).
            if (localPlayer.shuffleOrder.length == incoming.mediaItemCount) {
                runCatching { incoming.setShuffleOrder(localPlayer.shuffleOrder) }
            }
            incoming.playbackParameters = parameters
            incoming.volume = localPlayer.volume
            incoming.playWhenReady = false
            val activeSessionId = localPlayer.audioSessionId
            val previousSessionId = incoming.audioSessionId
            if (activeSessionId != C.AUDIO_SESSION_ID_UNSET && activeSessionId != 0) {
                incoming.setAudioSessionId(activeSessionId)
            }
            Timber.tag(PlaybackConstants.TAG).d(
                "Crossmix createIncoming audioSessionId: %d -> %d (result=%d)",
                previousSessionId,
                activeSessionId,
                incoming.audioSessionId,
            )
            return incoming
        }

        override fun promote(incoming: ExoPlayer, outgoing: ExoPlayer) {
            outgoing.pauseAtEndOfMediaItems = true

            transferAudioEffects(incoming)
            transferPlaybackStatsListener(incoming, outgoing)
            incoming.repeatMode = outgoing.repeatMode
            incoming.shuffleModeEnabled = outgoing.shuffleModeEnabled
            if (outgoing.mediaItemCount == incoming.mediaItemCount) {
                runCatching { incoming.setShuffleOrder(outgoing.shuffleOrder) }
            }

            localPlayer = incoming
            playbackParametersFlow.value = incoming.playbackParameters
            reconcileAudioEffectSession()
            publishStreamTelemetry(incoming)
            playerEngineHolder.dualForwardingPlayer.attachPlayer(incoming)

            val exoDeckController = controller as? ExoDeckController
            if (exoDeckController != null) {
                val filter = djFilterFor(incoming) ?: DjFilterAudioProcessor()
                exoDeckController.promoteDeck(incoming, filter)
            }

            applyEffectiveVolumeImmediately()

            val follow = object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    // depois de release() o deck antigo não pode mais ser tocado, mesmo com a mixagem ainda assentando o andamento
                    if (followedOutgoing[outgoing]?.listener !== this) return
                    if (!crossmixDirector.isTransitioning) {
                        stopFollowing(outgoing)
                        return
                    }
                    if (isPlaying) {
                        val finished = outgoing.playbackState == Player.STATE_ENDED ||
                            (outgoing.duration > 0 && outgoing.currentPosition >= outgoing.duration - 250)
                        if (!finished && !outgoing.playWhenReady) outgoing.play()
                    } else {
                        if (outgoing.playWhenReady) outgoing.pause()
                    }
                }
            }
            stopFollowing(outgoing)
            followedOutgoing[outgoing] = Follower(incoming, follow)
            incoming.addListener(follow)

            currentMediaMetadata.value = incoming.currentMetadata
            if (transitionMode == TransitionMode.CROSSMIX) {
                this@MusicService.kickOffTrackAnalysis(incoming.currentMediaItem)
                this@MusicService.kickOffUpcomingTrackAnalysis(incoming.currentMediaItemIndex)
            }
        }

        override fun release(outgoing: ExoPlayer) {
            stopFollowing(outgoing)
            unregisterStreamInspector(outgoing)
            runCatching {
                outgoing.stop()
                outgoing.clearMediaItems()
                outgoing.release()
            }
            crossmixProcessorByPlayer.remove(outgoing)
            djFilterByPlayer.remove(outgoing)
        }

        override fun discard(incoming: ExoPlayer) {
            unregisterStreamInspector(incoming)
            runCatching {
                incoming.stop()
                incoming.clearMediaItems()
                incoming.release()
            }
            crossmixProcessorByPlayer.remove(incoming)
            djFilterByPlayer.remove(incoming)
        }

        override fun crossmixBlocker(): String? = when {
            transitionMode != TransitionMode.CROSSMIX -> "Crossfade is set to ${transitionMode.name.lowercase()}, not Crossmix"
            isCrossfading -> "A plain crossfade is running"
            player.repeatMode == Player.REPEAT_MODE_ONE -> "Repeat one plays the song straight round"
            sleepTimer.pauseWhenSongEnd.value -> "The sleep timer stops after this song"
            else -> null
        }

        override fun nextIndex(): Int =
            if (player.repeatMode == Player.REPEAT_MODE_ONE) player.currentMediaItemIndex else player.nextMediaItemIndex

        override suspend fun lyrics(item: MediaItem): String? = withContext(Dispatchers.IO) {
            val stored = runCatching { database.lyrics(item.mediaId).first()?.lyrics }.getOrNull()
            if (stored != null) return@withContext stored.takeUnless { it == LyricsEntity.LYRICS_NOT_FOUND }
            val metadata = item.metadata ?: return@withContext null
            val lyrics = kotlinx.coroutines.withTimeoutOrNull(1_500L) {
                runCatching { lyricsHelper.getLyrics(metadata) }.getOrNull()
            } ?: return@withContext null
            lyrics.takeUnless { it.isBlank() || it == LyricsEntity.LYRICS_NOT_FOUND }
        }

        override fun baseParameters(): PlaybackParameters = player.playbackParameters

        override fun onMixingChanged(mixing: Boolean) {
            crossmixMixing.value = mixing
        }

        override fun onStatus(status: String) {
            _crossmixStatus.value = status
        }

        override fun albumOf(index: Int): String? {
            if (!crossfadeGapless || index !in 0 until player.mediaItemCount) return null
            return player.getMediaItemAt(index).mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }
        }

        override fun settings(): CrossmixSettings = crossmixSettings

        // PreferenceStore.get reads the copy in memory: no I/O here, nor in launchEdit's caller
        override fun learnedStartLatencyMs(): Double? =
            startLatencyFromStore(PreferenceStore.get(CrossmixStartLatencyMsKey))

        override fun onStartLatencyLearned(ms: Double) {
            val stored = startLatencyToStore(ms) ?: return
            PreferenceStore.launchEdit(dataStore) { this[CrossmixStartLatencyMsKey] = stored }
        }

        override fun kickOffAnalysis(item: MediaItem) {
            this@MusicService.kickOffTrackAnalysis(item)
        }

        override fun onPlannedMarkerChanged(marker: TransitionMarker?) {
            updateTransitionMarker(marker)
        }

        override fun fallbackDurationMs(): Long =
            if (crossfadeDurationMs > 0L) crossfadeDurationMs else 5_000L
    }

    fun updateWidget() = widgetUpdater.update()

    override fun updateWidgetImmediate() {
        if (::widgetUpdater.isInitialized) widgetUpdater.updateImmediate()
    }

    inner class MusicBinder : Binder() {
        val service: MusicService get() = this@MusicService
    }
}

private class Follower(val incoming: ExoPlayer, val listener: Player.Listener)
private data class PassSettings(val enabled: Boolean, val mode: AudioPassMode, val blocked: Boolean, val fixedVolume: Boolean)
private val passJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
