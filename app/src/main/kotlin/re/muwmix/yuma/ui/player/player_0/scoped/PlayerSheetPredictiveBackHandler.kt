/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0.scoped

import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.state.PlayerSheetState
import kotlin.coroutines.cancellation.CancellationException

/**
 * Обработчик системного жеста "Назад".
 * Поддерживает предиктивную анимацию (Predictive Back) для Android 14+.
 */
@Composable
internal fun PlayerSheetPredictiveBackHandler(
    enabled: Boolean,
    currentSheetState: PlayerSheetState,
    onPredictiveBackFractionChanged: (Float) -> Unit,
    sheetCollapsedTargetY: Float,
    sheetExpandedTargetY: Float,
    sheetMotionController: SheetMotionController,
    animationDurationMs: Int,
    onSwipeEdgeChanged: (Int?) -> Unit,
    onCollapse: (initialVelocity: Float) -> Unit,
    onExpand: () -> Unit,
    registrationKey: Any?
) {
    val scope = rememberCoroutineScope()
    val animationsDisabled = LocalAnimationsDisabled.current
    val cancelAnimatable = remember { Animatable(0f) }
    val cancelJobRef = remember { mutableStateOf<Job?>(null) }

    key(registrationKey) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            PredictiveBackHandler(enabled = enabled) { progressFlow ->
                // Um novo gesto cancela imediatamente qualquer retorno anterior em andamento.
                cancelJobRef.value?.cancel()
                cancelJobRef.value = null

                var actualProgress = 0f
                var lastProgress = 0f
                var lastEventTimeMs = SystemClock.uptimeMillis()
                var progressVelocityPerSec = 0f
                var isCompleted = false

                try {
                    progressFlow.collect { backEvent ->
                        val now = SystemClock.uptimeMillis()
                        val dtMs = (now - lastEventTimeMs).coerceAtLeast(1L)
                        actualProgress = backEvent.progress
                        val instantVel = ((actualProgress - lastProgress) * 1000f) / dtMs
                        progressVelocityPerSec = progressVelocityPerSec * 0.4f + instantVel * 0.6f
                        lastProgress = actualProgress
                        lastEventTimeMs = now
                        onSwipeEdgeChanged(backEvent.swipeEdge)
                        onPredictiveBackFractionChanged(actualProgress)
                    }
                    isCompleted = true
                } catch (_: CancellationException) {
                    val startProgress = actualProgress
                    cancelJobRef.value?.cancel()
                    cancelJobRef.value =
                        scope.launch {
                            cancelAnimatable.snapTo(startProgress)
                            if (animationsDisabled) {
                                cancelAnimatable.snapTo(0f)
                                onPredictiveBackFractionChanged(0f)
                            } else {
                                cancelAnimatable.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(animationDurationMs)
                                ) {
                                    onPredictiveBackFractionChanged(this.value)
                                }
                            }
                            onSwipeEdgeChanged(null)
                        }
                }

                if (isCompleted) {
                    val travelPx = (sheetCollapsedTargetY - sheetExpandedTargetY).coerceAtLeast(1f)
                    val currentVisualY = lerp(sheetExpandedTargetY, sheetCollapsedTargetY, actualProgress)
                    val currentVisualExpansionFraction = (1f - actualProgress).coerceIn(0f, 1f)
                    // Preserva continuidade de momento ao soltar o gesto preditivo de voltar.
                    val releaseVelocityPx = (progressVelocityPerSec * travelPx).coerceIn(0f, 8_000f)

                    sheetMotionController.snapTo(
                        translationYValue = currentVisualY,
                        expansionFractionValue = currentVisualExpansionFraction
                    )

                    onPredictiveBackFractionChanged(0f)
                    onSwipeEdgeChanged(null)

                    onCollapse(releaseVelocityPx)
                }
            }
        } else {
            BackHandler(enabled = enabled) {
                onCollapse(0f)
            }
        }
    }
}