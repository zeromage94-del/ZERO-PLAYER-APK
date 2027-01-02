/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.widget

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import re.muwmix.yuma.playback.MusicService

class PlayPauseAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        sendWidgetAction(context, ACTION_PLAY_PAUSE)
    }
}

class SkipNextAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        sendWidgetAction(context, ACTION_SKIP_NEXT)
    }
}

class SkipPrevAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        sendWidgetAction(context, ACTION_SKIP_PREV)
    }
}

private const val ACTION_PLAY_PAUSE = "re.muwmix.yuma.WIDGET_PLAY_PAUSE"
private const val ACTION_SKIP_NEXT = "re.muwmix.yuma.WIDGET_SKIP_NEXT"
private const val ACTION_SKIP_PREV = "re.muwmix.yuma.WIDGET_SKIP_PREV"
private const val TAG = "MusicWidgetActions"

internal fun sendPlayPause(context: Context) = sendWidgetAction(context, ACTION_PLAY_PAUSE)

private fun sendWidgetAction(
    context: Context,
    action: String,
) {
    val intent = Intent(action).setClass(context, MusicService::class.java)
    // Com o app fechado, startService a partir do widget é bloqueado (BackgroundServiceStartNotAllowedException)
    // e o botão não faz nada. O toque no widget libera iniciar o serviço em primeiro plano, e o
    // MusicService chama startForeground logo no onStartCommand.
    runCatching {
        ContextCompat.startForegroundService(context, intent)
    }.onFailure { error ->
        Log.e(TAG, "Failed to send widget action: $action", error)
    }
}
