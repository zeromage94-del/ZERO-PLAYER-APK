package re.muwmix.yuma.utils

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.FrameMetrics
import android.view.Window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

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
    val refreshRateHz: Double = 60.0,
    val timeMs: Long = 0L,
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
            "CPU=%.1f%% (threads=%d) | RAM=%d/%dMB heap (%dMB native, %dMB PSS, sysFree=%d/%dMB) | GPU/FPS=%.1ffps (jank=%d/%d, maxFrame=%.1fms, GLES=%s) | DISPLAY=%.0fHz | BAT=%d%% (%s, %.1f°C%s)",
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
            refreshRateHz,
            batteryPct,
            chargeState,
            batteryTempC,
            powerStr,
        )
    }
}

/** Guarda as últimas [capacity] amostras; a mais antiga sai primeiro. */
internal class PerformanceHistory(private val capacity: Int) {
    private val entries = MutableStateFlow<List<PerformanceSnapshot>>(emptyList())
    val flow: StateFlow<List<PerformanceSnapshot>> = entries.asStateFlow()

    fun add(snapshot: PerformanceSnapshot) {
        entries.value = (entries.value + snapshot).takeLast(capacity)
    }
}

/**
 * Converte a leitura de `BATTERY_PROPERTY_CURRENT_NOW` para mA.
 * O contrato do Android (API 21+) especifica microamperes (µA). Em dispositivos modernos (Android 10+)
 * ou quando o aparelho já reportou valores em µA (> 20.000), divide sempre por 1000 — evitando que
 * correntes baixas de carga lenta (ex.: -14.843 µA = -14,8 mA) sejam interpretadas como -14,8 A (63 W).
 */
internal fun normalizeBatteryCurrentMa(
    rawCurrent: Int,
    sdkInt: Int,
    seenMicroAmps: Boolean,
): Double =
    if (seenMicroAmps || sdkInt >= android.os.Build.VERSION_CODES.Q || kotlin.math.abs(rawCurrent) > 20_000) {
        rawCurrent / 1000.0
    } else {
        rawCurrent.toDouble()
    }

/**
 * Quadro mais longo do que isto conta como jank. O orçamento é um período da tela (8,33 ms a 120 Hz) e a margem de
 * meio período separa a variação normal do vsync de um quadro realmente perdido.
 */
internal fun jankThresholdNs(refreshRateHz: Double): Long =
    (1_000_000_000.0 / (refreshRateHz.takeIf { it >= 1.0 && it.isFinite() } ?: 60.0) * 1.5).toLong()

/** Intervalos entre quadros acumulados desde a última leitura. */
internal class FrameStats {
    data class Window(val frames: Int, val janks: Int, val fps: Double, val maxFrameMs: Double)

    private var refreshRateHz = 60.0
    private var lastFrameNs = 0L
    private var frames = 0
    private var janks = 0
    private var totalNs = 0L
    private var maxNs = 0L

    @Synchronized
    fun setRefreshRate(hz: Double) {
        refreshRateHz = hz
    }

    @Synchronized
    fun refreshRate(): Double = refreshRateHz

    @Synchronized
    fun onFrame(frameTimeNs: Long) {
        val delta = frameTimeNs - lastFrameNs
        if (lastFrameNs > 0L && delta in 1_000_000L..1_000_000_000L) {
            frames++
            totalNs += delta
            if (delta > jankThresholdNs(refreshRateHz)) janks++
            if (delta > maxNs) maxNs = delta
        }
        lastFrameNs = frameTimeNs
    }

    /**
     * Um quadro que o app desenhou de fato (FrameMetrics). Lento é o que levou mais que um vsync para ficar
     * pronto; o intervalo até o quadro anterior só conta para o FPS, pois a tela parada não desenha.
     */
    @Synchronized
    fun onRenderedFrame(
        vsyncNs: Long,
        durationNs: Long,
    ) {
        val delta = vsyncNs - lastFrameNs
        if (lastFrameNs > 0L && delta in 1_000_000L..1_000_000_000L) {
            frames++
            totalNs += delta
            if (durationNs > jankThresholdNs(refreshRateHz)) janks++
            if (durationNs > maxNs) maxNs = durationNs
        }
        lastFrameNs = vsyncNs
    }

