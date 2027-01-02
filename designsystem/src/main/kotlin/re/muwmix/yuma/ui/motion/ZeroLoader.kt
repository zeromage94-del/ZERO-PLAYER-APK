package re.muwmix.yuma.ui.motion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroSkin

/**
 * Carregando, com a marca do tema em uso. Sem animações fica parado e inteiro, e o leitor de tela continua
 * sabendo que algo está em andamento.
 */
@Composable
fun ZeroLoader(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val skin = LocalZeroSkin.current
    val base = modifier.progressSemantics().size(48.dp)
    if (LocalAnimationsDisabled.current) {
        Spacer(base.drawBehind { drawLoader(skin, lap = STILL_LAP, reveal = 1f, color = color) })
        return
    }
    val lap =
        rememberInfiniteTransition(label = "ZeroLoader").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(LOADER_LAP_MS, easing = LinearEasing)),
            label = "ZeroLoaderLap",
        )
    Spacer(base.drawBehind { drawLoader(skin, lap = lap.value, reveal = 1f, color = color) })
}

/** [lap] é a posição da luz e [reveal] quanto da marca já apareceu, para quem puxa a lista para atualizar. */
internal fun DrawScope.drawLoader(
    skin: ZeroSkin?,
    lap: Float,
    reveal: Float,
    color: Color,
) {
    when (skin) {
        ZeroSkin.CONSTELLATION -> drawStarLoader(lap, reveal, color)
        ZeroSkin.OVERCLOCK -> drawBlockLoader(lap, reveal, color)
        ZeroSkin.RECEIVER -> drawNeedleLoader(lap, reveal, color)
        ZeroSkin.ECLIPSE -> drawCoronaLoader(lap, reveal, color)
        ZeroSkin.ZERO, null -> drawMarkLoader(lap, reveal, color)
    }
}

private fun DrawScope.drawMarkLoader(
    lap: Float,
    reveal: Float,
    color: Color,
) {
    val span = size.minDimension * 0.84f
    val line = size.minDimension * 0.055f
    val shown = (reveal * MARK_STEPS).toInt()
    for (step in 0 until shown) {
        val from = center + ZeroMark.pointAt(step / MARK_STEPS.toFloat()) * span
        val to = center + ZeroMark.pointAt((step + 1f) / MARK_STEPS) * span
        drawLine(color, from, to, line, StrokeCap.Round, alpha = 0.22f)
    }
    drawZComet(center, span, head = lap * reveal, tail = 0.36f * reveal, color = color, width = line * 1.25f)
}

private fun DrawScope.drawStarLoader(
    lap: Float,
    reveal: Float,
    color: Color,
) {
    val span = size.minDimension * 0.84f
    val count = ZeroMark.outline.size
    val shown = (reveal * count).toInt()
    for (index in 0 until shown) {
        val from = center + ZeroMark.outline[index] * span
        val to = center + ZeroMark.outline[(index + 1) % count] * span
        val light = ringLight(index, count, lap)
        drawLine(color, from, to, size.minDimension * 0.022f, StrokeCap.Round, alpha = 0.22f + 0.5f * light)
        drawCircle(color, size.minDimension * (0.026f + 0.03f * light), from, alpha = 0.45f + 0.55f * light)
        if (light > 0.2f) drawFourPointStar(from, size.minDimension * 0.15f * light, color, alpha = light)
    }
}

private fun DrawScope.drawBlockLoader(
    lap: Float,
    reveal: Float,
    color: Color,
) {
    val step = size.width / BLOCKS
    val height = size.height * 0.42f
    val top = (size.height - height) / 2f
    for (index in 0 until BLOCKS) {
        if (index / BLOCKS.toFloat() >= reveal) break
        val light = ringLight(index, BLOCKS, lap)
        translate(step * index, top) {
            scale(step, height, pivot = Offset.Zero) { drawPath(UnitBlock, color, alpha = 0.2f + 0.8f * light) }
        }
    }
}

/** Bloco inclinado do Overclock, com largura e altura 1. */
private val UnitBlock =
    Path().apply {
        moveTo(0.42f, 0f)
        lineTo(0.94f, 0f)
        lineTo(0.52f, 1f)
        lineTo(0f, 1f)
        close()
    }

private fun DrawScope.drawNeedleLoader(
    lap: Float,
    reveal: Float,
    color: Color,
) {
    val pivot = Offset(size.width / 2f, size.height * 0.82f)
    val radius = size.minDimension * 0.62f
    val line = size.minDimension * 0.045f
    for (tick in 0..TICKS) {
        val fraction = tick / TICKS.toFloat()
        if (fraction > reveal) break
        val angle = (fraction - 0.5f) * NEEDLE_SWEEP
        val isMajor = tick % 3 == 0
        drawLine(
            color = color,
            start = pointOnRing(pivot, radius * if (isMajor) 0.84f else 0.91f, angle),
            end = pointOnRing(pivot, radius, angle),
            strokeWidth = line * 0.7f,
            cap = StrokeCap.Round,
            alpha = 0.5f,
        )
    }
    val swing = sin(lap * 2f * PI.toFloat()) * reveal
    drawLine(color, pivot, pointOnRing(pivot, radius * 0.94f, swing * NEEDLE_SWEEP * 0.46f), line, StrokeCap.Round)
    drawCircle(color, line * 1.5f, pivot)
}

private fun DrawScope.drawCoronaLoader(
    lap: Float,
    reveal: Float,
    color: Color,
) {
    val radius = size.minDimension * 0.38f
    drawCircle(color, radius, style = Stroke(size.minDimension * 0.02f), alpha = 0.3f)
    val head = lap * 360f
    val tail = 210f * reveal
    drawRingComet(center, radius, head, tail, color, Stroke(size.minDimension * 0.16f, join = StrokeJoin.Round), alpha = 0.22f)
    drawRingComet(center, radius, head, tail, color, Stroke(size.minDimension * 0.055f, join = StrokeJoin.Round))
    drawSoftGlow(pointOnRing(center, radius, head), size.minDimension * 0.13f * reveal, color, alpha = 1f)
}

private const val LOADER_LAP_MS = 1_500
private const val STILL_LAP = 0.3f
private const val MARK_STEPS = 48
private const val BLOCKS = 5
private const val TICKS = 9
private const val NEEDLE_SWEEP = 104f
