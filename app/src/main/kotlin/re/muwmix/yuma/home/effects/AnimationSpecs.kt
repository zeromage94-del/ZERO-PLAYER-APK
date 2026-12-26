package re.muwmix.yuma.home.effects

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalAnimationsDisabled

private const val TILT_TARGET_THRESHOLD = 0.02f
internal const val BACKGROUND_STEP_INTERVAL_MS = 33f
private const val ANIMATED_TIME_WRAP_MS = 3_600_000f

/**
 * Time accumulator that respects a [speedMultiplier] and steps about 30 times per second
 * using [delay] under [repeatOnLifecycle] so LTPO/VRR panels do not stay pinned at 120 Hz.
 */
@Composable
fun rememberAnimatedTime(
    speedMultiplier: Float,
    isVisible: Boolean = true,
    label: String = "rememberAnimatedTime",
): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    val targetSpeed = remember { mutableFloatStateOf(speedMultiplier) }
    SideEffect { targetSpeed.floatValue = speedMultiplier }

    val animationsDisabled = LocalAnimationsDisabled.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val shouldRun = isVisible && !animationsDisabled

    LaunchedEffect(lifecycleOwner, shouldRun) {
        if (!shouldRun) return@LaunchedEffect

        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var currentSpeed = targetSpeed.floatValue
            var lastNanos = System.nanoTime()

            while (isActive) {
                if (currentSpeed == 0f && targetSpeed.floatValue == 0f) {
                    snapshotFlow { targetSpeed.floatValue }.first { it > 0f }
                    lastNanos = System.nanoTime()
                }

                delay(BACKGROUND_STEP_INTERVAL_MS.toLong())
                val now = System.nanoTime()
                val delta = ((now - lastNanos) / 1_000_000f).coerceIn(0f, 100f)
                lastNanos = now

                currentSpeed += (targetSpeed.floatValue - currentSpeed) * (delta / 1000f) * 2.5f
                if (kotlin.math.abs(currentSpeed) < 0.001f && targetSpeed.floatValue == 0f) {
                    currentSpeed = 0f
                }

                if (currentSpeed > 0f) {
                    time.floatValue = (time.floatValue + delta * currentSpeed) % ANIMATED_TIME_WRAP_MS
                }
            }
        }
    }
    return time
}

/**
 * Parallax sensor state holder
 */
data class ParallaxState(
    val tiltX: State<Float>,
    val tiltY: State<Float>
)

/**
 * Morphe-based parallax effect using device accelerometer + Compose physics springs.
 */
@Composable
fun rememberParallaxState(
    enableParallax: Boolean,
    sensitivity: Float = 0.3f,
    context: Context,
    isVisible: Boolean = true,
): ParallaxState {
    val smoothTiltX = remember { Animatable(0f) }
    val smoothTiltY = remember { Animatable(0f) }
    val tiltTarget = remember { MutableStateFlow(Offset.Zero) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val animationsDisabled = LocalAnimationsDisabled.current
    val currentSensitivity by rememberUpdatedState(sensitivity)
    val effectiveEnabled = enableParallax && !animationsDisabled

    LaunchedEffect(effectiveEnabled, isVisible) {
        if (!effectiveEnabled) {
            tiltTarget.value = Offset.Zero
            smoothTiltX.snapTo(0f)
            smoothTiltY.snapTo(0f)
            return@LaunchedEffect
        }
        if (!isVisible) return@LaunchedEffect

        tiltTarget.collectLatest { target ->
            coroutineScope {
                launch {
                    smoothTiltX.animateTo(
                        targetValue = target.x,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessLow
                        )
                    )
                }
                launch {
                    smoothTiltY.animateTo(
                        targetValue = target.y,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessLow
                        )
                    )
                }
            }
        }
    }

    // Coberto pelo player ou animações desligadas: solta o sensor e mantém a inclinação onde está.
    DisposableEffect(effectiveEnabled, isVisible, lifecycleOwner) {
        if (!effectiveEnabled || !isVisible) {
            return@DisposableEffect onDispose { }
        }

        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return@DisposableEffect onDispose { }

        var baselineX = 0f
        var baselineY = 0f
        var isCalibrated = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (!isCalibrated) {
                    baselineX = event.values[0]
                    baselineY = event.values[1]
                    isCalibrated = true
                }

                val rawTiltX = event.values[0] - baselineX
                val rawTiltY = -(event.values[1] - baselineY)
                val target = Offset(rawTiltX * currentSensitivity, rawTiltY * currentSensitivity)

                if ((target - tiltTarget.value).getDistance() > TILT_TARGET_THRESHOLD) {
                    tiltTarget.value = target
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                sensorManager.registerListener(
                    listener,
                    accelerometer,
                    SensorManager.SENSOR_DELAY_UI
                )
            } else if (event == Lifecycle.Event.ON_STOP) {
                sensorManager.unregisterListener(listener)
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            sensorManager.unregisterListener(listener)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return ParallaxState(
        tiltX = smoothTiltX.asState(),
        tiltY = smoothTiltY.asState()
    )
}