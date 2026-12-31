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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.utils.rememberPreference
import java.util.Locale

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

    LaunchedEffect(autoplay) {
        withContext(Dispatchers.IO) {
            CarConnectionReceiver.setEnabled(context, autoplay)
        }
    }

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
            !wakePartial.isNullOrBlank() -> "$wakePartial…"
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
                voiceStatus =
                    resources.getString(
                        when (next) {
                            NIGHT_MODE_ON -> R.string.car_night_chip_on
                            NIGHT_MODE_OFF -> R.string.car_night_chip_off
                            else -> R.string.car_night_chip_auto
                        },
                    )
            },
            onCycleCarProfile = {
                val options: List<CarAudioProfile?> = CarAudioProfiles.CarProfiles + null
                val currentIdx = options.indexOfFirst { it?.id == activeCarProfile?.id }
                val next = options[(currentIdx + 1) % options.size]
                playerConnection.applyManualCarAudioProfile(next)
                voiceStatus =
                    if (next != null) {
                        resources.getString(R.string.car_eq_active_banner, next.localizedName(resources))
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

internal const val QUICK_DOWNLOADS_FLAC_ID = "__car_downloads_flac__"
internal const val NIGHT_MODE_AUTO = "auto"
internal const val NIGHT_MODE_ON = "on"
internal const val NIGHT_MODE_OFF = "off"
