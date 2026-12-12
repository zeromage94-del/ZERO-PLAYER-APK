package moe.rukamori.archivetune.utils

import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceTelemetryFormatTest {
    @Test
    fun `formatLogLine includes CPU RAM GPU FPS and battery power metrics`() {
        val snap = PerformanceSnapshot(
            cpuPercent = 7.4,
            threadCount = 42,
            heapUsedMb = 128,
            heapMaxMb = 512,
            nativeHeapMb = 64,
            pssMb = 210,
            sysAvailMb = 4096,
            sysTotalMb = 12288,
            fps = 59.8,
            jankFrames = 1,
            totalFrames = 60,
            maxFrameMs = 19.5,
            glEsVersion = "3.2",
            batteryPct = 82,
            isCharging = false,
            batteryTempC = 32.5,
            batteryCurrentMa = -350.0,
            batteryPowerW = 1.40,
        )
        val line = snap.formatLogLine()
        assertTrue(line.contains("CPU=7.4% (threads=42)"))
        assertTrue(line.contains("RAM=128/512MB heap (64MB native, 210MB PSS, sysFree=4096/12288MB)"))
        assertTrue(line.contains("GPU/FPS=59.8fps (jank=1/60, maxFrame=19.5ms, GLES=3.2)"))
        assertTrue(line.contains("DISPLAY=60Hz"))
        assertTrue(line.contains("BAT=82% (discharging, 32.5°C, -350mA / 1.40W)"))
    }
}
