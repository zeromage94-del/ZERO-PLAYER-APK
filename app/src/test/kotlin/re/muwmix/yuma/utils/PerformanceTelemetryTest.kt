package re.muwmix.yuma.utils

import android.util.Log
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PerformanceTelemetryTest {
    private fun snapshot(timeMs: Long) =
        PerformanceSnapshot(
            cpuPercent = timeMs.toDouble() % 100,
            threadCount = 1,
            heapUsedMb = 1,
            heapMaxMb = 1,
            nativeHeapMb = 1,
            pssMb = 1,
            sysAvailMb = 1,
            sysTotalMb = 1,
            fps = 120.0,
            jankFrames = 0,
            totalFrames = 1,
            maxFrameMs = 8.3,
            glEsVersion = "3.2",
            batteryPct = 50,
            isCharging = false,
            batteryTempC = 30.0,
            batteryCurrentMa = null,
            batteryPowerW = null,
            refreshRateHz = 120.0,
            timeMs = timeMs,
        )

    @Test
    fun `history keeps only the newest samples`() {
        val history = PerformanceHistory(capacity = 3)
        (1L..5L).forEach { history.add(snapshot(it)) }
        assertEquals(listOf(3L, 4L, 5L), history.flow.value.map { it.timeMs })
    }

    @Test
    fun `jank threshold follows the display rate`() {
        assertEquals(12.5, jankThresholdNs(120.0) / 1e6, 0.01)
        assertEquals(25.0, jankThresholdNs(60.0) / 1e6, 0.01)
        assertEquals(jankThresholdNs(60.0), jankThresholdNs(0.0))
    }

    @Test
    fun `the same frame time is slow at 120Hz and normal at 60Hz`() {
        fun janksAt(hz: Double) =
            FrameStats().run {
                setRefreshRate(hz)
                (1L..11L).forEach { onFrame(it * 16_666_667L) }
                drain()
            }
        assertEquals(10, janksAt(120.0).janks)
        assertEquals(0, janksAt(60.0).janks)
        assertEquals(60.0, janksAt(60.0).fps, 0.1)
    }

    @Test
    fun `time spent in background is not a slow frame`() {
        val stats = FrameStats()
        stats.onFrame(1_000_000_000L)
        stats.onFrame(1_016_000_000L)
        stats.pause()
        stats.onFrame(1_900_000_000L)
        stats.onFrame(1_916_000_000L)
        val window = stats.drain()
        assertEquals(2, window.frames)
        assertEquals(0, window.janks)
        assertEquals(16.0, window.maxFrameMs, 0.01)
        assertEquals(0, stats.drain().frames)
    }

    @Test
    fun `logcat lines parse in time and threadtime formats`() {
        val lines =
            listOf(
                "12-11 10:20:30.456 I/PerfTelemetry( 1234): CPU=1.0% | RAM=2",
                "12-11 10:20:30.456  1234  5678 I PerfTelemetry: CPU=1.0% | RAM=2",
                "12-11 10:20:30.456 10234  1234  5678 I PerfTelemetry : CPU=1.0% | RAM=2",
                "2026-12-11 10:20:30.456789 -0300  1234  5678 I PerfTelemetry: CPU=1.0% | RAM=2",
            )
        val parsed = lines.map { requireNotNull(LogcatLineParser.parse(it, 2026)) { it } }
        assertEquals(1, parsed.toSet().size)
        val entry = parsed.first()
        assertEquals("PerfTelemetry", entry.tag)
        assertEquals("CPU=1.0% | RAM=2", entry.message)
        assertEquals(Log.INFO, entry.level)
        val calendar = Calendar.getInstance().apply { timeInMillis = entry.time }
        assertEquals(2026, calendar.get(Calendar.YEAR))
        assertEquals(456, calendar.get(Calendar.MILLISECOND))
    }

    @Test
    fun `logcat headers are ignored and fatal lines count as errors`() {
        assertNull(LogcatLineParser.parse("--------- beginning of main", 2026))
        assertEquals(Log.ERROR, LogcatLineParser.parse("12-11 10:20:30.456  1  2 F libc: Fatal signal 11", 2026)?.level)
        assertEquals("", LogcatLineParser.parse("12-11 10:20:30.456  1  2 W Tag: ", 2026)?.message)
    }

    @Test
    fun `battery current in microamps below 20mA is not misread as amps`() {
        assertEquals(-14.843, normalizeBatteryCurrentMa(-14843, sdkInt = 35, seenMicroAmps = false), 0.001)
        assertEquals(12.5, normalizeBatteryCurrentMa(12500, sdkInt = 35, seenMicroAmps = false), 0.001)
        assertEquals(-7.812, normalizeBatteryCurrentMa(-7812, sdkInt = 28, seenMicroAmps = true), 0.001)
        assertEquals(806.0, normalizeBatteryCurrentMa(806_000, sdkInt = 35, seenMicroAmps = false), 0.001)
        assertEquals(450.0, normalizeBatteryCurrentMa(450, sdkInt = 28, seenMicroAmps = false), 0.001)
    }

    @Test
    fun `performance lines survive a full log and appear once`() {
        val sample = snapshot(5_000L)
        val duplicate = LogEntry(5_001L, Log.INFO, PerformanceTelemetry.TAG, sample.formatLogLine())
        val other = LogEntry(6_000L, Log.INFO, "Other", "hello")
        val merged = mergeLogEntries(listOf(other, duplicate), listOf(duplicate.copy(time = 5_200L)), listOf(sample))
        assertEquals(listOf(5_000L, 6_000L), merged.map { it.time })
        assertTrue(mergeLogEntries(listOf(other), emptyList(), listOf(sample), sinceMs = 7_000L).isEmpty())
    }

    @Test
    fun `framework noise filter strips repetitive frame-rate chatter but preserves warnings and app logs`() {
        val frameRateInfo = LogEntry(1L, Log.INFO, "View", "setRequestedFrameRate frameRate=-3.0, this=android.view.View")
        val vriTouchHint = LogEntry(2L, Log.INFO, "VRI[MainActivity]@2c20b4", "call setFrameRateCategory for touch hint")
        val bufferPool = LogEntry(3L, Log.DEBUG, "AidlBufferPool", "bufferpool2 recycle/alloc")
        val warningSameTag = LogEntry(4L, Log.WARN, "View", "setRequestedFrameRate failed")
        val downloadLog = LogEntry(5L, Log.INFO, "CommunityLossless", "resolved FLAC 24-bit in 210ms")

        assertTrue(LogcatLineParser.isFrameworkNoise(frameRateInfo))
        assertTrue(LogcatLineParser.isFrameworkNoise(vriTouchHint))
        assertTrue(LogcatLineParser.isFrameworkNoise(bufferPool))
        assertEquals(false, LogcatLineParser.isFrameworkNoise(warningSameTag))
        assertEquals(false, LogcatLineParser.isFrameworkNoise(downloadLog))
    }
}
