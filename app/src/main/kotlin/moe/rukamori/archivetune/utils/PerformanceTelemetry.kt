package moe.rukamori.archivetune.utils

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class PerformanceSnapshot(
    val cpuPercent: Double,
    val threadCount: Int,
    val heapUsedMb: Long,
    val heapMaxMb: Long,
    val nativeHeapMb: Long,
    val pssMb: Long,
    val sysAvailMb: Long,
    val sysTotalMb: Long,
    val fps: Double,
    val jankFrames: Int,
    val totalFrames: Int,
    val maxFrameMs: Double,
    val glEsVersion: String,
    val batteryPct: Int,
    val isCharging: Boolean,
    val batteryTempC: Double,
    val batteryCurrentMa: Double?,
    val batteryPowerW: Double?,
) {
    fun formatLogLine(): String {
        val powerStr = if (batteryCurrentMa != null && batteryPowerW != null) {
            String.format(Locale.US, ", %.0fmA / %.2fW", batteryCurrentMa, batteryPowerW)
        } else if (batteryCurrentMa != null) {
            String.format(Locale.US, ", %.0fmA", batteryCurrentMa)
        } else {
            ""
        }
        val chargeState = if (isCharging) "charging" else "discharging"
        return String.format(
            Locale.US,
            "CPU=%.1f%% (threads=%d) | RAM=%d/%dMB heap (%dMB native, %dMB PSS, sysFree=%d/%dMB) | GPU/FPS=%.1ffps (jank=%d/%d, maxFrame=%.1fms, GLES=%s) | BAT=%d%% (%s, %.1f°C%s)",
            cpuPercent,
            threadCount,
            heapUsedMb,
            heapMaxMb,
            nativeHeapMb,
            pssMb,
            sysAvailMb,
            sysTotalMb,
            fps,
            jankFrames,
            totalFrames,
            maxFrameMs,
            glEsVersion,
            batteryPct,
            chargeState,
            batteryTempC,
            powerStr,
        )
    }
}

/**
 * Coletor leve de telemetria de desempenho (CPU, RAM, GPU/FPS e Bateria).
 * Emite logs periódicos no Timber/GlobalLog com tag "PerfTelemetry" para diagnóstico real.
 */
object PerformanceTelemetry {
    const val TAG = "PerfTelemetry"
    private const val SAMPLE_INTERVAL_MS = 30_000L
    private const val JANK_THRESHOLD_NS = 16_666_667L // > 16.6ms (60fps)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private var periodicJob: Job? = null

    private var lastWallMs = 0L
    private var lastCpuMs = 0L

    // Métricas leves de frames via Choreographer (GPU/render)
    private val frameCount = AtomicInteger(0)
    private val jankCount = AtomicInteger(0)
    private val totalFrameNs = AtomicLong(0L)
    private val maxFrameNs = AtomicLong(0L)
    private var lastFrameNanos = 0L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!started.get()) return
            if (lastFrameNanos > 0L) {
                val delta = frameTimeNanos - lastFrameNanos
                if (delta in 1_000_000L..1_000_000_000L) {
                    frameCount.incrementAndGet()
                    totalFrameNs.addAndGet(delta)
                    if (delta > JANK_THRESHOLD_NS) jankCount.incrementAndGet()
                    var prevMax = maxFrameNs.get()
                    while (delta > prevMax && !maxFrameNs.compareAndSet(prevMax, delta)) {
                        prevMax = maxFrameNs.get()
                    }
                }
            }
            lastFrameNanos = frameTimeNanos
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        lastWallMs = SystemClock.elapsedRealtime()
        lastCpuMs = Process.getElapsedCpuTime()

        Handler(Looper.getMainLooper()).post {
            runCatching { Choreographer.getInstance().postFrameCallback(frameCallback) }
        }

        periodicJob = scope.launch {
            // Primeira amostra rápida 5s após iniciar o app
            delay(5_000L)
            while (isActive) {
                runCatching { sampleNow(appContext) }
                delay(SAMPLE_INTERVAL_MS)
            }
        }
    }

    fun sampleNow(context: Context): PerformanceSnapshot {
        val appContext = context.applicationContext

        // 1. CPU do processo
        val nowWall = SystemClock.elapsedRealtime()
        val nowCpu = Process.getElapsedCpuTime()
        val wallDelta = (nowWall - lastWallMs).coerceAtLeast(1L)
        val cpuDelta = (nowCpu - lastCpuMs).coerceAtLeast(0L)
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cpuPct = ((cpuDelta.toDouble() / wallDelta.toDouble()) * 100.0 / cores).coerceIn(0.0, 100.0)
        lastWallMs = nowWall
        lastCpuMs = nowCpu
        val threads = Thread.activeCount()

        // 2. RAM (JVM Heap, Native Heap, PSS do processo e RAM livre do sistema)
        val rt = Runtime.getRuntime()
        val heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val heapMaxMb = rt.maxMemory() / (1024L * 1024L)
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)

        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val sysAvailMb = memInfo.availMem / (1024L * 1024L)
        val sysTotalMb = memInfo.totalMem / (1024L * 1024L)
        val pssKb = runCatching {
            am?.getProcessMemoryInfo(intArrayOf(Process.myPid()))?.firstOrNull()?.totalPss ?: 0
        }.getOrDefault(0)
        val pssMb = pssKb / 1024L
        val glEsVersion = runCatching {
            am?.deviceConfigurationInfo?.glEsVersion ?: "?"
        }.getOrDefault("?")

        // 3. GPU / Render FPS (amostra acumulada desde a última leitura)
        val frames = frameCount.getAndSet(0)
        val janks = jankCount.getAndSet(0)
        val sumNs = totalFrameNs.getAndSet(0L)
        val maxNs = maxFrameNs.getAndSet(0L)
        val fps = if (frames > 0 && sumNs > 0L) {
            (frames.toDouble() * 1_000_000_000.0 / sumNs.toDouble()).coerceIn(0.0, 240.0)
        } else {
            0.0
        }
        val maxFrameMs = maxNs / 1_000_000.0

        // 4. Bateria (nível, carregamento, temperatura, corrente e potência)
        val batteryIntent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val batteryPct = if (level >= 0) (level * 100 / scale) else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val batteryTempC = tempTenths / 10.0
        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0

        val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val rawCurrentUa = runCatching {
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 }
        // Alguns OEMs reportam em uA, outros em mA
        val currentMa: Double? = rawCurrentUa?.let {
            if (kotlin.math.abs(it) > 20_000) it / 1000.0 else it.toDouble()
        }
        val powerW: Double? = if (currentMa != null && voltageMv > 0) {
            kotlin.math.abs(currentMa) * (voltageMv / 1000.0) / 1000.0
        } else {
            null
        }

        val snapshot = PerformanceSnapshot(
            cpuPercent = cpuPct,
            threadCount = threads,
            heapUsedMb = heapUsedMb,
            heapMaxMb = heapMaxMb,
            nativeHeapMb = nativeHeapMb,
            pssMb = pssMb,
            sysAvailMb = sysAvailMb,
            sysTotalMb = sysTotalMb,
            fps = fps,
            jankFrames = janks,
            totalFrames = frames,
            maxFrameMs = maxFrameMs,
            glEsVersion = glEsVersion,
            batteryPct = batteryPct,
            isCharging = isCharging,
            batteryTempC = batteryTempC,
            batteryCurrentMa = currentMa,
            batteryPowerW = powerW,
        )
        Timber.tag(TAG).i(snapshot.formatLogLine())
        return snapshot
    }
}
