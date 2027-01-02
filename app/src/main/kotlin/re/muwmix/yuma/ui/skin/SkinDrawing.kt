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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import re.muwmix.yuma.ui.motion.drawFourPointStar
import re.muwmix.yuma.ui.motion.drawSoftGlow
import re.muwmix.yuma.ui.motion.envelope
import re.muwmix.yuma.ui.theme.ZeroPalette

/** Branco quente das estrelas, o mesmo do brilho da abertura. */
internal val WarmStar = Color(0xFFFFECCB)
private val ColdStar = Color(0xFFDCE7FF)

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

/** A faixa inclinada pronta para ser recortada, com a medida da tela. */
internal fun slashPath(
    size: Size,
    left: Float,
    width: Float,
): Path {
    val lean = size.height * SLASH_LEAN
    return Path().apply {
        moveTo(left, 0f)
        lineTo(left + width, 0f)
        lineTo(left + width - lean, size.height)
        lineTo(left - lean, size.height)
        close()
    }
}

/** Pulso de luz que desce por uma faixa. [pulse] é um degradê de altura [reach] preparado fora do quadro. */
internal fun DrawScope.drawSlashPulse(
    slash: Path,
    pulse: Brush,
    reach: Float,
    lap: Float,
    alpha: Float,
) {
    if (lap <= 0f || alpha <= 0f) return
    clipPath(slash) {
        translate(top = -reach + (size.height * 0.46f + reach) * lap) {
            drawRect(pulse, topLeft = Offset.Zero, size = Size(size.width * 1.4f, reach), alpha = alpha * envelope(lap))
        }
    }
}

/** Troca de música no Overclock: duas lâminas atravessam a tela de uma ponta à outra. */
internal fun DrawScope.drawSlashSweep(
    sweep: Float,
    palette: ZeroPalette,
) {
    if (sweep <= 0f) return
    val eased = 1f - (1f - sweep) * (1f - sweep)
    val lean = size.height * SLASH_LEAN
    val left = -size.width * 0.5f + (size.width * 1.9f + lean) * eased
    val alpha = envelope(sweep)
    drawSlash(left = left, width = size.width * 0.3f, color = palette.surface4.copy(alpha = 0.55f * alpha))
    drawSlash(left = left + size.width * 0.34f, width = 4.dp.toPx(), color = palette.gold.copy(alpha = alpha))
}

/** Estrela cadente: entra por cima, à direita, e some antes do meio da tela. */
internal fun DrawScope.drawShootingStar(
    lap: Float,
    seed: Int,
    alpha: Float,
) {
    val flight = (lap - 0.42f) / 0.16f
    if (flight <= 0f || flight >= 1f) return
    val from = Offset(size.width * (0.62f + 0.3f * ((seed * 37) % 10) / 10f), size.height * (0.03f + 0.12f * ((seed * 53) % 10) / 10f))
    val path = Offset(-size.width * 0.52f, size.height * 0.15f)
    val head = from + path * flight
    val tail = from + path * (flight - 0.28f).coerceAtLeast(0f)
    val shown = alpha * envelope(flight)
    val middle = (head + tail) / 2f
    drawLine(WarmStar, tail, head, 1.dp.toPx(), StrokeCap.Round, alpha = shown * 0.35f)
    drawLine(WarmStar, middle, head, 1.8.dp.toPx(), StrokeCap.Round, alpha = shown * 0.7f)
    drawFourPointStar(head, 5.dp.toPx(), WarmStar, alpha = shown)
}

/** Sol encoberto: luz em volta, disco preto e a borda fina acesa. Os degradês são feitos uma vez por tamanho. */
internal class Corona(
    // Não se chama `center`: dentro do desenho esse nome é o meio da tela.
    private val sun: Offset,
    private val radius: Float,
    private val palette: ZeroPalette,
) {
    private val glows =
        CoronaGlows.map { (reach, strength) ->
            val outer = radius * reach
            outer to
                Brush.radialGradient(
                    0f to Color.Transparent,
                    radius * 0.96f / outer to palette.gold.copy(alpha = strength),
                    1f to Color.Transparent,
                    center = sun,
                    radius = outer,
                )
        }

    /** [breath] abre a luz de leve, e [diamond], de 0 a 1, é o clarão na borda quando a música começa. */
    fun draw(
        scope: DrawScope,
        alpha: Float,
        breath: Float = 0f,
        diamond: Float = 0f,
    ) = with(scope) {
        if (alpha <= 0f) return@with
        val flare = envelope(diamond)
        scale(1f + 0.05f * breath + 0.08f * flare, pivot = sun) {
            glows.forEach { (outer, brush) -> drawCircle(brush, outer, sun, alpha = (alpha * (0.82f + 0.18f * breath + 0.3f * flare)).coerceAtMost(1f)) }
        }
        drawCircle(Color.Black, radius, sun, alpha = alpha)
        drawCircle(palette.goldStrong, radius, sun, alpha = 0.9f * alpha, style = Stroke(1.4.dp.toPx()))
        if (flare > 0f) {
            val point = sun + Offset(-0.77f, 0.64f) * radius
            drawSoftGlow(point, radius * 0.5f * flare, palette.goldStrong, alpha = flare * alpha)
            drawFourPointStar(point, radius * 0.62f * flare, palette.text, alpha = flare * alpha)
        }
    }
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
