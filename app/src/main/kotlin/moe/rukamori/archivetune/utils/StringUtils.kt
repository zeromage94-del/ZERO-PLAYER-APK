/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import moe.rukamori.archivetune.R
import java.math.BigInteger
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val EPOCH_DATE_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

internal fun formatEpochMillis(
    epochMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String = EPOCH_DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(epochMillis).atZone(zoneId))

fun makeTimeString(duration: Long?): String =
    formatTimeString(duration) { day, hour, minute, sec ->
        when {
            day > 0 -> "%dd %dh %dm %ds".format(day, hour, minute, sec)
            hour > 0 -> "%dh %dm %ds".format(hour, minute, sec)
            minute > 0 -> "%d:%02d".format(minute, sec)
            else -> "%d:%02d".format(0, sec)
        }
    }

fun makeTimeString(
    duration: Long?,
    context: Context,
): String =
    formatTimeString(duration) { day, hour, minute, sec ->
        when {
            day > 0 -> context.getString(R.string.duration_days_hours_minutes_seconds, day, hour, minute, sec)
            hour > 0 -> context.getString(R.string.duration_hours_minutes_seconds, hour, minute, sec)
            minute > 0 -> "%d:%02d".format(minute, sec)
            else -> "%d:%02d".format(0, sec)
        }
    }

private inline fun formatTimeString(
    duration: Long?,
    formatDuration: (day: Long, hour: Long, minute: Long, sec: Long) -> String,
): String {
    if (duration == null || duration < 0) return ""

    // Heuristic: if the value looks like an epoch millis (greater than ~1e12),
    // format as a human-readable date/time rather than a duration.
    // (1_000_000_000_000L ~= 2001-09-09 UTC)
    if (duration > 1_000_000_000_000L) {
        return formatEpochMillis(duration)
    }

    var sec = duration / 1000
    val day = sec / 86400
    sec %= 86400
    val hour = sec / 3600
    sec %= 3600
    val minute = sec / 60
    sec %= 60

    return formatDuration(day, hour, minute, sec)
}

fun md5(str: String): String {
    val md = MessageDigest.getInstance("MD5")
    return BigInteger(1, md.digest(str.toByteArray())).toString(16).padStart(32, '0')
}

fun joinByBullet(vararg str: String?) =
    str
        .filterNot {
            it.isNullOrEmpty()
        }.joinToString(separator = " • ")
