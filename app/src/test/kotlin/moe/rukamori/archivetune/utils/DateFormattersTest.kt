package moe.rukamori.archivetune.utils

import moe.rukamori.archivetune.DebugActivity
import moe.rukamori.archivetune.ui.screens.settings.formatCommitDate
import moe.rukamori.archivetune.ui.screens.settings.formatReleaseDate
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

class DateFormattersTest {
    @Test
    fun `makeTimeString formats durations and epoch timestamps with DateTimeFormatter`() {
        assertEquals("", makeTimeString(null))
        assertEquals("", makeTimeString(-5L))
        assertEquals("0:05", makeTimeString(5_000L))
        assertEquals("3:07", makeTimeString(187_000L))
        assertEquals("1h 2m 3s", makeTimeString(3_723_000L))
        assertEquals("1d 0h 0m 5s", makeTimeString(86_405_000L))

        val utcEpoch = Instant.parse("2026-12-15T22:30:45Z").toEpochMilli()
        assertEquals("2026-12-15 22:30:45", formatEpochMillis(utcEpoch, ZoneOffset.UTC))
        // Make sure makeTimeString invokes the epoch formatter branch for > 1e12 ms
        assertEquals(formatEpochMillis(utcEpoch), makeTimeString(utcEpoch))
    }

    @Test
    fun `formatCommitDate parses ISO-8601 UTC and offsets and falls back safely`() {
        assertEquals(
            "Dec 15",
            formatCommitDate("2026-12-15T18:00:00Z", locale = Locale.US, zoneId = ZoneOffset.UTC),
        )
        assertEquals(
            "Jan 5",
            formatCommitDate("2026-01-05T12:00:00+00:00", locale = Locale.US, zoneId = ZoneOffset.UTC),
        )
        assertEquals(
            "invalid-da",
            formatCommitDate("invalid-date-string", locale = Locale.US, zoneId = ZoneOffset.UTC),
        )
    }

    @Test
    fun `formatReleaseDate formats YYYY-MM-DD with explicit locale and handles blank or invalid inputs`() {
        assertEquals("Dec 15, 2026", formatReleaseDate("2026-12-15T00:00:00Z", locale = Locale.US))
        assertEquals("Jul 4, 2026", formatReleaseDate("2026-07-04", locale = Locale.US))
        assertEquals("", formatReleaseDate("", locale = Locale.US))
        assertEquals("not-a-date", formatReleaseDate("not-a-date", locale = Locale.US))
    }

    @Test
    fun `DebugActivity formatCrashTimestamp produces thread-safe ISO-like timestamp`() {
        val instant = Instant.parse("2026-12-15T09:08:07Z")
        assertEquals("2026-12-15 09:08:07", DebugActivity.formatCrashTimestamp(instant, ZoneOffset.UTC))
    }
}
