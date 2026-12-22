package re.muwmix.yuma.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.MainActivity
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.HideYtmLikedSongsKey
import re.muwmix.yuma.constants.LikeSource
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.MusicService
import re.muwmix.yuma.playback.audio.setAlarmAudio
import re.muwmix.yuma.playback.crossfade.isTrackFullyCached
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.playback.queues.Queue
import timber.log.Timber

/**
 * Toca o despertador pelo player do app, com som do tipo alarme: segue o volume de alarme e é o único som
 * que o Android 17 deixa um app fechado começar sozinho. Se a música não sair, toca o alarme do aparelho.
 */
internal class MusicAlarmPlayer(
    private val service: MusicService,
) : Player.Listener {
    private var job: Job? = null
    private var queue: Queue? = null
    private var ringtone: MediaPlayer? = null
    private var isActive = false
    private var wasHeard = false

    fun start(alarm: MusicAlarm) {
        finish()
        isActive = true
        // Entre o despertar do aparelho e a primeira nota ninguém mais segura a CPU acordada.
        service.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZeroPlayer:MusicAlarm")
            ?.acquire(START_TIMEOUT_MS * 2)
        service.setAlarmAudio(true)
        service.player.addListener(this)
        notificationManager()?.notify(NOTIFICATION_ID, buildNotification(alarm))
        job = service.scope.launch {
            val isPlaying = withTimeoutOrNull(START_TIMEOUT_MS) {
                playMusic(alarm)
                while (!isMusicAudible()) delay(POLL_MS)
                true
            }
            if (isPlaying != true) ring()
        }
    }

    /** Botão "Parar" do aviso. */
    fun stop() {
        if (!isActive) return
        service.player.pause()
        finish()
    }

    /** Outra fila foi pedida pelo usuário: o que tocar daqui em diante é música comum. */
    fun onQueueRequested(requested: Queue) {
        if (isActive && requested !== queue) finish()
    }

    private suspend fun playMusic(alarm: MusicAlarm) {
        val songs = try {
            withContext(Dispatchers.IO) { songsFor(alarm) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("MusicAlarm").w(e, "Could not load the alarm songs")
            emptyList()
        }
        if (songs.isEmpty()) return
        // A fila salva, ao voltar, entraria por cima da do despertador.
        service.queueRestoreCompleted.first { it }
        val items = (if (alarm.shuffle) songs.shuffled() else songs).map { it.toMediaItem() }
        val title = alarm.sourceName.ifBlank { service.getString(R.string.alarm_title) }
        service.playQueue(ListQueue(title = title, items = items).also { queue = it })
    }

    private suspend fun songsFor(alarm: MusicAlarm): List<Song> {
        val database = service.database
        val songs = when (alarm.sourceId) {
            MusicAlarm.SOURCE_LIKED -> {
                val hideYtm = service.dataStore.data.first()[HideYtmLikedSongsKey] ?: false
                database.likedSongsByCreateDateAsc(if (hideYtm) LikeSource.SPOTIFY else LikeSource.YTM).first().asReversed()
            }

            MusicAlarm.SOURCE_DOWNLOADED -> database.downloadedSongs().first()
            else -> database.playlistSongs(alarm.sourceId).first().map { it.song }
        }
        if (service.isNetworkConnected.value) return songs
        return songs.filter { service.isTrackFullyCached(it.id) }
    }

    private fun isMusicAudible(): Boolean = service.player.isPlaying && service.playerVolume.value > 0f

    private fun ring() {
        Timber.tag("MusicAlarm").w("No music after %d ms; ringing the device alarm", START_TIMEOUT_MS)
        service.player.pause()
        val tone = RingtoneManager.getActualDefaultRingtoneUri(service, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: return
        ringtone = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                setWakeMode(service.applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(service, tone)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { Timber.tag("MusicAlarm").e(it, "The device alarm failed") }.getOrNull()
        job = service.scope.launch {
            delay(RING_LIMIT_MS)
            finish()
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) return
        wasHeard = true
        stopRingtone()
    }

    override fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        if (!playWhenReady && wasHeard && !service.isCrossfading) finish()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && wasHeard) finish()
    }

    fun finish() {
        if (!isActive) return
        isActive = false
        wasHeard = false
        queue = null
        job?.cancel()
        job = null
        stopRingtone()
        service.player.removeListener(this)
        service.setAlarmAudio(false)
        notificationManager()?.cancel(NOTIFICATION_ID)
    }

    private fun stopRingtone() {
        ringtone?.release()
        ringtone = null
    }

    private fun notificationManager() = service.getSystemService(NotificationManager::class.java)

    private fun buildNotification(alarm: MusicAlarm): Notification {
        notificationManager()?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, service.getString(R.string.alarm_title), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
            },
        )
        val stop = PendingIntent.getForegroundService(
            service,
            NOTIFICATION_ID,
            Intent(service, MusicService::class.java).setAction(MusicAlarms.ACTION_ALARM_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openApp = PendingIntent.getActivity(
            service,
            0,
            Intent(service, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(service as Context, CHANNEL_ID)
            .setSmallIcon(R.drawable.small_icon)
            .setContentTitle(service.getString(R.string.alarm_title))
            .setContentText("%02d:%02d".format(alarm.hour, alarm.minute))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(openApp)
            .setDeleteIntent(stop)
            .addAction(0, service.getString(R.string.alarm_stop), stop)
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "music_alarm"
        const val NOTIFICATION_ID = 889
        const val START_TIMEOUT_MS = 30_000L
        const val POLL_MS = 250L
        const val RING_LIMIT_MS = 10 * 60_000L
    }
}
