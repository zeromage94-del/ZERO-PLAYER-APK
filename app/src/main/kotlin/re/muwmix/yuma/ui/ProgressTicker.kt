package re.muwmix.yuma.ui

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ProgressTicker(
    private val coroutineScope: CoroutineScope,
    private val audioPlayerProvider: () -> Player?,
    private val updatePlaybackProgress: (Long) -> Unit,
    private val updateDuration: (Long) -> Unit,
    private val onLyricsProgressUpdate: (Long) -> Unit,
) {
    var isUserSeeking: Boolean = false

    var tickerJob: Job? = null
        private set

    /** Fora da tela ninguém vê a posição, e quem precisa dela lê o próprio player. */
    private val isScreenVisible = MutableStateFlow(true)

    fun onScreenVisible(isVisible: Boolean) {
        isScreenVisible.value = isVisible
    }

    fun manageTicker(isPlaying: Boolean) {
        tickerJob?.cancel()
        if (isPlaying) {
            tickerJob = coroutineScope.launch {
                while (isActive) {
                    isScreenVisible.first { it }
                    syncPosition()
                    delay(250)
                }
            }
        }
    }

    /** Reads the player once. Paused, nothing else tells the screen that the position jumped. */
    fun syncPosition() {
        val player = audioPlayerProvider()
        if (player != null && !isUserSeeking) {
            val position = player.currentPosition
            updatePlaybackProgress(position)
            val duration = player.duration
            val validDuration = if (duration > 0L && duration != C.TIME_UNSET) duration else null
            if (validDuration != null) {
                updateDuration(validDuration)
            }
            onLyricsProgressUpdate(position)
        }
    }

    fun onPlaybackProgress(currentTimeSec: Int, durationSec: Int) {
        if (!isUserSeeking) {
            val progressMs = currentTimeSec * 1000L
            val durationMs = durationSec * 1000L
            updatePlaybackProgress(progressMs)
            updateDuration(durationMs)
            onLyricsProgressUpdate(progressMs)
        }
    }

    fun onSeekStarted() {
        isUserSeeking = true
    }

    fun onSeekFinished() {
        isUserSeeking = false
    }
}
