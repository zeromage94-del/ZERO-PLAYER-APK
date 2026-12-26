/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.car

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognizerIntent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarAudioProfile
import re.muwmix.yuma.car.CarAudioProfiles
import re.muwmix.yuma.car.CarConnectionReceiver
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.car.CarProximityVoiceTrigger
import re.muwmix.yuma.car.CarVoiceCommand
import re.muwmix.yuma.car.CarVoiceCommandParser
import re.muwmix.yuma.car.CarVoiceWakeListener
import re.muwmix.yuma.constants.CarAutoplayKey
import re.muwmix.yuma.constants.CarNightModeKey
import re.muwmix.yuma.constants.CarVoiceHandsFreeKey
import re.muwmix.yuma.constants.CarVoiceWakeWordKey
import re.muwmix.yuma.constants.CarWaveGestureKey
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.utils.rememberPreference
import java.util.Locale
import kotlin.math.abs

/** Mostra o modo carro por cima do app inteiro e mantém o aviso de conexão do carro igual à opção salva. */
@Composable
fun CarModeHost() {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val (autoplay) = rememberPreference(CarAutoplayKey, false)
    val (wakeWordRaw) = rememberPreference(CarVoiceWakeWordKey, CarVoiceCommandParser.DEFAULT_WAKE_WORD)
    // Escuta ativa da palavra de ativação ("Sentra") no Modo Carro — ligada por padrão.
    val (handsFreeEnabled, onHandsFreeEnabledChange) = rememberPreference(CarVoiceHandsFreeKey, true)
    // Gesto sem toque (aceno via proximidade + sombra de luz para Galaxy S21–S25+) — ligado por padrão.
    val (waveEnabled) = rememberPreference(CarWaveGestureKey, true)
    // Modo noturno: "auto" (reduz brilho automaticamente 19h–06h), "on" (sempre escuro), "off" (desligado).
    val (nightMode, onNightModeChange) = rememberPreference(CarNightModeKey, NIGHT_MODE_AUTO)
    val wakeWord = wakeWordRaw.trim().ifBlank { CarVoiceCommandParser.DEFAULT_WAKE_WORD }

    LaunchedEffect(autoplay) { CarConnectionReceiver.setEnabled(context, autoplay) }

    val isOpen by CarMode.isOpen.collectAsStateWithLifecycle()
    val isNightActive = remember(nightMode, isOpen) {
        when (nightMode) {
            NIGHT_MODE_ON -> true
            NIGHT_MODE_OFF -> false
            else -> {
                val hour = java.time.LocalTime.now().hour
                hour >= 19 || hour < 6
            }
        }
    }
    val playerConnection = LocalPlayerConnection.current ?: return

    var isHostResumed by remember { mutableStateOf(true) }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var requestedMicThisSession by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    var wakeListening by remember { mutableStateOf(false) }
    var wakePartial by remember { mutableStateOf<String?>(null) }
    var voicePromptOpen by remember { mutableStateOf(false) }
    var wasPlayingBeforeVoice by remember { mutableStateOf(false) }
    var showPlaylists by remember { mutableStateOf(false) }
    val uiScope = rememberCoroutineScope()
    val activeWakeListenerRef = remember { mutableStateOf<CarVoiceWakeListener?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isHostResumed = true
                    hasMicPermission =
                        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isHostResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micPermissionDenied = stringResource(R.string.car_voice_mic_permission)
    val micPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasMicPermission = granted
            if (granted) {
                onHandsFreeEnabledChange(true)
            } else {
                Toast.makeText(context, micPermissionDenied, Toast.LENGTH_LONG).show()
            }
        }

    // Solicita permissão de microfone automaticamente na 1ª abertura do Modo Carro se a escuta "Sentra" estiver ativa.
    LaunchedEffect(isOpen, handsFreeEnabled, hasMicPermission) {
        if (!isOpen) {
            requestedMicThisSession = false
        } else if (handsFreeEnabled && !hasMicPermission && !requestedMicThisSession) {
            requestedMicThisSession = true
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Autoplay ao abrir o Modo Carro quando o autoplay estiver ativo e a fila estiver pausada.
    LaunchedEffect(isOpen, autoplay) {
        if (isOpen && autoplay) {
            val player = playerConnection.player
            if (player.mediaItemCount > 0 && !player.playWhenReady) {
                if (player.playbackState == androidx.media3.common.Player.STATE_ENDED) player.seekToDefaultPosition()
                if (player.playbackState == androidx.media3.common.Player.STATE_IDLE) player.prepare()
                player.play()
            }
        }
    }

    LaunchedEffect(voiceStatus) {
        if (voiceStatus != null) {
            delay(4_500L)
            voiceStatus = null
        }
    }

    val executeVoiceCommand: (String, CarVoiceCommand?) -> Unit = remember(playerConnection, wakeWord) {
        { rawText, preParsed ->
            val command = preParsed ?: CarVoiceCommandParser.parse(rawText, wakeWord = wakeWord, requireWakeWord = false)
            when (command) {
                CarVoiceCommand.Next -> {
                    playerConnection.seekToNext()
                    voiceStatus = resources.getString(R.string.car_voice_feedback_next)
                }
                CarVoiceCommand.Previous -> {
                    playerConnection.seekToPrevious()
                    voiceStatus = resources.getString(R.string.car_voice_feedback_previous)
                }
                CarVoiceCommand.Pause -> {
                    playerConnection.player.pause()
                    voiceStatus = resources.getString(R.string.car_voice_feedback_paused)
                }
                CarVoiceCommand.Resume -> {
                    playerConnection.player.play()
                    voiceStatus = resources.getString(R.string.car_voice_feedback_resumed)
                }
                CarVoiceCommand.Like -> {
                    playerConnection.toggleLike()
                    voiceStatus = resources.getString(R.string.car_voice_feedback_liked)
                }
                CarVoiceCommand.ToggleShuffle -> {
                    val nextShuffle = !playerConnection.player.shuffleModeEnabled
                    playerConnection.player.shuffleModeEnabled = nextShuffle
                    voiceStatus = resources.getString(
                        if (nextShuffle) R.string.car_voice_feedback_shuffle_on else R.string.car_voice_feedback_shuffle_off,
                    )
                }
                CarVoiceCommand.ShowPlaylists -> {
                    showPlaylists = true
                    voiceStatus = resources.getString(R.string.car_playlists_quick)
                }
                CarVoiceCommand.StartRadio -> {
                    playerConnection.startRadioSeamlessly()
                    voiceStatus = resources.getString(R.string.car_voice_feedback_radio)
                }
                CarVoiceCommand.DownloadCurrent -> {
                    voiceStatus =
                        playerConnection.downloadCurrentSongInFlac()
                            ?: resources.getString(R.string.car_nothing_playing)
                }
                is CarVoiceCommand.PlayPlaylist -> {
                    showPlaylists = false
                    voiceStatus = resources.getString(R.string.car_voice_searching, command.query)
                    playerConnection.playFromVoiceSearch(CarVoiceCommandParser.toPlaybackSearchText(command)) { feedback ->
                        voiceStatus = feedback
                    }
                }
                is CarVoiceCommand.PlayAlbum -> {
                    showPlaylists = false
                    voiceStatus = resources.getString(R.string.car_voice_searching, command.query)
                    playerConnection.playFromVoiceSearch(CarVoiceCommandParser.toPlaybackSearchText(command)) { feedback ->
                        voiceStatus = feedback
                    }
                }
                is CarVoiceCommand.PlayQuery -> {
                    showPlaylists = false
                    voiceStatus = resources.getString(R.string.car_voice_searching, command.query)
                    playerConnection.playFromVoiceSearch(CarVoiceCommandParser.toPlaybackSearchText(command)) { feedback ->
                        voiceStatus = feedback
                    }
                }
                null -> {
                    voiceStatus = resources.getString(R.string.car_voice_searching, rawText)
                    playerConnection.playFromVoiceSearch(rawText) { feedback ->
                        voiceStatus = feedback
                    }
                }
            }
        }
    }

    val voicePrompt = stringResource(R.string.car_voice_prompt_hint, wakeWord)
    val voiceUnavailable = stringResource(R.string.car_voice_unavailable)

    val voiceLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            voicePromptOpen = false
            val candidates =
                if (result.resultCode == Activity.RESULT_OK) {
                    result.data
                        ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                        .orEmpty()
                        .filter { it.isNotBlank() }
                } else {
                    emptyList()
                }
            val best = CarVoiceCommandParser.selectBestCandidate(candidates, wakeWord = wakeWord, requireWakeWord = false)
            if (best != null) {
                executeVoiceCommand(best.first, best.second)
            } else if (candidates.isNotEmpty()) {
                executeVoiceCommand(candidates.first(), null)
            } else if (wasPlayingBeforeVoice) {
                // Fechou sem falar nada ou cancelou: retoma a música automaticamente!
                playerConnection.player.play()
            }
            wasPlayingBeforeVoice = false
            activeWakeListenerRef.value?.resumeAfterExternalVoice(delayMs = 800L)
        }

    val launchVoice: (Boolean) -> Unit = remember(voiceLauncher, voicePrompt, voiceUnavailable, playerConnection, uiScope) {
        { vibrate ->
            if (!voicePromptOpen) {
                voicePromptOpen = true
                wakePartial = null
                wasPlayingBeforeVoice = playerConnection.player.isPlaying || playerConnection.player.playWhenReady
                if (vibrate) vibrateShort(context)
                // Libera o microfone da escuta contínua antes de abrir o Google Voz.
                val hadWakeListener = activeWakeListenerRef.value != null
                activeWakeListenerRef.value?.pauseForExternalVoice()
                uiScope.launch {
                    if (hadWakeListener) delay(160L)
                    val languageTag = Locale.getDefault().toLanguageTag().ifBlank { "pt-BR" }
                    val intent =
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            // LANGUAGE_MODEL_WEB_SEARCH reconhece nomes de músicas e artistas em inglês + português
                            // muito melhor que FREE_FORM (mesmo índice de busca do Google/YouTube).
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                            .putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
                            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4_500L)
                            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4_000L)
                            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1_500L)
                    try {
                        voiceLauncher.launch(intent)
                    } catch (_: ActivityNotFoundException) {
                        voicePromptOpen = false
                        wasPlayingBeforeVoice = false
                        activeWakeListenerRef.value?.resumeAfterExternalVoice(delayMs = 500L)
                        Toast.makeText(context, voiceUnavailable, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    val latestWakeWord by rememberUpdatedState(wakeWord)
    val latestExecuteVoiceCommand by rememberUpdatedState(executeVoiceCommand)
    val latestLaunchVoice by rememberUpdatedState(launchVoice)

    if (!isOpen) return

    // Escuta ativa da palavra de ativação ("Sentra"):
    // - "Sentra tocar <música/playlist>" -> toca imediatamente!
    // - "Sentra" (sozinho) -> abre o Google Voz imediatamente para falar a música ou playlist!
    DisposableEffect(isOpen, isHostResumed, handsFreeEnabled, hasMicPermission) {
        if (!isOpen || !isHostResumed || !handsFreeEnabled || !hasMicPermission) {
            wakeListening = false
            wakePartial = null
            activeWakeListenerRef.value = null
            onDispose { }
        } else {
            val listener =
                CarVoiceWakeListener(
                    context = context,
                    wakeWordProvider = { latestWakeWord },
                    onStateChange = { listening, partial ->
                        wakeListening = listening
                        wakePartial = partial
                    },
                    onWakeWordOnlyDetected = {
                        latestLaunchVoice(true)
                    },
                    onCommandDetected = { rawText, command ->
                        vibrateShort(context)
                        latestExecuteVoiceCommand(rawText, command)
                    },
                    onUnavailable = {
                        wakeListening = false
                        voiceStatus = voiceUnavailable
                    },
                )
            activeWakeListenerRef.value = listener
            if (!voicePromptOpen) {
                listener.start()
            }
            onDispose {
                if (activeWakeListenerRef.value === listener) {
                    activeWakeListenerRef.value = null
                }
                listener.stop()
                wakeListening = false
                wakePartial = null
            }
        }
    }

    // Aceno sem toque (sensor de proximidade IR/ToF + sombra de luz ambiente para Galaxy S21–S25+):
    // passa a mão na frente da tela para abrir o Google Voz sem encostar em nada.
    DisposableEffect(isOpen, isHostResumed, waveEnabled, voicePromptOpen) {
        if (!isOpen || !isHostResumed || !waveEnabled || voicePromptOpen) {
            onDispose { }
        } else {
            val trigger =
                CarProximityVoiceTrigger(context) {
                    latestLaunchVoice(true)
                }
            trigger.start()
            onDispose {
                trigger.stop()
            }
        }
    }

    val activeCarProfile by playerConnection.activeCarProfile.collectAsStateWithLifecycle()
    val bannerText =
        when {
            !wakePartial.isNullOrBlank() -> "🎤 $wakePartial…"
            else -> voiceStatus
        }

    Dialog(
        onDismissRequest = CarMode::close,
        properties =
            DialogProperties(
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            if (window != null) {
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowCompat.getInsetsController(window, window.decorView).run {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
            onDispose {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        LaunchedEffect(window, isNightActive) {
            window ?: return@LaunchedEffect
            val attrs = window.attributes
            val desiredBrightness = if (isNightActive) 0.22f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            if (attrs.screenBrightness != desiredBrightness) {
                attrs.screenBrightness = desiredBrightness
                window.attributes = attrs
            }
        }
        CarModeScreen(
            playerConnection = playerConnection,
            wakeWord = wakeWord,
            handsFreeEnabled = handsFreeEnabled && hasMicPermission,
            wakeListening = wakeListening,
            nightMode = nightMode,
            isNightActive = isNightActive,
            activeCarProfile = activeCarProfile,
            voiceStatus = bannerText,
            showPlaylists = showPlaylists,
            onToggleHandsFree = {
                if (!hasMicPermission) {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    val next = !handsFreeEnabled
                    onHandsFreeEnabledChange(next)
                    voiceStatus =
                        if (next) {
                            resources.getString(R.string.car_voice_chip_on, wakeWord)
                        } else {
                            resources.getString(R.string.car_voice_chip_off, wakeWord)
                        }
                }
            },
            onCycleNightMode = {
                val next =
                    when (nightMode) {
                        NIGHT_MODE_AUTO -> NIGHT_MODE_ON
                        NIGHT_MODE_ON -> NIGHT_MODE_OFF
                        else -> NIGHT_MODE_AUTO
                    }
                onNightModeChange(next)
            },
            onCycleCarProfile = {
                val options: List<CarAudioProfile?> = CarAudioProfiles.CarProfiles + null
                val currentIdx = options.indexOfFirst { it?.id == activeCarProfile?.id }
                val next = options[(currentIdx + 1) % options.size]
                playerConnection.applyManualCarAudioProfile(next)
                voiceStatus =
                    if (next != null) {
                        resources.getString(R.string.car_eq_active_banner, next.displayName)
                    } else {
                        resources.getString(R.string.car_eq_off_banner)
                    }
            },
            onTogglePlaylists = { showPlaylists = !showPlaylists },
            onSelectPlaylist = { playlistId, title ->
                showPlaylists = false
                uiScope.launch {
                    val items =
                        withContext(Dispatchers.IO) {
                            if (playlistId == QUICK_DOWNLOADS_FLAC_ID) {
                                val downloaded =
                                    runCatching { playerConnection.database.downloadedSongs().first() }.getOrDefault(emptyList()) +
                                        runCatching { playerConnection.database.localSongs().first() }.getOrDefault(emptyList())
                                downloaded.distinctBy { it.song.id }.map { it.toMediaItem() }
                            } else {
                                runCatching { playerConnection.database.playlistSongs(playlistId).first() }
                                    .getOrDefault(emptyList())
                                    .map { it.song.toMediaItem() }
                            }
                        }
                    if (items.isNotEmpty()) {
                        playerConnection.playQueue(ListQueue(title = title, items = items))
                        voiceStatus = "$title (${items.size})"
                    } else {
                        voiceStatus = resources.getString(R.string.playlist_is_empty)
                    }
                }
            },
            onSwipeNext = {
                vibrateShort(context)
                playerConnection.seekToNext()
                voiceStatus = resources.getString(R.string.car_voice_feedback_next)
            },
            onSwipePrevious = {
                vibrateShort(context)
                playerConnection.seekToPrevious()
                voiceStatus = resources.getString(R.string.car_voice_feedback_previous)
            },
            onLongPressCover = {
                vibrateShort(context)
                playerConnection.toggleLike()
                voiceStatus = resources.getString(R.string.car_voice_feedback_liked)
            },
            onVoice = { launchVoice(false) },
        )
    }
}

private fun vibrateShort(context: android.content.Context) {
    runCatching {
        val vibrator =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }
        vibrator?.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

private const val QUICK_DOWNLOADS_FLAC_ID = "__car_downloads_flac__"
private const val NIGHT_MODE_AUTO = "auto"
private const val NIGHT_MODE_ON = "on"
private const val NIGHT_MODE_OFF = "off"

@Composable
private fun CarModeScreen(
    playerConnection: PlayerConnection,
    wakeWord: String,
    handsFreeEnabled: Boolean,
    wakeListening: Boolean,
    nightMode: String,
    isNightActive: Boolean,
    activeCarProfile: CarAudioProfile?,
    voiceStatus: String?,
    showPlaylists: Boolean,
    onToggleHandsFree: () -> Unit,
    onCycleNightMode: () -> Unit,
    onCycleCarProfile: () -> Unit,
    onTogglePlaylists: () -> Unit,
    onSelectPlaylist: (playlistId: String, title: String) -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    onLongPressCover: () -> Unit,
    onVoice: () -> Unit,
) {
    val metadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val currentSong by playerConnection.currentSong.collectAsStateWithLifecycle(initialValue = null)
    val sourceLabel by playerConnection.playbackSourceLabel.collectAsStateWithLifecycle(initialValue = "")
    val noMusic = stringResource(R.string.car_nothing_playing)

    val artworkModel: Any? =
        metadata?.thumbnailUrl
            ?: currentSong?.song?.thumbnailUrl
            ?: playerConnection.player.currentMediaItem?.mediaMetadata?.artworkUri
    val displayTitle =
        metadata?.title?.takeIf(String::isNotBlank)
            ?: currentSong?.song?.title?.takeIf(String::isNotBlank)
            ?: playerConnection.player.currentMediaItem?.mediaMetadata?.title?.toString()?.takeIf(String::isNotBlank)
            ?: noMusic
    val displayArtist =
        metadata?.artists?.joinToString { it.name }?.takeIf(String::isNotBlank)
            ?: currentSong?.artists?.joinToString { it.name }?.takeIf(String::isNotBlank)
            ?: playerConnection.player.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()

    val swipeThresholdPx = with(LocalDensity.current) { 52.dp.toPx() }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val longPressTimeoutMs = LocalViewConfiguration.current.longPressTimeoutMillis
    val animationsDisabled = re.muwmix.yuma.LocalAnimationsDisabled.current
    val coverDragScope = rememberCoroutineScope()
    val coverDragOffset = remember { androidx.compose.animation.core.Animatable(0f) }

    val latestSwipeNext by rememberUpdatedState(onSwipeNext)
    val latestSwipePrevious by rememberUpdatedState(onSwipePrevious)
    val latestLongPressCover by rememberUpdatedState(onLongPressCover)
    val latestVoice by rememberUpdatedState(onVoice)

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(24.dp),
        ) {
            // Capa gigante interativa com handler unificado (zero conflito entre deslizar, tocar e segurar):
            // deslizar esq/dir = próxima/anterior, segurar = curtir, tocar = abrir Google Voz.
            val cover: @Composable (Modifier) -> Unit = { modifier ->
                Box(
                    modifier =
                        modifier
                            .graphicsLayer { translationX = coverDragOffset.value }
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .pointerInput(swipeThresholdPx, touchSlop, longPressTimeoutMs) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val downTimeMs = System.currentTimeMillis()
                                    var totalDx = 0f
                                    var totalDy = 0f
                                    var isDraggingHorizontally = false
                                    var longPressTriggered = false
                                    while (true) {
                                        val remainingLongPress = (downTimeMs + longPressTimeoutMs) - System.currentTimeMillis()
                                        val event =
                                            if (!isDraggingHorizontally && !longPressTriggered && remainingLongPress > 0L) {
                                                withTimeoutOrNull(remainingLongPress) { awaitPointerEvent() }
                                            } else {
                                                awaitPointerEvent()
                                            }
                                        if (event == null) {
                                            if (abs(totalDx) < touchSlop && abs(totalDy) < touchSlop) {
                                                longPressTriggered = true
                                                latestLongPressCover()
                                            }
                                            continue
                                        }
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            if (isDraggingHorizontally) {
                                                if (totalDx <= -swipeThresholdPx) {
                                                    latestSwipeNext()
                                                } else if (totalDx >= swipeThresholdPx) {
                                                    latestSwipePrevious()
                                                }
                                            } else if (!longPressTriggered) {
                                                val heldMs = System.currentTimeMillis() - downTimeMs
                                                if (heldMs >= longPressTimeoutMs && abs(totalDx) < touchSlop && abs(totalDy) < touchSlop) {
                                                    latestLongPressCover()
                                                } else if (abs(totalDx) < touchSlop * 2f && abs(totalDy) < touchSlop * 2f) {
                                                    latestVoice()
                                                }
                                            }
                                            coverDragScope.launch {
                                                if (animationsDisabled) {
                                                    coverDragOffset.snapTo(0f)
                                                } else {
                                                    coverDragOffset.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = androidx.compose.animation.core.spring(
                                                            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                                                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                                                        ),
                                                    )
                                                }
                                            }
                                            break
                                        }
                                        val delta = change.positionChange()
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        if (!isDraggingHorizontally && abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 0.7f) {
                                            isDraggingHorizontally = true
                                        }
                                        if (isDraggingHorizontally) {
                                            change.consume()
                                            val clamped = (totalDx * 0.45f).coerceIn(-swipeThresholdPx * 1.6f, swipeThresholdPx * 1.6f)
                                            coverDragScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                                coverDragOffset.snapTo(clamped)
                                            }
                                        }
                                    }
                                }
                            },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    AsyncImage(
                        model = artworkModel,
                        contentDescription = stringResource(R.string.voice_search),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier =
                            Modifier
                                .padding(12.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.62f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mic),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.car_gesture_hint),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            val details: @Composable () -> Unit = {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .pointerInput(swipeThresholdPx, touchSlop) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var totalDx = 0f
                                    var totalDy = 0f
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) {
                                            if (abs(totalDx) >= swipeThresholdPx && abs(totalDx) > abs(totalDy) * 0.7f) {
                                                change.consume()
                                                if (totalDx < 0f) latestSwipeNext() else latestSwipePrevious()
                                            }
                                            break
                                        }
                                        val delta = change.positionChange()
                                        totalDx += delta.x
                                        totalDy += delta.y
                                        if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 0.7f) {
                                            change.consume()
                                        }
                                    }
                                }
                            },
                ) {
                    CarText(displayTitle, displayArtist, sourceLabel)
                }
            }
            val statusBar: @Composable () -> Unit = {
                CarTopStatusBar(
                    wakeWord = wakeWord,
                    handsFreeEnabled = handsFreeEnabled,
                    wakeListening = wakeListening,
                    nightMode = nightMode,
                    isNightActive = isNightActive,
                    activeCarProfile = activeCarProfile,
                    voiceStatus = voiceStatus,
                    onToggleHandsFree = onToggleHandsFree,
                    onCycleNightMode = onCycleNightMode,
                    onCycleCarProfile = onCycleCarProfile,
                )
            }

            if (maxWidth > maxHeight) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    cover(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true))
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        statusBar()
                        details()
                        CarProgress(playerConnection)
                        CarTransport(playerConnection, sideSize = 80.dp, playSize = 104.dp)
                        CarExtras(playerConnection, onVoice, onTogglePlaylists, size = 64.dp)
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    statusBar()
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        cover(Modifier.aspectRatio(1f))
                    }
                    details()
                    CarProgress(playerConnection)
                    CarTransport(playerConnection, sideSize = 96.dp, playSize = 128.dp)
                    CarExtras(playerConnection, onVoice, onTogglePlaylists, size = 72.dp)
                }
            }
        }

        if (showPlaylists) {
            val quickPlaylists by remember(playerConnection) {
                playerConnection.database.playlistsByUpdatedDateAsc()
            }.collectAsStateWithLifecycle(initialValue = emptyList())
            CarQuickPlaylistsOverlay(
                playlists = quickPlaylists.asReversed().take(8),
                onSelect = onSelectPlaylist,
                onDismiss = onTogglePlaylists,
            )
        }

        // Modo Noturno OLED: atenua o brilho visual à noite (automático 19h–06h ou manual).
        if (isNightActive) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.36f)),
            )
        }
    }
}

