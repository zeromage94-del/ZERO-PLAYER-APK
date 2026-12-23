package re.muwmix.yuma.car

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import timber.log.Timber
import java.util.Locale

/**
 * Escuta contínua opcional por palavra de ativação (ex.: "Sentra, tocar ...") enquanto a tela do
 * Modo Carro está aberta. Só é ativada quando o usuário liga o modo Mãos Livres e concede RECORD_AUDIO.
 */
class CarVoiceWakeListener(
    private val context: Context,
    private val wakeWordProvider: () -> String,
    private val onStateChange: (listening: Boolean, partialText: String?) -> Unit,
    private val onCommandDetected: (rawText: String, command: CarVoiceCommand) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var consecutiveErrors = 0

    private val restartRunnable = Runnable {
        if (running) startListeningCycle()
    }

    fun start(): Boolean {
        if (running) return true
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Timber.tag(TAG).w("SpeechRecognizer indisponível neste aparelho")
            return false
        }
        running = true
        consecutiveErrors = 0
        mainHandler.post { startListeningCycle() }
        return true
    }

    fun stop() {
        running = false
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
            onStateChange(false, null)
        }
    }

    private fun startListeningCycle() {
        if (!running) return
        runCatching { recognizer?.destroy() }
        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull() ?: run {
            running = false
            onStateChange(false, null)
            return
        }
        recognizer = sr
        sr.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    consecutiveErrors = 0
                    onStateChange(true, null)
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!running) return
                    val partial =
                        partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull { it.isNotBlank() }
                            ?: return
                    val wake = wakeWordProvider()
                    if (CarVoiceCommandParser.normalize(partial).contains(CarVoiceCommandParser.normalize(wake))) {
                        onStateChange(true, partial)
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (!running) return
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val wake = wakeWordProvider()
                    for (candidate in matches) {
                        val parsed = CarVoiceCommandParser.parse(candidate, wakeWord = wake, requireWakeWord = true)
                        if (parsed != null) {
                            onCommandDetected(candidate, parsed)
                            break
                        }
                    }
                    scheduleRestart(delayMs = 500L)
                }

                override fun onError(error: Int) {
                    if (!running) return
                    val delayMs =
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            -> {
                                consecutiveErrors = 0
                                400L
                            }
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                stop()
                                return
                            }
                            else -> {
                                consecutiveErrors++
                                (1_000L * consecutiveErrors).coerceAtMost(6_000L)
                            }
                        }
                    scheduleRestart(delayMs)
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            },
        )

        val intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
        runCatching { sr.startListening(intent) }
            .onFailure {
                Timber.tag(TAG).w(it, "Falha ao iniciar SpeechRecognizer")
                scheduleRestart(2_000L)
            }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (running) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private companion object {
        const val TAG = "CarVoiceWake"
    }
}
