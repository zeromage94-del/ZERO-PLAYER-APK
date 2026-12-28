package re.muwmix.yuma.playback.session

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import androidx.core.content.ContextCompat
import androidx.media3.common.Player

/**
 * Com a tela apagada, segurar o volume troca de música (mais = próxima, menos = anterior); um toque curto continua
 * mudando o volume. Só existe enquanto a opção está ligada.
 *
 * O Android entrega as teclas de volume a uma sessão de reprodução "remota" quando a tela está apagada, e é isso que
 * esta segunda sessão faz. Ela também passaria a ser a sessão vista pelo carro e pelo fone sem fio, então fica
 * desligada quando a música sai por Bluetooth.
 *
 * Adaptado do Echo Music (GPL-3.0), https://github.com/EchoMusicApp/Echo-Music
 */
internal class ScreenOffVolumeKeys(
    private val context: Context,
    private val player: Player,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var active = false
    private val press =
        VolumeKeyPress(
            schedule = { delayMs, action -> handler.postDelayed(action, delayMs) },
            cancel = handler::removeCallbacks,
            onHold = ::skip,
            onTap = { direction -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI) },
        )

    private val volume =
        object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
            override fun onAdjustVolume(direction: Int) {
                if (!active) return
                if (fromPhoneKeys()) {
                    press.onDirection(direction)
                } else if (direction != 0) {
                    // Outro app ou acessório pediu só volume: não há tecla para segurar.
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
                }
            }
        }

    private val session =
        MediaSession(context, "ZeroScreenOffVolume").apply {
            // Enquanto ativa, esta sessão também recebe os botões do fone com fio: tudo vai para o player.
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() = player.play()

                    override fun onPause() = player.pause()

                    override fun onStop() = player.pause()

                    override fun onSkipToNext() = player.seekToNext()

                    override fun onSkipToPrevious() = player.seekToPrevious()

                    override fun onFastForward() = player.seekForward()

                    override fun onRewind() = player.seekBack()

                    override fun onPlayFromSearch(query: String?, extras: android.os.Bundle?) = Unit
                },
                handler,
            )
        }

    private val screen =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = update()
        }

    private val outputs =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = update()

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = update()
        }

    private val playback =
        object : Player.Listener {
            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) update()
            }
        }

    init {
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        ContextCompat.registerReceiver(context, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        audio.registerAudioDeviceCallback(outputs, handler)
        player.addListener(playback)
        update()
    }

    private fun update() {
        val playing = player.playWhenReady && player.playbackState in listOf(Player.STATE_BUFFERING, Player.STATE_READY)
        val take = playing && !power.isInteractive && audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.type in WIRELESS_MUSIC }
        if (take == active) return
        active = take
        if (take) {
            session.setPlaybackToRemote(volume)
            session.setPlaybackState(state(PlaybackState.STATE_PLAYING))
        } else {
            press.reset()
            session.setPlaybackToLocal(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            session.setPlaybackState(state(PlaybackState.STATE_NONE))
        }
        session.isActive = take
    }

    private fun skip(direction: Int) {
        if (direction == AudioManager.ADJUST_RAISE) {
            player.seekToNext()
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            player.seekTo(0)
        }
        // A sessão principal acabou de mudar e passou à frente: esta volta a ser a que recebe o volume.
        handler.postDelayed({
            if (active) {
                session.setPlaybackState(state(PlaybackState.STATE_BUFFERING))
                session.setPlaybackState(state(PlaybackState.STATE_PLAYING))
            }
        }, PRIORITY_DELAY_MS)
    }

    private fun fromPhoneKeys(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) return true
        return runCatching { session.currentControllerInfo.let { isPhoneKeys(it.uid, it.packageName) } }.getOrDefault(true)
    }

    private fun state(value: Int): PlaybackState =
        PlaybackState
            .Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_STOP,
            ).setState(value, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .build()

    fun release() {
        player.removeListener(playback)
        audio.unregisterAudioDeviceCallback(outputs)
        context.unregisterReceiver(screen)
        active = false
        press.reset()
        handler.removeCallbacksAndMessages(null)
        session.release()
    }

    private companion object {
        const val PRIORITY_DELAY_MS = 300L

        /** Sem os de voz (SCO): um relógio conectado aparece como um deles e a música não sai por ele. */
        val WIRELESS_MUSIC: Set<Int> =
            buildSet {
                add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    add(AudioDeviceInfo.TYPE_HEARING_AID)
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                    add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    add(AudioDeviceInfo.TYPE_BLE_BROADCAST)
                }
            }
    }
}

/** Com a tela bloqueada ou o relógio na tela apagada, quem repassa a tecla é a interface do Android, e não o sistema. */
internal fun isPhoneKeys(
    uid: Int,
    packageName: String,
) = uid == Process.SYSTEM_UID || packageName == "com.android.systemui"

/** Separa segurar de tocar: o Android só diz a direção, repetida enquanto a tecla está presa, e zero ao soltar. */
internal class VolumeKeyPress(
    private val schedule: (delayMs: Long, action: Runnable) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val onHold: (direction: Int) -> Unit,
    private val onTap: (direction: Int) -> Unit,
) {
    private var pressed = 0
    private var held = false
    private val hold =
        Runnable {
            held = true
            onHold(pressed)
        }

    /** O aviso de que a tecla foi solta pode se perder: sem isto, as próximas seriam ignoradas para sempre. */
    private val forget = Runnable { reset() }

    fun onDirection(direction: Int) {
        if (direction == 0) {
            val tapped = pressed.takeIf { it != 0 && !held }
            reset()
            tapped?.let(onTap)
            return
        }
        cancel(forget)
        schedule(FORGET_MS, forget)
        if (pressed != 0) return
        pressed = direction
        schedule(HOLD_MS, hold)
    }

    fun reset() {
        cancel(hold)
        cancel(forget)
        pressed = 0
        held = false
    }

    companion object {
        const val HOLD_MS = 500L
        const val FORGET_MS = 5_000L
    }
}
