package re.muwmix.yuma.car

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import timber.log.Timber
import java.util.Locale

/**
 * Escuta ativa da palavra de ativação (ex.: "Sentra") enquanto a tela do Modo Carro está visível:
 * - No Android 12+ (API 31+), prefere [SpeechRecognizer.createOnDeviceSpeechRecognizer] (SODA local,
 *   sem bipe do Google e sem derrubar a música no Bluetooth), com fallback automático para o
 *   [SpeechRecognizer.createSpeechRecognizer] padrão caso o modelo offline não esteja disponível.
 * - Reaproveita a instância do [SpeechRecognizer] entre ciclos (só recria em erro fatal).
 * - Fluxo duplo inteligente:
 *   1) Se o usuário falar "Sentra, tocar Creep" ou "Sentra, tocar playlist Tudão" direto, executa
 *      assim que a frase estabiliza (~1,1s) sem esperar o silêncio longo do reconhecedor.
 *   2) Se o usuário falar apenas "Sentra" e pausar (~0,95s) ou encerrar a fala, libera o microfone
 *      imediatamente e chama [onWakeWordOnlyDetected] para abrir o Google Voz.
 */
class CarVoiceWakeListener(
    private val context: Context,
    private val wakeWordProvider: () -> String,
    private val onStateChange: (listening: Boolean, partialText: String?) -> Unit,
    private val onWakeWordOnlyDetected: () -> Unit,
    private val onCommandDetected: (rawText: String, command: CarVoiceCommand) -> Unit,
    private val onUnavailable: (() -> Unit)? = null,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val isMainThread: () -> Boolean = { Looper.myLooper() == Looper.getMainLooper() },
    private val onDeviceAvailable: () -> Boolean = {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    },
    private val standardAvailable: () -> Boolean = {
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    },
    private val onDeviceFactory: () -> SpeechRecognizer? = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        } else {
            null
        }
    },
    private val standardFactory: () -> SpeechRecognizer? = {
        runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
    },
    private val intentFactory: (usingOnDevice: Boolean) -> Intent = { onDevice ->
        val languageTag = Locale.getDefault().toLanguageTag().ifBlank { "pt-BR" }
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 8_000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 20_000L)
            if (onDevice) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }
    },
) {
    private var recognizer: SpeechRecognizer? = null
    private var usingOnDevice = false
    private var onDeviceFailed = false
    private var running = false
    private var pausedForModal = false
    private var handledCurrentUtterance = false
    private var consecutiveErrors = 0

    private val restartRunnable = Runnable {
        if (running && !pausedForModal) startListeningCycle(recreate = false)
    }

    private val recreateRunnable = Runnable {
        if (running && !pausedForModal) startListeningCycle(recreate = true)
    }

    private var pendingSettleRunnable: Runnable? = null

    fun start(): Boolean {
        if (running && !pausedForModal) return true
        val hasOnDevice = !onDeviceFailed && onDeviceAvailable()
        val hasStandard = standardAvailable()
        if (!hasOnDevice && !hasStandard) {
            Timber.tag(TAG).w("Nenhum SpeechRecognizer disponível neste aparelho")
            onUnavailable?.invoke()
            return false
        }
        running = true
        pausedForModal = false
        consecutiveErrors = 0
        cancelScheduledRestarts()
        mainHandler.post(recreateRunnable)
        return true
    }

    /**
     * Pausa e destrói o reconhecedor de fundo antes de abrir o modal do Google Voz,
     * garantindo que o microfone seja 100% liberado para o [RecognizerIntent.ACTION_RECOGNIZE_SPEECH].
     */
    fun pauseForExternalVoice() {
        pausedForModal = true
        cancelPendingSettle()
        cancelScheduledRestarts()
        destroyRecognizerNow()
        onStateChange(false, null)
    }

    /** Retoma a escuta após o modal do Google Voz fechar. */
    fun resumeAfterExternalVoice(delayMs: Long = 700L) {
        if (!running) return
        pausedForModal = false
        consecutiveErrors = 0
        scheduleRestart(delayMs, recreate = true)
    }

    fun stop() {
        running = false
        pausedForModal = false
        cancelPendingSettle()
        cancelScheduledRestarts()
        destroyRecognizerNow()
        onStateChange(false, null)
    }

    private fun destroyRecognizerNow() {
        val cleanup = {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
            usingOnDevice = false
        }
        if (isMainThread()) {
            cleanup()
        } else {
            mainHandler.post(cleanup)
        }
    }

    private fun createRecognizer(): SpeechRecognizer? {
        if (!onDeviceFailed && onDeviceAvailable()) {
            val onDevice = onDeviceFactory()
            if (onDevice != null) {
                usingOnDevice = true
                Timber.tag(TAG).d("Usando SpeechRecognizer on-device (SODA)")
                return onDevice
            }
        }
        usingOnDevice = false
        return standardFactory()?.also {
            Timber.tag(TAG).d("Usando SpeechRecognizer padrão do sistema")
        }
    }

    private fun startListeningCycle(recreate: Boolean) {
        if (!running || pausedForModal) return
        cancelPendingSettle()
        handledCurrentUtterance = false

        if (recreate || recognizer == null) {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = createRecognizer()
        }

        val sr = recognizer ?: run {
            stop()
            onUnavailable?.invoke()
            return
        }

        sr.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!running || pausedForModal) return
                    consecutiveErrors = 0
                    onStateChange(true, null)
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!running || pausedForModal || handledCurrentUtterance) return
                    val matches =
                        partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty()
                            .filter { it.isNotBlank() }
                    if (matches.isEmpty()) return

                    val wake = wakeWordProvider()
                    val bestCommand = CarVoiceCommandParser.selectBestCandidate(matches, wakeWord = wake, requireWakeWord = true)
                    if (bestCommand != null) {
                        val (rawText, command) = bestCommand
                        onStateChange(true, rawText)
                        val settleMs = if (isInstantAction(command)) INSTANT_ACTION_SETTLE_MS else QUERY_SETTLE_MS
                        schedulePendingSettle(settleMs) {
                            if (!running || pausedForModal || handledCurrentUtterance) return@schedulePendingSettle
                            handledCurrentUtterance = true
                            Timber.tag(TAG).i("Wake+comando (parcial): '%s' -> %s", rawText, command)
                            runCatching { recognizer?.cancel() }
                            onStateChange(true, null)
                            onCommandDetected(rawText, command)
                            scheduleRestart(delayMs = POST_COMMAND_RESTART_MS, recreate = false)
                        }
                        return
                    }

                    val wakeOnlyHit = matches.firstOrNull { CarVoiceCommandParser.isWakeWordOnly(it, wakeWord = wake) }
                    if (wakeOnlyHit != null) {
                        onStateChange(true, wakeOnlyHit)
                        schedulePendingSettle(WAKE_ONLY_SETTLE_MS) {
                            if (!running || pausedForModal || handledCurrentUtterance) return@schedulePendingSettle
                            handledCurrentUtterance = true
                            Timber.tag(TAG).i("Wake word detectada ('%s') -> abrindo Google Voz", wakeOnlyHit)
                            pauseForExternalVoice()
                            onWakeWordOnlyDetected()
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (!running || pausedForModal) return
                    consecutiveErrors = 0
                    cancelPendingSettle()
                    if (handledCurrentUtterance) {
                        handledCurrentUtterance = false
                        scheduleRestart(delayMs = 500L, recreate = false)
                        return
                    }
                    val matches =
                        results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty()
                            .filter { it.isNotBlank() }
                    val wake = wakeWordProvider()

                    val bestCommand = CarVoiceCommandParser.selectBestCandidate(matches, wakeWord = wake, requireWakeWord = true)
                    if (bestCommand != null) {
                        handledCurrentUtterance = true
                        Timber.tag(TAG).i("Wake+comando (final): '%s' -> %s", bestCommand.first, bestCommand.second)
                        onStateChange(true, null)
                        onCommandDetected(bestCommand.first, bestCommand.second)
                        scheduleRestart(delayMs = POST_COMMAND_RESTART_MS, recreate = false)
                        return
                    }

                    val wakeOnlyHit = matches.firstOrNull { CarVoiceCommandParser.isWakeWordOnly(it, wakeWord = wake) }
                    if (wakeOnlyHit != null) {
                        handledCurrentUtterance = true
                        Timber.tag(TAG).i("Wake word final ('%s') -> abrindo Google Voz", wakeOnlyHit)
                        pauseForExternalVoice()
                        onWakeWordOnlyDetected()
                        return
                    }

                    scheduleRestart(delayMs = IDLE_RESTART_MS, recreate = false)
                }

                override fun onError(error: Int) {
                    if (!running || pausedForModal) return
                    cancelPendingSettle()
                    if (handledCurrentUtterance) {
                        handledCurrentUtterance = false
                        scheduleRestart(delayMs = IDLE_RESTART_MS, recreate = false)
                        return
                    }
                    Timber.tag(TAG).d("SpeechRecognizer onError=%d onDevice=%s", error, usingOnDevice)
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        -> {
                            consecutiveErrors = 0
                            scheduleRestart(delayMs = IDLE_RESTART_MS, recreate = false)
                        }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            stop()
                        }
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                        -> {
                            if (usingOnDevice) {
                                Timber.tag(TAG).w("On-device indisponível para idioma; alternando para reconhecedor padrão")
                                onDeviceFailed = true
                                consecutiveErrors = 0
                                scheduleRestart(delayMs = 400L, recreate = true)
                            } else {
                                handleStandardFailure(error)
                            }
                        }
                        else -> {
                            if (usingOnDevice) {
                                consecutiveErrors++
                                if (consecutiveErrors >= MAX_ON_DEVICE_ERRORS) {
                                    Timber.tag(TAG).w("Erros repetidos no on-device (err=%d); alternando para reconhecedor padrão", error)
                                    onDeviceFailed = true
                                    consecutiveErrors = 0
                                    scheduleRestart(delayMs = 600L, recreate = true)
                                } else {
                                    scheduleRestart(delayMs = backoffDelayMs(consecutiveErrors), recreate = true)
                                }
                            } else {
                                handleStandardFailure(error)
                            }
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            },
        )

        val intent = intentFactory(usingOnDevice)
        runCatching { sr.startListening(intent) }
            .onFailure { err ->
                Timber.tag(TAG).w(err, "Falha ao iniciar SpeechRecognizer (onDevice=%s)", usingOnDevice)
                if (usingOnDevice) {
                    onDeviceFailed = true
                    consecutiveErrors = 0
                    scheduleRestart(delayMs = 600L, recreate = true)
                } else {
                    handleStandardFailure(errorCode = -1)
                }
            }
    }

    private fun handleStandardFailure(errorCode: Int) {
        consecutiveErrors++
        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
            Timber.tag(TAG).w(
                "SpeechRecognizer falhou %d vezes seguidas (err=%d); encerrando escuta ativa",
                consecutiveErrors,
                errorCode,
            )
            stop()
            onUnavailable?.invoke()
            return
        }
        scheduleRestart(delayMs = backoffDelayMs(consecutiveErrors), recreate = true)
    }

    private fun backoffDelayMs(attempt: Int): Long {
        val shift = (attempt - 1).coerceIn(0, 4)
        return (INITIAL_ERROR_BACKOFF_MS shl shift).coerceAtMost(MAX_ERROR_BACKOFF_MS)
    }

    private fun isInstantAction(command: CarVoiceCommand): Boolean =
        command !is CarVoiceCommand.PlayQuery &&
            command !is CarVoiceCommand.PlayPlaylist &&
            command !is CarVoiceCommand.PlayAlbum

    private fun schedulePendingSettle(delayMs: Long, action: () -> Unit) {
        cancelPendingSettle()
        val runnable = Runnable(action)
        pendingSettleRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingSettle() {
        pendingSettleRunnable?.let(mainHandler::removeCallbacks)
        pendingSettleRunnable = null
    }

    private fun cancelScheduledRestarts() {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.removeCallbacks(recreateRunnable)
    }

    private fun scheduleRestart(delayMs: Long, recreate: Boolean) {
        cancelScheduledRestarts()
        if (!running || pausedForModal) return
        if (recreate) {
            mainHandler.postDelayed(recreateRunnable, delayMs)
        } else {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    internal companion object {
        const val TAG = "CarVoiceWake"
        const val WAKE_ONLY_SETTLE_MS = 950L
        const val INSTANT_ACTION_SETTLE_MS = 450L
        const val QUERY_SETTLE_MS = 1_150L
        const val POST_COMMAND_RESTART_MS = 1_200L
        const val IDLE_RESTART_MS = 1_200L
        const val MAX_ON_DEVICE_ERRORS = 2
        const val MAX_CONSECUTIVE_ERRORS = 6
        const val INITIAL_ERROR_BACKOFF_MS = 1_000L
        const val MAX_ERROR_BACKOFF_MS = 16_000L
    }
}
