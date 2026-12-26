package re.muwmix.yuma.ui.player.player_0

import android.content.Context
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Density
import androidx.compose.ui.util.lerp
import androidx.core.view.HapticFeedbackConstantsCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private enum class MiniDismissDragPhase { IDLE, TENSION, FREE_DRAG }

internal class MiniPlayerDismissGestureHandler(
    private val scope: CoroutineScope,
    private val density: Density,
    private val context: Context,
    private val hapticView: View,
    private val hapticFeedbackEnabled: Boolean,
    private val offsetAnimatable: Animatable<Float, AnimationVector1D>,
    private val screenWidthPx: Float,
    private val onDismissPlaylistAndShowUndo: () -> Unit,
    private val onDismissStarted: () -> Unit = {}
) {
    private var dragPhase: MiniDismissDragPhase = MiniDismissDragPhase.IDLE
    private var accumulatedDragX: Float = 0f
    private var offsetJob: Job? = null

    private val haptics = MiniPlayerDismissHaptics(
        context = context,
        hapticView = hapticView,
        hapticFeedbackEnabled = hapticFeedbackEnabled
    )

    fun onDragStart() {
        accumulatedDragX = 0f
        haptics.cancel()
        offsetJob?.cancel()
        offsetJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (dragPhase == MiniDismissDragPhase.IDLE) {
                offsetAnimatable.snapTo(0f)
            } else {
                offsetAnimatable.stop()
            }
        }
        dragPhase = MiniDismissDragPhase.TENSION
    }

    fun onHorizontalDrag(dragAmount: Float) {
        accumulatedDragX += dragAmount

        when (dragPhase) {
            MiniDismissDragPhase.TENSION -> {
                val snapThresholdPx = 100f * density.density
                if (abs(accumulatedDragX) < snapThresholdPx) {
                    val dragFraction = (abs(accumulatedDragX) / snapThresholdPx).coerceIn(0f, 1f)

                    haptics.triggerTension(dragFraction)

                    val maxTensionOffsetPx = 30f * density.density
                    val tensionOffset = lerp(0f, maxTensionOffsetPx, dragFraction)
                    offsetJob?.cancel()
                    offsetJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        offsetAnimatable.snapTo(tensionOffset * accumulatedDragX.sign)
                    }
                } else {
                    dragPhase = MiniDismissDragPhase.FREE_DRAG
                    haptics.triggerRelease()

                    // Acompanhamento 1:1 imediato com o dedo ao sair da fase de tensão.
                    offsetJob?.cancel()
                    offsetJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        offsetAnimatable.snapTo(accumulatedDragX)
                    }
                }
            }

            MiniDismissDragPhase.FREE_DRAG -> {
                // Arrasto 1:1 direto com snapTo (sem atraso elástico de spring a cada evento de toque).
                offsetJob?.cancel()
                offsetJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    offsetAnimatable.snapTo(accumulatedDragX)
                }
            }

            MiniDismissDragPhase.IDLE -> Unit
        }
    }

    fun onDragEnd(velocityX: Float = 0f) {
        val wasFreeDrag = dragPhase == MiniDismissDragPhase.FREE_DRAG
        dragPhase = MiniDismissDragPhase.IDLE
        haptics.cancel()
        offsetJob?.cancel()

        val dismissThreshold = screenWidthPx * 0.4f
        val flingThresholdPx = 900f * density.density
        val minFlingDistancePx = 48f * density.density
        val isFlingDismiss =
            wasFreeDrag &&
                abs(velocityX) >= flingThresholdPx &&
                velocityX.sign == accumulatedDragX.sign &&
                abs(accumulatedDragX) >= minFlingDistancePx

        if (abs(accumulatedDragX) > dismissThreshold || isFlingDismiss) {
            onDismissStarted()
            haptics.performHaptic(HapticFeedbackConstantsCompat.GESTURE_END)
            val direction = if (accumulatedDragX != 0f) accumulatedDragX.sign else velocityX.sign
            val targetDismissOffset = if (direction < 0f) -screenWidthPx else screenWidthPx
            offsetJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                offsetAnimatable.animateTo(
                    targetValue = targetDismissOffset,
                    initialVelocity = velocityX,
                    animationSpec = tween(
                        durationMillis = 180,
                        easing = FastOutSlowInEasing
                    )
                )
                // O reset para 0f é feito de forma determinística ao surgir nova faixa / Desfazer
                // (PlayerSheetMotionState.LaunchedEffect(state.trackUrl)), evitando flash visual.
                onDismissPlaylistAndShowUndo()
            }
        } else {
            offsetJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                offsetAnimatable.animateTo(
                    targetValue = 0f,
                    initialVelocity = velocityX,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }
    }
}
