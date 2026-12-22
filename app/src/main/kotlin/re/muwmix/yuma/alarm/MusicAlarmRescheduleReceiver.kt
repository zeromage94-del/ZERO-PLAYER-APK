package re.muwmix.yuma.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Reagenda os despertadores quando o Android os esquece ou o relógio muda. */
@AndroidEntryPoint
class MusicAlarmRescheduleReceiver : BroadcastReceiver() {
    @Inject
    lateinit var musicAlarms: MusicAlarms

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> musicAlarms.scheduleAll()
        }
    }
}
