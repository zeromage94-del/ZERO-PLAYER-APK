package re.muwmix.yuma.ui.motion

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

/** Luz que corre pelo Z: forte em [head] e sumindo ao longo de [tail] do contorno. */
fun DrawScope.drawZComet(
    center: Offset,
    span: Float,
    head: Float,
    tail: Float,
    color: Color,
    width: Float,
    alpha: Float = 1f,
) {
    if (alpha <= 0f) return
    var from = center + ZeroMark.pointAt(head) * span
    for (step in 1..COMET_STEPS) {
        val to = center + ZeroMark.pointAt(head - tail * step / COMET_STEPS) * span
        val fade = 1f - (step - 1f) / COMET_STEPS
        // Ponta reta: as redondas se sobrepõem e, translúcidas, deixam uma conta brilhante em cada emenda.
        drawLine(color, from, to, width, StrokeCap.Butt, alpha = alpha * fade * fade)
        from = to
    }
    drawCircle(color, width / 2f, center + ZeroMark.pointAt(head) * span, alpha = alpha)
}

/** O mesmo rastro em volta de um círculo. Ângulos em graus, com 0 no alto. */
fun DrawScope.drawRingComet(
    center: Offset,
    radius: Float,
    head: Float,
    tail: Float,
    color: Color,
    stroke: Stroke,
    alpha: Float = 1f,
) {
    if (alpha <= 0f) return
    val topLeft = center - Offset(radius, radius)
    val size = Size(radius * 2f, radius * 2f)
    val step = tail / RING_STEPS
    for (index in 0 until RING_STEPS) {
        val fade = 1f - index / RING_STEPS.toFloat()
        drawArc(color, head - 90f - step * (index + 1), step, false, topLeft, size, alpha * fade * fade, stroke)
    }
}

/** Estrela de quatro pontas com raio 1. Desenhe com [drawFourPointStar], que escala sem refazer o caminho. */
private val UnitStar =
    Path().apply {
        val waist = 0.1f
        moveTo(0f, -1f)
        quadraticTo(waist, -waist, 1f, 0f)
        quadraticTo(waist, waist, 0f, 1f)
        quadraticTo(-waist, waist, -1f, 0f)
        quadraticTo(-waist, -waist, 0f, -1f)
        close()
    }

fun DrawScope.drawFourPointStar(
    center: Offset,
    radius: Float,
    color: Color,
    alpha: Float = 1f,
) {
    translate(center.x, center.y) {
        scale(radius, radius, pivot = Offset.Zero) {
            drawPath(UnitStar, color, alpha = alpha)
        }
    }
}

/** Brilho em três discos. Um gradiente por estrela e por quadro criaria objetos demais durante a música. */
fun DrawScope.drawSoftGlow(
    center: Offset,
    radius: Float,
    color: Color,
    alpha: Float,
) {
    drawCircle(color, radius, center, alpha = alpha * 0.18f)
    drawCircle(color, radius * 0.66f, center, alpha = alpha * 0.26f)
    drawCircle(color, radius * 0.38f, center, alpha = alpha * 0.4f)
}

private const val COMET_STEPS = 20
private const val RING_STEPS = 10
