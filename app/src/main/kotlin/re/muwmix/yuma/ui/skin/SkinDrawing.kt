package re.muwmix.yuma.ui.skin

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import re.muwmix.yuma.ui.theme.ZeroPalette

/** Branco quente das estrelas, o mesmo do brilho da abertura. */
internal val WarmStar = Color(0xFFFFECCB)
private val ColdStar = Color(0xFFDCE7FF)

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

internal fun DrawScope.drawFourPointStar(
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
internal fun DrawScope.drawSoftGlow(
    center: Offset,
    radius: Float,
    color: Color,
    alpha: Float,
) {
    drawCircle(color, radius, center, alpha = alpha * 0.18f)
    drawCircle(color, radius * 0.66f, center, alpha = alpha * 0.26f)
    drawCircle(color, radius * 0.38f, center, alpha = alpha * 0.4f)
}

/** Estrelas que não piscam, agrupadas por brilho e tamanho para sair em poucas chamadas. */
internal class StarBatch(
    val points: List<Offset>,
    val diameter: Float,
    val color: Color,
    val alpha: Float,
)

internal fun starBatches(
    size: Size,
    density: Float,
): List<StarBatch> =
    StarField
        .filterIndexed { index, star -> !star.isTwinkling && (!isMiniature(size, density) || index % 3 == 0) }
        .groupBy { Triple(it.isWarm, (it.radiusDp * 2.5f).toInt(), (it.alpha * 4f).toInt()) }
        .map { (_, stars) ->
            StarBatch(
                points = stars.map { Offset(it.x * size.width, it.y * size.height) },
                diameter = stars.map { it.radiusDp }.average().toFloat() * 2f * density,
                color = if (stars.first().isWarm) WarmStar else ColdStar,
                alpha = stars.map { it.alpha }.average().toFloat(),
            )
        }

/** Numa miniatura as estrelas da tela inteira virariam ruído: ficam só um terço delas, sem as que piscam. */
private fun isMiniature(
    size: Size,
    density: Float,
): Boolean = size.minDimension < MINIATURE_DP * density

internal fun DrawScope.drawStars(
    batches: List<StarBatch>,
    alpha: Float,
) {
    batches.forEach { batch ->
        drawPoints(batch.points, PointMode.Points, batch.color, batch.diameter, StrokeCap.Round, alpha = batch.alpha * alpha)
    }
}

/** As poucas estrelas que piscam. Com [lap] em 0 ficam acesas e paradas. */
internal fun DrawScope.drawTwinkles(
    lap: Float,
    alpha: Float,
) {
    if (isMiniature(size, density)) return
    var index = 0
    StarField.forEach { star ->
        if (!star.isTwinkling) return@forEach
        // Volta inteira de seno por estrela: começa e termina no mesmo brilho, sem salto na pausa.
        val turns = 1 + index % 3
        val pulse = 0.72f + 0.28f * cos(lap * turns * 2f * PI.toFloat())
        val center = Offset(star.x * size.width, star.y * size.height)
        val color = if (star.isWarm) WarmStar else ColdStar
        drawFourPointStar(center, (3f + index % 3).dp.toPx() * (0.8f + 0.2f * pulse), color, star.alpha * pulse * alpha)
        index++
    }
}

/** Z em constelação. [lap] leva um brilho por cima do contorno; em 0 as linhas ficam só no brilho de base. */
internal fun DrawScope.drawZConstellation(
    center: Offset,
    span: Float,
    color: Color,
    alpha: Float,
    lap: Float,
) {
    val count = ZLogoStars.size
    val line = 1.dp.toPx()
    // Entra e sai devagar: sem isto o brilho apareceria de uma vez no começo da volta.
    val envelope = sin(lap * PI.toFloat()).coerceAtLeast(0f)
    for (index in 0 until count) {
        val from = center + ZLogoStars[index] * span
        val to = center + ZLogoStars[(index + 1) % count] * span
        val wave = if (lap > 0f) waveStrength(index, count, lap) * envelope else 0f
        val shown = alpha * zVisibility(ZLogoStars[index])
        drawLine(color, from, to, line * (1f + wave), StrokeCap.Round, alpha = (shown * (1f + wave * 1.4f)).coerceAtMost(1f))
        val radius = (if (index % 5 == 0) 2.3f else 1.4f).dp.toPx()
        drawCircle(color, radius, from, alpha = (shown * (1.9f + wave)).coerceAtMost(1f))
    }
}

/** Um lado do Z gravado do tema Zero, com a luz mudando de uma ponta à outra. */
internal class ZEdge(
    val from: Offset,
    val to: Offset,
    val brush: Brush,
)

/** O Z gravado. Ele perde força para baixo e para a esquerda, conforme [zVisibility]. */
internal fun zEngraving(
    center: Offset,
    span: Float,
    color: Color,
): List<ZEdge> {
    fun shade(vertex: Offset) = color.copy(alpha = color.alpha * zVisibility(vertex) * ((0.5f - vertex.y) / 0.95f).coerceIn(0f, 1f))
    return ZLogoOutline.mapIndexed { index, vertex ->
        val next = ZLogoOutline[(index + 1) % ZLogoOutline.size]
        val from = center + vertex * span
        val to = center + next * span
        val middle = (vertex + next) / 2f
        ZEdge(from, to, Brush.linearGradient(0f to shade(vertex), 0.5f to shade(middle), 1f to shade(next), start = from, end = to))
    }
}

/** Faixa inclinada que atravessa a tela inteira, com [left] medido no topo. */
internal fun DrawScope.drawSlash(
    left: Float,
    width: Float,
    color: Color,
) = drawSlash(left, width, SolidColor(color))

internal fun DrawScope.drawSlash(
    left: Float,
    width: Float,
    brush: Brush,
) {
    val lean = size.height * SLASH_LEAN
    val path =
        Path().apply {
            moveTo(left, 0f)
            lineTo(left + width, 0f)
            lineTo(left + width - lean, size.height)
            lineTo(left - lean, size.height)
            close()
        }
    drawPath(path, brush)
}

/** Sol encoberto: luz em volta, disco preto e a borda fina acesa. */
internal fun DrawScope.drawCorona(
    center: Offset,
    radius: Float,
    palette: ZeroPalette,
    alpha: Float,
) {
    if (alpha <= 0f) return
    CoronaGlows.forEach { (reach, strength) ->
        val outer = radius * reach
        val edge = radius * 0.96f / outer
        drawCircle(
            brush =
                Brush.radialGradient(
                    0f to Color.Transparent,
                    edge to palette.gold.copy(alpha = strength * alpha),
                    1f to Color.Transparent,
                    center = center,
                    radius = outer,
                ),
            radius = outer,
            center = center,
        )
    }
    drawCircle(Color.Black, radius, center, alpha = alpha)
    drawCircle(palette.goldStrong, radius, center, alpha = 0.9f * alpha, style = Stroke(1.4.dp.toPx()))
}

/** Contorno para formas que mudam a cada quadro, como a capa a caminho do player. */
internal fun cornerOutline(
    size: Size,
    radiusX: Float,
    radiusY: Float,
    isCut: Boolean,
): Outline {
    val x = radiusX.coerceIn(0f, size.width / 2f)
    val y = radiusY.coerceIn(0f, size.height / 2f)
    if (!isCut) return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(x, y)))
    return Outline.Generic(
        Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width - x, 0f)
            lineTo(size.width, y)
            lineTo(size.width, size.height)
            lineTo(x, size.height)
            lineTo(0f, size.height - y)
            close()
        },
    )
}

private const val MINIATURE_DP = 200f
private val CoronaGlows = listOf(1.5f to 0.22f, 1.18f to 0.5f)

/** Quanto a faixa anda para a esquerda a cada unidade de altura. */
private const val SLASH_LEAN = 0.58f
