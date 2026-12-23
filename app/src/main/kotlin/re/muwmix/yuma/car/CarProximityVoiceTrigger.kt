package re.muwmix.yuma.car

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock

/**
 * Detecta um aceno rápido com a mão na frente do sensor de proximidade (aproxima e afasta em até
 * [MAX_WAVE_DURATION_MS]) para disparar o comando de voz no Modo Carro sem olhar e sem encostar
 * na tela — e sem jamais usar o microfone em segundo plano nem roubar AudioFocus da música.
 */
class CarProximityVoiceTrigger(
    context: Context,
    private val onWaveDetected: () -> Unit,
) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val proximitySensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private var nearSinceMs: Long = 0L
    private var lastTriggerMs: Long = 0L
    private var registered = false

    val isAvailable: Boolean get() = proximitySensor != null

    fun start(): Boolean {
        val sensor = proximitySensor ?: return false
        if (registered) return true
        nearSinceMs = 0L
        registered = sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI) == true
        return registered
    }

    fun stop() {
        if (!registered) return
        registered = false
        nearSinceMs = 0L
        runCatching { sensorManager?.unregisterListener(this) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val sensor = proximitySensor ?: return
        val dist = event.values.firstOrNull() ?: return
        val isNear = dist < sensor.maximumRange.coerceAtMost(NEAR_THRESHOLD_CM)
        val now = SystemClock.elapsedRealtime()
        if (isNear) {
            if (nearSinceMs == 0L) nearSinceMs = now
        } else if (nearSinceMs > 0L) {
            val heldMs = now - nearSinceMs
            nearSinceMs = 0L
            // Só dispara em aceno intencional (35 ms a 1200 ms) com cooldown de 2,5 s:
            // colocar no bolso ou cobrir permanentemente não dispara por acidente.
            if (heldMs in MIN_WAVE_DURATION_MS..MAX_WAVE_DURATION_MS && now - lastTriggerMs >= COOLDOWN_MS) {
                lastTriggerMs = now
                onWaveDetected()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val NEAR_THRESHOLD_CM = 5f
        const val MIN_WAVE_DURATION_MS = 35L
        const val MAX_WAVE_DURATION_MS = 1_200L
        const val COOLDOWN_MS = 2_500L
    }
}