    /** Depois de uma pausa, o intervalo até o próximo quadro não é um quadro lento. */
    @Synchronized
    fun pause() {
        lastFrameNs = 0L
    }

    @Synchronized
    fun drain(): Window {
        val fps = if (totalNs > 0L) (frames * 1_000_000_000.0 / totalNs).coerceIn(0.0, 240.0) else 0.0
        return Window(frames, janks, fps, maxNs / 1_000_000.0).also {
            frames = 0
            janks = 0
            totalNs = 0L
            maxNs = 0L
        }
    }
}

/**
 * Coletor leve de telemetria de desempenho (CPU, RAM, GPU/FPS e Bateria).
 * As amostras ficam num histórico próprio ([history]), que o GlobalLog cheio não apaga, e também saem no GlobalLog e
 * no logcat com a tag "PerfTelemetry". A escrita não usa Timber: o R8 remove Timber.i do Release.
 */
object PerformanceTelemetry {
    const val TAG = "PerfTelemetry"
    private const val SAMPLE_INTERVAL_MS = 30_000L
    private const val BACKGROUND_SAMPLE_INTERVAL_MS = 5 * 60_000L
    private const val HISTORY_SIZE = 200

    /** Uma janela menor do que esta daria CPU e FPS sem sentido: vale a amostra anterior. */
    private const val MIN_WINDOW_MS = 500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)
    private var periodicJob: Job? = null

    private val sampleLock = Any()
    private var lastWallMs = 0L
    private var lastCpuMs = 0L
    @Volatile
    private var deviceReportsMicroAmps = false

    private val samples = PerformanceHistory(HISTORY_SIZE)
    val history: StateFlow<List<PerformanceSnapshot>> = samples.flow
    private val _latest = MutableStateFlow<PerformanceSnapshot?>(null)
    val latest: StateFlow<PerformanceSnapshot?> = _latest.asStateFlow()

    // Métricas de frames via FrameMetrics: chegam só quando o app desenha um quadro. O callback do Choreographer
    // de antes se reagendava a cada vsync, acordando o app 120 vezes por segundo com a tela parada e impedindo
    // a tela de baixar a taxa de atualização (bateria). Só rodam com o app em primeiro plano.
    private val frameStats = FrameStats()
    private var startedActivities = 0
    private val frameMetricsHandler by lazy { Handler(Looper.getMainLooper()) }

    private val frameMetricsListener =
        Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            frameStats.onRenderedFrame(
                vsyncNs = metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP),
                durationNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION),
            )
        }

    private val lifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            startedActivities++
            updateRefreshRate(activity)
            runCatching { activity.window.addOnFrameMetricsAvailableListener(frameMetricsListener, frameMetricsHandler) }
        }

        override fun onActivityStopped(activity: Activity) {
            startedActivities = (startedActivities - 1).coerceAtLeast(0)
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(frameMetricsListener) }
            if (startedActivities > 0) return
            frameStats.pause()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is android.content.ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    private fun updateRefreshRate(context: Context) {
        val display =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && context is Activity) {
                context.display
            } else {
                context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            } ?: return
        frameStats.setRefreshRate(display.refreshRate.toDouble())
    }

    /** Chamar em Application.onCreate (Debug) ou sob demanda ao abrir a tela de diagnóstico (Release). */
    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        lastWallMs = SystemClock.elapsedRealtime()
        lastCpuMs = Process.getElapsedCpuTime()

        (appContext as? Application)?.registerActivityLifecycleCallbacks(lifecycleCallbacks)
        // Se iniciado sob demanda com uma Activity já visível, anexa o listener imediatamente.
        findActivity(context)?.let { activity ->
            startedActivities = 1
            updateRefreshRate(activity)
            runCatching { activity.window.addOnFrameMetricsAvailableListener(frameMetricsListener, frameMetricsHandler) }
        }
        appContext.getSystemService(DisplayManager::class.java)?.registerDisplayListener(
            object : DisplayManager.DisplayListener {
                override fun onDisplayChanged(displayId: Int) {
                    if (displayId == Display.DEFAULT_DISPLAY) updateRefreshRate(appContext)
                }

                override fun onDisplayAdded(displayId: Int) = Unit

                override fun onDisplayRemoved(displayId: Int) = Unit
            },
            Handler(Looper.getMainLooper()),
        )

        periodicJob = scope.launch {
            // Primeira amostra rápida 5s após iniciar o app
            delay(5_000L)
            while (isActive) {
                runCatching { sampleNow(appContext) }
                    .onFailure { Log.w(TAG, "Performance sample failed: ${it.javaClass.simpleName}") }
                // Sem tela visível não há FPS a medir: a amostra de 30 s só acordava o processo e alocava.
                delay(if (startedActivities > 0) SAMPLE_INTERVAL_MS else BACKGROUND_SAMPLE_INTERVAL_MS)
            }
        }
    }

    /** [sampleNow] fora da main thread, para a interface. */
    suspend fun measure(
        context: Context,
        record: Boolean = true,
    ): PerformanceSnapshot = withContext(Dispatchers.Default) { sampleNow(context, record) }

    /**
     * Mede agora. Com [record] a amostra entra no histórico e nos logs; sem ele só atualiza [latest] (painel ao vivo).
     * Faz chamadas ao sistema que bloqueiam: não chamar na main thread.
     */
    fun sampleNow(
        context: Context,
        record: Boolean = true,
    ): PerformanceSnapshot =
        synchronized(sampleLock) {
            val previous = _latest.value
            val snapshot =
                if (previous != null && SystemClock.elapsedRealtime() - lastWallMs < MIN_WINDOW_MS) {
                    previous
                } else {
                    collect(context.applicationContext)
                }
            _latest.value = snapshot
            if (record && history.value.lastOrNull() !== snapshot) {
                samples.add(snapshot)
                val line = snapshot.formatLogLine()
                GlobalLog.append(Log.INFO, TAG, line)
                Log.i(TAG, line)
            }
            snapshot
        }

    private fun collect(appContext: Context): PerformanceSnapshot {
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
        val frames = frameStats.drain()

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
        val rawCurrent = runCatching {
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 }
        if (rawCurrent != null && kotlin.math.abs(rawCurrent) > 20_000) {
            deviceReportsMicroAmps = true
        }
        val currentMa: Double? = rawCurrent?.let {
            normalizeBatteryCurrentMa(it, android.os.Build.VERSION.SDK_INT, deviceReportsMicroAmps)
        }
        val powerW: Double? = if (currentMa != null && voltageMv > 0) {
            kotlin.math.abs(currentMa) * (voltageMv / 1000.0) / 1000.0
        } else {
            null
        }

        return PerformanceSnapshot(
            cpuPercent = cpuPct,
            threadCount = threads,
            heapUsedMb = heapUsedMb,
            heapMaxMb = heapMaxMb,
            nativeHeapMb = nativeHeapMb,
            pssMb = pssMb,
            sysAvailMb = sysAvailMb,
            sysTotalMb = sysTotalMb,
            fps = frames.fps,
            jankFrames = frames.janks,
            totalFrames = frames.frames,
            maxFrameMs = frames.maxFrameMs,
            glEsVersion = glEsVersion,
            batteryPct = batteryPct,
            isCharging = isCharging,
            batteryTempC = batteryTempC,
            batteryCurrentMa = currentMa,
            batteryPowerW = powerW,
            refreshRateHz = frameStats.refreshRate(),
            timeMs = System.currentTimeMillis(),
        )
    }
}
