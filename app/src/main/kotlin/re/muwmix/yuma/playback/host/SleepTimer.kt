package re.muwmix.yuma.playback.host

import re.muwmix.yuma.playback.MusicService

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AdvancedSleepTimer(
    private val scope: CoroutineScope,
    private val player: Player,
    private val fadeEnabled: () -> Boolean = { false },
    /** Recebe de 1 (volume normal) a 0 (mudo). */
    private val onFade: (Float) -> Unit = {},
) : Player.Listener {

    private var timerJob: Job? = null
    private var fading = false

    private val _remainingSeconds = MutableStateFlow(0L)
    val remainingSeconds = _remainingSeconds.asStateFlow()

    private val _pauseWhenSongEnd = MutableStateFlow(false)
    val pauseWhenSongEnd = _pauseWhenSongEnd.asStateFlow()

    fun start(minutes: Int) {
        stop()
        if (minutes == -1) {
            _pauseWhenSongEnd.value = true
            player.addListener(this)
        } else {
            _remainingSeconds.value = minutes * 60L
            timerJob = scope.launch {
                while (_remainingSeconds.value > 0) {
                    if (_remainingSeconds.value <= FADE_SECONDS && fadeEnabled()) {
                        fadeThroughSecond(_remainingSeconds.value)
                    } else {
                        endFade()
                        delay(1000)
                    }
                    _remainingSeconds.value -= 1
                }
                player.pause()
                // O áudio já na saída ainda escoa depois da pausa: devolver o volume na hora daria um estalo.
                if (fading) delay(VOLUME_RESTORE_DELAY_MS)
                stop()
            }
        }
    }

    private suspend fun fadeThroughSecond(remainingSeconds: Long) {
        fading = true
        repeat(FADE_STEPS_PER_SECOND) { step ->
            onFade(sleepFadeGain(remainingSeconds * 1000L - step * FADE_STEP_MS))
            delay(FADE_STEP_MS)
        }
    }

    private fun endFade() {
        if (!fading) return
        fading = false
        onFade(1f)
    }

    fun stop() {
        timerJob?.cancel()
        timerJob = null
        endFade()
        _remainingSeconds.value = 0L
        _pauseWhenSongEnd.value = false
        player.removeListener(this)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (_pauseWhenSongEnd.value) {
            player.pause()
            stop()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && _pauseWhenSongEnd.value) {
            player.pause()
            stop()
        }
    }

    private companion object {
        const val FADE_STEPS_PER_SECOND = 10
        const val FADE_STEP_MS = 100L
        const val VOLUME_RESTORE_DELAY_MS = 500L
    }
}

internal const val FADE_SECONDS = 30L

/** Ganho nos últimos [FADE_SECONDS]; o quadrado deixa a descida regular para o ouvido. */
internal fun sleepFadeGain(remainingMs: Long): Float {
    val linear = (remainingMs / (FADE_SECONDS * 1000f)).coerceIn(0f, 1f)
    return linear * linear
}
