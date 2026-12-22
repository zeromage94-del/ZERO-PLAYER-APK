package re.muwmix.yuma.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import re.muwmix.yuma.MainActivity
import re.muwmix.yuma.playback.MusicService
import timber.log.Timber
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Guarda os despertadores e os agenda no Android.
 *
 * Baseado em MusicAlarmStore e MusicAlarmScheduler, do MuSicX (GPL-3.0, https://github.com/ufoptg/MuSicX).
 */
@Singleton
class MusicAlarms @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("music_alarms", Context.MODE_PRIVATE)
    private val _alarms = MutableStateFlow(read())
    val alarms: StateFlow<List<MusicAlarm>> = _alarms.asStateFlow()

    fun find(id: String): MusicAlarm? = _alarms.value.firstOrNull { it.id == id }

    @Synchronized
    fun save(alarm: MusicAlarm) {
        write(_alarms.value.filterNot { it.id == alarm.id } + alarm)
        schedule(alarm)
    }

    @Synchronized
    fun delete(id: String) {
        val alarm = find(id) ?: return
        write(_alarms.value - alarm)
        cancel(alarm)
    }

    /** O despertador [id] acabou de tocar: agenda o próximo dia ou desliga o que era para uma vez só. */
    fun onFired(id: String) {
        val alarm = find(id) ?: return
        save(if (alarm.days.isEmpty()) alarm.copy(enabled = false) else alarm)
    }

    /** O Android esquece os alarmes ao reiniciar, ao atualizar o app e ao forçar a parada. */
    fun scheduleAll() = _alarms.value.forEach(::schedule)

    private fun schedule(alarm: MusicAlarm) {
        if (!alarm.enabled) {
            cancel(alarm)
            return
        }
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAtMs = alarm.nextTrigger(ZonedDateTime.now()).toInstant().toEpochMilli()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
            val openApp = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, openApp), alarmIntent(alarm))
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, alarmIntent(alarm))
        }
    }

    private fun cancel(alarm: MusicAlarm) {
        context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(alarm))
    }

    private fun alarmIntent(alarm: MusicAlarm): PendingIntent =
        PendingIntent.getForegroundService(
            context,
            alarm.id.hashCode(),
            Intent(context, MusicService::class.java).setAction(ACTION_ALARM).putExtra(EXTRA_ALARM_ID, alarm.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun write(alarms: List<MusicAlarm>) {
        val sorted = alarms.sortedWith(compareBy({ it.hour }, { it.minute }))
        prefs.edit { putString(KEY_ALARMS, Json.encodeToString(sorted)) }
        _alarms.value = sorted
    }

    private fun read(): List<MusicAlarm> {
        val raw = prefs.getString(KEY_ALARMS, null) ?: return emptyList()
        return runCatching { Format.decodeFromString<List<MusicAlarm>>(raw) }
            .onFailure { Timber.tag("MusicAlarm").w(it, "Alarms unreadable") }
            .getOrDefault(emptyList())
    }

    companion object {
        const val ACTION_ALARM = "re.muwmix.yuma.MUSIC_ALARM"
        const val ACTION_ALARM_STOP = "re.muwmix.yuma.MUSIC_ALARM_STOP"
        const val EXTRA_ALARM_ID = "alarm_id"
        private const val KEY_ALARMS = "alarms"
        private val Format = Json { ignoreUnknownKeys = true }
    }
}
