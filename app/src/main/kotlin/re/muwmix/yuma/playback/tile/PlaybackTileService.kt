/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.tile

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.widget.sendPlayPause

/** O que o botão das configurações rápidas mostra. O serviço de música escreve aqui. */
internal data class PlaybackTileState(
    val title: String? = null,
    val isPlaying: Boolean = false,
) {
    companion object {
        val current = MutableStateFlow(PlaybackTileState())
    }
}

/** Botão das configurações rápidas do Android: toca e pausa, como o widget, mesmo com o app fechado. */
class PlaybackTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening: Job? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = scope.launch { PlaybackTileState.current.collect(::show) }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
    }

    override fun onClick() = sendPlayPause(this)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(state: PlaybackTileState) {
        val tile = qsTile ?: return
        tile.state = if (state.isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(this, if (state.isPlaying) R.drawable.pause else R.drawable.play)
        tile.label = getString(R.string.app_name)
        val action = getString(if (state.isPlaying) R.string.pause else R.string.play)
        tile.contentDescription = listOfNotNull(action, state.title).joinToString(", ")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = state.title ?: action
        tile.updateTile()
    }
}
