/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.MutatorMutex
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Централизует обновления движения шторки, чтобы логика анимации и привязки (snap)
 * находилась в одном месте. Обеспечивает стабильное поведение при перехвате жестов.
 */
internal class SheetMotionController(
    private val translationY: Animatable<Float, AnimationVector1D>,
    private val expansionFraction: Animatable<Float, AnimationVector1D>,
    private val mutex: MutatorMutex,
    private val defaultAnimationSpec: AnimationSpec<Float>,
    private val expandedY: Float = 0f
) {
    @Volatile
    private var activeCollapseTargetY: MutableStateFlow<Float>? = null

    suspend fun animateTo(
        targetExpanded: Boolean,
        canExpand: Boolean,
        collapsedY: Float,
        animationSpec: AnimationSpec<Float> = defaultAnimationSpec,
        initialVelocity: Float = 0f
    ) {
        val targetFraction = if (canExpand && targetExpanded) 1f else 0f
        val targetY = if (targetExpanded) expandedY else collapsedY
        val velocityScale = (collapsedY - expandedY).coerceAtLeast(1f)

        // Если мы уже в целевой точке и анимация не идет — ничего не делаем
        if (
            translationY.value == targetY &&
            expansionFraction.value == targetFraction &&
            !translationY.isRunning &&
            !expansionFraction.isRunning
        ) {
            return
        }

        // MutatorMutex отменяет предыдущую анимацию, если запускается новая
        mutex.mutate {
            val collapseFlow = if (!targetExpanded) MutableStateFlow(collapsedY) else null
            activeCollapseTargetY = collapseFlow
            try {
                coroutineScope {
                    val fractionJob =
                        launch {
                            // The fraction falls as the sheet goes down, hence the sign.
                            expansionFraction.animateTo(
                                targetValue = targetFraction,
                                initialVelocity = -initialVelocity / velocityScale,
                                animationSpec = animationSpec.endingWithin(HALF_PIXEL / velocityScale)
                            )
                        }
                    if (collapseFlow != null) {
                        var isFirstTarget = true
                        val retargetJob =
                            launch {
                                collapseFlow.collectLatest { dynamicCollapsedY ->
                                    val startVelocity =
                                        if (isFirstTarget) {
                                            isFirstTarget = false
                                            initialVelocity
                                        } else {
                                            translationY.velocity
                                        }
                                    translationY.animateTo(
                                        targetValue = dynamicCollapsedY,
                                        initialVelocity = startVelocity,
                                        animationSpec = animationSpec.endingWithin(HALF_PIXEL)
                                    )
                                }
                            }
                        fractionJob.join()
                        // Garante que translationY alcance o último collapsedY dinâmico antes de encerrar o escopo.
                        val finalY = collapseFlow.value
                        retargetJob.cancel()
                        if (translationY.value != finalY) {
                            translationY.animateTo(
                                targetValue = finalY,
                                initialVelocity = translationY.velocity,
                                animationSpec = animationSpec.endingWithin(HALF_PIXEL)
                            )
                        }
                    } else {
                        launch {
                            translationY.animateTo(
                                targetValue = targetY,
                                initialVelocity = initialVelocity,
                                animationSpec = animationSpec.endingWithin(HALF_PIXEL)
                            )
                        }
                    }
                }
            } finally {
                if (activeCollapseTargetY === collapseFlow) {
                    activeCollapseTargetY = null
                }
            }
        }
    }

    suspend fun stop() {
        translationY.stop()
        expansionFraction.stop()
    }

    suspend fun snapTo(translationYValue: Float, expansionFractionValue: Float) {
        mutex.mutate {
            translationY.snapTo(translationYValue)
            expansionFraction.snapTo(expansionFractionValue)
        }
    }

    /**
     * Follows a new [collapsedY], for example when the navigation bar leaves.
     * Any translation retargeting runs inside [mutex] via [activeCollapseTargetY], so new drags
     * always cancel it atomically without racing on [translationY].
     */
    suspend fun syncToExpansion(collapsedY: Float) {
        val collapseFlow = activeCollapseTargetY
        if (collapseFlow != null) {
            collapseFlow.value = collapsedY
            return
        }
        if (expansionFraction.isRunning) {
            return
        }
        val adjustedY = collapsedY + (expandedY - collapsedY) * expansionFraction.value
        if (translationY.value == adjustedY && !translationY.isRunning) return
        mutex.mutate {
            translationY.snapTo(adjustedY)
        }
    }
}

private const val HALF_PIXEL = 0.5f
