package re.muwmix.yuma.car

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock

/**
 * Máquina de estados pura (testável em JVM) para detectar aceno rápido da mão sobre a tela:
 * 1) Canal de proximidade ([onProximitySample]): funciona em qualquer aparelho com sensor IR/ToF,
 *    inclusive no escuro total.
 * 2) Canal de sombra de luz ambiente ([onLightSample]): essencial em celulares sem sensor IR físico
 *    (ex.: Samsung Galaxy S21–S25+, cujo `TYPE_PROXIMITY` virtual só ativa em chamada/orelha),
 *    detectando queda brusca de luminosidade seguida de retorno em até [MAX_WAVE_DURATION_MS].
 */
internal class CarWaveDetector {
    private var nearSinceMs: Long = 0L
    private var shadowSinceMs: Long = 0L
    private var baselineLux: Float = -1f
    private var lastTriggerMs: Long = -COOLDOWN_MS

    fun reset() {
        nearSinceMs = 0L
        shadowSinceMs = 0L
        baselineLux = -1f
    }

    fun onProximitySample(
        distanceCm: Float,
        maxRangeCm: Float,
        nowMs: Long,
    ): Boolean {
        val threshold = if (maxRangeCm > 0f) maxRangeCm.coerceAtMost(NEAR_THRESHOLD_CM) else NEAR_THRESHOLD_CM
        val isNear = distanceCm <= 0.5f || distanceCm < threshold
        if (isNear) {
            if (nearSinceMs == 0L) nearSinceMs = nowMs
            return false
        }
        if (nearSinceMs > 0L) {
            val heldMs = nowMs - nearSinceMs
            nearSinceMs = 0L
            if (heldMs in MIN_PROX_WAVE_MS..MAX_WAVE_DURATION_MS && nowMs - lastTriggerMs >= COOLDOWN_MS) {
                lastTriggerMs = nowMs
                shadowSinceMs = 0L
                return true
            }
        }
        return false
    }

    fun onLightSample(
        lux: Float,
        nowMs: Long,
    ): Boolean {
        if (lux < 0f || lux.isNaN() || lux.isInfinite()) return false
        if (baselineLux < 0f) {
            baselineLux = lux
            return false
        }

        if (shadowSinceMs == 0L) {
            val dropRatio = if (baselineLux > 0f) lux / baselineLux else 1f
            val absoluteDrop = baselineLux - lux
            if (baselineLux >= MIN_BASELINE_LUX && dropRatio <= SHADOW_ENTER_RATIO && absoluteDrop >= MIN_ABS_LUX_DROP) {
                shadowSinceMs = nowMs
                return false
            }
            // Adaptação suave da luz ambiente (sol/nuvens/sombra gradual) sem perder picos rápidos.
            baselineLux = baselineLux * (1f - BASELINE_EMA_ALPHA) + lux * BASELINE_EMA_ALPHA
            return false
        }

        val heldMs = nowMs - shadowSinceMs
        if (heldMs > MAX_WAVE_DURATION_MS) {
            // Entrou em túnel, garagem ou escureceu de vez: cancela sombra e adapta baseline ao novo ambiente.
            shadowSinceMs = 0L
            baselineLux = lux
            return false
        }

        if (lux >= baselineLux * SHADOW_EXIT_RATIO) {
            shadowSinceMs = 0L
            if (heldMs >= MIN_LIGHT_WAVE_MS && nowMs - lastTriggerMs >= COOLDOWN_MS) {
                lastTriggerMs = nowMs
                return true
            }
        }
        return false
    }

    internal companion object {
        const val NEAR_THRESHOLD_CM = 5f
        const val MIN_PROX_WAVE_MS = 25L
        const val MIN_LIGHT_WAVE_MS = 35L
        const val MAX_WAVE_DURATION_MS = 1_500L
        const val COOLDOWN_MS = 2_500L
        const val MIN_BASELINE_LUX = 15f
        const val MIN_ABS_LUX_DROP = 10f
        const val SHADOW_ENTER_RATIO = 0.42f
        const val SHADOW_EXIT_RATIO = 0.65f
        const val BASELINE_EMA_ALPHA = 0.12f
    }
}

/**
 * Detecta um aceno rápido com a mão na frente da tela para disparar o Google Voz no Modo Carro
 * sem encostar em nada — usando simultaneamente sensor de proximidade (IR/ToF) e sensor de luz
 * ambiente (para Galaxy S21–S25+ com proximidade virtual).
 */
class CarProximityVoiceTrigger(
    context: Context,
    private val onWaveDetected: () -> Unit,
) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val proximitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val lightSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val detector = CarWaveDetector()

    private var registered = false

    val isAvailable: Boolean get() = proximitySensor != null || lightSensor != null

    fun start(): Boolean {
        if (!isAvailable) return false
        if (registered) return true
        detector.reset()
        var anyRegistered = false
        proximitySensor?.let { sensor ->
            if (sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME) == true) {
                anyRegistered = true
            }
        }
        lightSensor?.let { sensor ->
            if (sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME) == true) {
                anyRegistered = true
            }
        }
        registered = anyRegistered
        return registered
    }

    fun stop() {
        if (!registered) return
        registered = false
        detector.reset()
        runCatching { sensorManager?.unregisterListener(this) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val value = event.values.firstOrNull() ?: return
        val now = SystemClock.elapsedRealtime()
        val triggered =
            when (event.sensor.type) {
                Sensor.TYPE_PROXIMITY ->
                    detector.onProximitySample(
                        distanceCm = value,
                        maxRangeCm = event.sensor.maximumRange,
                        nowMs = now,
                    )
                Sensor.TYPE_LIGHT ->
                    detector.onLightSample(
                        lux = value,
                        nowMs = now,
                    )
                else -> false
            }
        if (triggered) {
            onWaveDetected()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