@Composable
private fun CarQuickPlaylistsOverlay(
    playlists: List<Playlist>,
    onSelect: (playlistId: String, title: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val downloadsTitle = stringResource(R.string.car_playlists_downloads_flac)
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .safeDrawingPadding()
                .padding(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.car_playlists_quick),
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                CarButton(R.drawable.close, stringResource(R.string.car_mode_close), size = 60.dp, onClick = onDismiss)
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = QUICK_DOWNLOADS_FLAC_ID) {
                    CarPlaylistBigCard(
                        title = downloadsTitle,
                        subtitle = "Offline · Lossless",
                        highlighted = true,
                        onClick = { onSelect(QUICK_DOWNLOADS_FLAC_ID, downloadsTitle) },
                    )
                }
                if (playlists.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.car_playlists_empty),
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 18.sp,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                } else {
                    items(playlists, key = { it.id }) { playlist ->
                        CarPlaylistBigCard(
                            title = playlist.title,
                            subtitle = "${playlist.songCount} músicas",
                            highlighted = false,
                            onClick = { onSelect(playlist.id, playlist.title) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CarPlaylistBigCard(
    title: String,
    subtitle: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val bg =
        if (highlighted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        } else {
            Color.White.copy(alpha = 0.12f)
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(bg)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 15.sp,
                maxLines = 1,
            )
        }
        Icon(
            painter = painterResource(R.drawable.play),
            contentDescription = null,
            tint = if (highlighted) MaterialTheme.colorScheme.primary else Color.White,
            modifier = Modifier.size(30.dp),
        )
    }
}

@Composable
private fun CarTopStatusBar(
    wakeWord: String,
    handsFreeEnabled: Boolean,
    wakeListening: Boolean,
    nightMode: String,
    isNightActive: Boolean,
    activeCarProfile: CarAudioProfile?,
    voiceStatus: String?,
    onToggleHandsFree: () -> Unit,
    onCycleNightMode: () -> Unit,
    onCycleCarProfile: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CarStatusPill(
                icon = R.drawable.equalizer,
                text =
                    if (activeCarProfile != null) {
                        "EQ · ${activeCarProfile.shortName}"
                    } else {
                        stringResource(R.string.car_eq_chip_off)
                    },
                highlighted = activeCarProfile != null,
                onClick = onCycleCarProfile,
            )
            CarStatusPill(
                icon = R.drawable.mic,
                text =
                    if (handsFreeEnabled) {
                        stringResource(R.string.car_voice_chip_on, wakeWord)
                    } else {
                        stringResource(R.string.car_voice_chip_off, wakeWord)
                    },
                highlighted = handsFreeEnabled || wakeListening,
                onClick = onToggleHandsFree,
            )
            CarStatusPill(
                icon = R.drawable.dark_mode,
                text =
                    when (nightMode) {
                        NIGHT_MODE_ON -> stringResource(R.string.car_night_chip_on)
                        NIGHT_MODE_OFF -> stringResource(R.string.car_night_chip_off)
                        else -> stringResource(R.string.car_night_chip_auto)
                    },
                highlighted = isNightActive,
                onClick = onCycleNightMode,
            )
        }
        if (!voiceStatus.isNullOrBlank()) {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = voiceStatus,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CarStatusPill(
    icon: Int,
    text: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val bg =
        if (highlighted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        } else {
            Color.White.copy(alpha = 0.12f)
        }
    val fg = if (highlighted) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f)
    Row(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(bg)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = text,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CarText(
    title: String,
    artist: String,
    sourceLabel: String = "",
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 30.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = artist,
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 21.sp,
            lineHeight = 26.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (sourceLabel.isNotBlank()) {
            val isLossless = sourceLabel.contains("FLAC", ignoreCase = true)
            Box(
                modifier =
                    Modifier
                        .clip(CircleShape)
                        .background(
                            if (isLossless) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                            } else {
                                Color.White.copy(alpha = 0.12f)
                            },
                        )
                        .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = sourceLabel,
                    color = if (isLossless) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Só mostra o andamento: arrastar uma barra fina não é coisa para fazer dirigindo. */
@Composable
private fun CarProgress(playerConnection: PlayerConnection) {
    var fraction by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playerConnection) {
        while (true) {
            val player = playerConnection.player
            fraction =
                if (player.duration > 0) (player.currentPosition.toFloat() / player.duration).coerceIn(0f, 1f) else 0f
            delay(1_000)
        }
    }
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(shape)
                .background(Color.White.copy(alpha = 0.2f)),
    ) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun CarTransport(
    playerConnection: PlayerConnection,
    sideSize: Dp,
    playSize: Dp,
) {
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarButton(R.drawable.skip_previous, stringResource(R.string.previous_track), sideSize) {
            playerConnection.seekToPrevious()
        }
        CarButton(
            icon = if (isPlaying) R.drawable.pause else R.drawable.play,
            label = stringResource(R.string.play_pause),
            size = playSize,
            background = MaterialTheme.colorScheme.primary,
            tint = MaterialTheme.colorScheme.onPrimary,
        ) {
            playerConnection.player.togglePlayPause()
        }
        CarButton(R.drawable.skip_next, stringResource(R.string.next), sideSize) {
            playerConnection.seekToNext()
        }
    }
}

@Composable
private fun CarExtras(
    playerConnection: PlayerConnection,
    onVoice: () -> Unit,
    onTogglePlaylists: () -> Unit,
    size: Dp,
) {
    val song by playerConnection.currentSong.collectAsStateWithLifecycle(initialValue = null)
    val isShuffled by playerConnection.shuffleModeEnabled.collectAsStateWithLifecycle()
    val isLiked = song?.song?.liked == true
    val active = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarButton(
            icon = if (isLiked) R.drawable.favorite else R.drawable.favorite_border,
            label = stringResource(R.string.action_like),
            size = size,
            tint = if (isLiked) active else Color.White,
            onClick = playerConnection::toggleLike,
        )
        CarButton(
            icon = R.drawable.queue_music,
            label = stringResource(R.string.car_playlists_quick),
            size = size,
            onClick = onTogglePlaylists,
        )
        CarButton(
            icon = R.drawable.shuffle,
            label = stringResource(R.string.shuffle),
            size = size,
            tint = if (isShuffled) active else Color.White,
        ) {
            playerConnection.player.shuffleModeEnabled = !isShuffled
        }
        CarButton(R.drawable.mic, stringResource(R.string.voice_search), size, onClick = onVoice)
        CarButton(R.drawable.close, stringResource(R.string.car_mode_close), size, onClick = CarMode::close)
    }
}

@Composable
private fun CarButton(
    icon: Int,
    label: String,
    size: Dp,
    background: Color = Color.White.copy(alpha = 0.12f),
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(background)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = tint, modifier = Modifier.size(size / 2))
    }
}
