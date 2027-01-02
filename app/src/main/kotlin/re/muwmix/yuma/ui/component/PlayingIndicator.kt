/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.motion.drawFourPointStar
import re.muwmix.yuma.ui.motion.pointOnRing
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroSkin

/**
 * Marca da música que está tocando, com o desenho do tema: barras, estrelas, LEDs, ponteiro ou coroa.
 * É só um sinal de "tocando agora": não mede o som.
 */
@Composable
fun PlayingIndicator(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val skin = LocalZeroSkin.current
    val isStill = LocalAnimationsDisabled.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val levels = remember { StaticLevels.copyOf() }
    val frames = remember { mutableIntStateOf(0) }

    LaunchedEffect(lifecycleOwner, isStill) {
        if (isStill) {
            StaticLevels.copyInto(levels)
            frames.intValue = 0
            return@LaunchedEffect
        }
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(START_DELAY_MS)
            val from = levels.copyOf()
            val to = FloatArray(levels.size) { nextLevel() }
            val steps = IntArray(levels.size) { it * 2 % STEPS }
            while (coroutineContext.isActive) {
                delay(FRAME_MS)
                for (i in levels.indices) {
                    val step = ++steps[i]
                    if (step <= STEPS) {
                        val t = step.toFloat() / STEPS
                        levels[i] = from[i] + (to[i] - from[i]) * (1f - (1f - t) * (1f - t))
                    } else if (step > STEPS + 1) {
                        from[i] = levels[i]
                        to[i] = nextLevel()
                        steps[i] = 0
                    }
                }
                frames.intValue++
            }
        }
    }

    Canvas(modifier.size(IndicatorSize)) {
        val beat = frames.intValue * FRAME_MS / BEAT_MS
        when (skin) {
            ZeroSkin.CONSTELLATION -> drawStarTrio(levels, color)
            ZeroSkin.OVERCLOCK -> drawLedColumns(levels, color)
            ZeroSkin.RECEIVER -> drawMetronome(beat, color)
            ZeroSkin.ECLIPSE -> drawPulsingRing(beat, color)
            ZeroSkin.ZERO, null -> drawBars(levels, color)
        }
    }
}

private fun DrawScope.drawBars(
    levels: FloatArray,
    color: Color,
) {
    val width = 4.dp.toPx()
    val gap = (size.width - width * levels.size) / (levels.size - 1)
    val corner = CornerRadius(width / 2f, width / 2f)
    levels.forEachIndexed { index, level ->
        val height = (size.height * level).coerceAtLeast(width)
        drawRoundRect(color, Offset(index * (width + gap), size.height - height), Size(width, height), corner)
    }
}

private fun DrawScope.drawStarTrio(
    levels: FloatArray,
    color: Color,
) {
    StarPlaces.forEachIndexed { index, place ->
        val level = levels[index]
        drawFourPointStar(
            center = Offset(size.width * place.x, size.height * place.y),
            radius = size.minDimension * (0.14f + 0.22f * level),
            color = color,
            alpha = 0.45f + 0.55f * level,
        )
    }
}

private fun DrawScope.drawLedColumns(
    levels: FloatArray,
    color: Color,
) {
    val column = size.width / levels.size
    val row = size.height / LED_ROWS
    val lean = row * 0.5f
    levels.forEachIndexed { index, level ->
        val lit = ceil(level * LED_ROWS).toInt()
        for (step in 0 until LED_ROWS) {
            val y = size.height - row * (step + 0.5f)
            val left = column * index + column * 0.12f
            drawLine(
                color = color,
                start = Offset(left, y + lean * 0.3f),
                end = Offset(left + column * 0.72f, y - lean * 0.3f),
                strokeWidth = row * 0.58f,
                alpha = if (step < lit) 1f else 0.24f,
            )
        }
    }
}

/** O ponteiro vai e volta no compasso, como um metrônomo. */
private fun DrawScope.drawMetronome(
    beat: Float,
    color: Color,
) {
    val pivot = Offset(size.width / 2f, size.height * 0.92f)
    val radius = size.height * 0.82f
    for (tick in -2..2) {
        val angle = tick * 24f
        drawLine(color, pointOnRing(pivot, radius * 0.86f, angle), pointOnRing(pivot, radius, angle), 1.5.dp.toPx(), StrokeCap.Round, alpha = 0.6f)
    }
    drawLine(color, pivot, pointOnRing(pivot, radius * 0.94f, 42f * sin(beat * PI.toFloat() + 0.4f)), 2.dp.toPx(), StrokeCap.Round)
    drawCircle(color, 2.5.dp.toPx(), pivot)
}

private fun DrawScope.drawPulsingRing(
    beat: Float,
    color: Color,
) {
    val breath = 0.5f + 0.5f * sin(beat * PI.toFloat())
    val radius = size.minDimension * 0.32f
    drawCircle(color, radius + 3.dp.toPx() * breath, style = Stroke(4.dp.toPx()), alpha = 0.16f + 0.24f * breath)
    drawCircle(color, radius, style = Stroke(2.dp.toPx()))
}

@Composable
fun PlayingIndicatorBox(
    modifier: Modifier = Modifier,
    isActive: Boolean,
    playWhenReady: Boolean,
    color: Color = LocalContentColor.current,
) {
    val fadeMs = if (LocalAnimationsDisabled.current) 0 else FADE_MS
    AnimatedVisibility(
        visible = isActive,
        enter = fadeIn(tween(fadeMs)),
        exit = fadeOut(tween(fadeMs)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier,
        ) {
            Crossfade(targetState = playWhenReady, animationSpec = tween(fadeMs), label = "PlayingIndicator") { isPlaying ->
                if (isPlaying) {
                    PlayingIndicator(color = color)
                } else {
                    Icon(
                        painter = painterResource(R.drawable.play),
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(IndicatorSize),
                    )
                }
            }
        }
    }
}

private fun nextLevel(): Float = Random.nextFloat() * 0.85f + 0.15f

private val IndicatorSize = 24.dp
private val StarPlaces = arrayOf(Offset(0.28f, 0.66f), Offset(0.58f, 0.3f), Offset(0.8f, 0.74f))
private const val START_DELAY_MS = 300L
private const val FRAME_MS = 33L
private const val FADE_MS = 300
private const val LED_ROWS = 4

/** Uma batida do ponteiro e da coroa. */
private const val BEAT_MS = 620f

/** ~230 ms por subida ou descida, perto da mola padrão de antes. */
private const val STEPS = 7

/** Desenho parado e equilibrado para quem desligou as animações. */
private val StaticLevels = floatArrayOf(0.45f, 0.85f, 0.60f)
