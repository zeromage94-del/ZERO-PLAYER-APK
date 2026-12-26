/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.ThumbnailCornerRadius
import kotlin.random.Random

@Composable
fun PlayingIndicator(
    color: Color,
    modifier: Modifier = Modifier,
    bars: Int = 3,
    barWidth: Dp = 4.dp,
    cornerRadius: Dp = ThumbnailCornerRadius,
    isActive: Boolean = true,
) {
    val barCount = bars.coerceAtLeast(1)
    val animationsDisabled = LocalAnimationsDisabled.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val levels =
        remember(barCount) {
            FloatArray(barCount) { idx -> StaticBarLevels[idx % StaticBarLevels.size] }
        }
    val frameTick = remember { mutableIntStateOf(0) }

    LaunchedEffect(lifecycleOwner, isActive, animationsDisabled, barCount) {
        if (!isActive || animationsDisabled) {
            for (i in 0 until barCount) {
                levels[i] = StaticBarLevels[i % StaticBarLevels.size]
            }
            frameTick.intValue++
            return@LaunchedEffect
        }
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(300)
            val from = FloatArray(barCount) { levels[it] }
            val to = FloatArray(barCount) { Random.nextFloat() * 0.9f + 0.1f }
            val stepIdx = IntArray(barCount) { it * 2 % IndicatorSteps }
            while (coroutineContext.isActive) {
                delay(IndicatorFrameMs)
                for (i in 0 until barCount) {
                    val step = ++stepIdx[i]
                    if (step <= IndicatorSteps) {
                        val t = step.toFloat() / IndicatorSteps
                        levels[i] = from[i] + (to[i] - from[i]) * (1f - (1f - t) * (1f - t))
                    } else if (step > IndicatorSteps + 1) {
                        from[i] = levels[i]
                        to[i] = Random.nextFloat() * 0.9f + 0.1f
                        stepIdx[i] = 0
                    }
                }
                frameTick.intValue++
            }
        }
    }

    val barSpacing = 6.dp
    val totalWidth = barWidth * barCount + barSpacing * (barCount - 1)

    Canvas(
        modifier = modifier.width(totalWidth),
    ) {
        frameTick.intValue
        val barWidthPx = barWidth.toPx()
        val gapPx = barSpacing.toPx()
        val radiusPx = cornerRadius.toPx()
        val corner = CornerRadius(radiusPx, radiusPx)
        for (i in 0 until barCount) {
            val fraction = levels[i].coerceIn(0.1f, 1f)
            val barH = size.height * fraction
            val x = i * (barWidthPx + gapPx)
            drawRoundRect(
                color = color,
                topLeft = Offset(x = x, y = size.height - barH),
                size = Size(width = barWidthPx, height = barH),
                cornerRadius = corner,
            )
        }
    }
}

@Composable
fun PlayingIndicatorBox(
    modifier: Modifier = Modifier,
    isActive: Boolean,
    playWhenReady: Boolean,
    color: Color = LocalContentColor.current,
) {
    AnimatedVisibility(
        visible = isActive,
        enter = fadeIn(tween(500)),
        exit = fadeOut(tween(500)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier,
        ) {
            if (playWhenReady) {
                PlayingIndicator(
                    color = color,
                    modifier = Modifier.height(24.dp),
                    isActive = isActive,
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.play),
                    contentDescription = null,
                    tint = color,
                )
            }
        }
    }
}

private const val IndicatorFrameMs = 33L

/** ~230 ms por subida/descida, perto da mola padrão de antes. */
private const val IndicatorSteps = 7

/** Barras estáticas equilibradas quando animações estão desativadas. */
private val StaticBarLevels = floatArrayOf(0.45f, 0.85f, 0.60f)
