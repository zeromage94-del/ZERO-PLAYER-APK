package re.muwmix.yuma.ui.skin

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.motion.drawFourPointStar
import re.muwmix.yuma.ui.motion.drawSoftGlow
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroSkin

/** O que a barra de tempo precisa saber em cada quadro. [markerStart] é onde começa a transição, ou 1 sem ela. */
@Immutable
internal class SeekFrame(
    val fraction: Float,
    val markerStart: Float,
    val trackHeight: Float,
    val thumbRadius: Float,
    val accent: Color,
    val palette: ZeroPalette,
)

/** Guarda o desenho dos segmentos inclinados: ele só muda com a largura da barra. */
internal class SeekPathCache {
    private var cachedSize = Size.Unspecified
    private val segments = Path()

    fun segments(
        size: Size,
        height: Float,
        lean: Float,
    ): Path {
        if (cachedSize == size) return segments
        cachedSize = size
        segments.reset()
        val step = size.width / SEEK_SEGMENTS
        val top = (size.height - height) / 2f
        repeat(SEEK_SEGMENTS) { index ->
            val left = index * step
            segments.moveTo(left + lean, top)
            segments.lineTo(left + step, top)
            segments.lineTo(left + step - lean, top + height)
            segments.lineTo(left, top + height)
            segments.close()
        }
        return segments
    }
}

/** Só o desenho muda com o tema: toque, arraste e leitor de tela são os mesmos em todos. */
internal fun DrawScope.drawSeekTrack(
    skin: ZeroSkin?,
    frame: SeekFrame,
    cache: SeekPathCache,
) {
    when (skin) {
        ZeroSkin.CONSTELLATION -> drawConstellationSeek(frame)
        ZeroSkin.OVERCLOCK -> drawSegmentedSeek(frame, cache)
        ZeroSkin.RECEIVER -> drawDialSeek(frame)
        ZeroSkin.ECLIPSE -> drawLineSeek(frame, heightScale = 0.5f, thumbScale = 0.75f, hasHalo = false)
        ZeroSkin.ZERO, null -> drawLineSeek(frame, heightScale = 1f, thumbScale = 1f, hasHalo = true)
    }
}

private fun DrawScope.drawLineSeek(
    frame: SeekFrame,
    heightScale: Float,
    thumbScale: Float,
    hasHalo: Boolean,
) {
    val height = frame.trackHeight * heightScale
    val top = (size.height - height) / 2f
    val corner = CornerRadius(height / 2f, height / 2f)
    drawRoundRect(frame.palette.text, Offset(0f, top), Size(size.width, height), corner, alpha = REST_ALPHA)
    if (frame.markerStart < 0.999f) {
        val start = size.width * frame.markerStart
        drawRoundRect(frame.palette.text, Offset(start, top), Size(size.width - start, height), corner, alpha = MARKER_ALPHA)
    }
    val filled = size.width * frame.fraction
    if (filled > 0f) {
        if (hasHalo) {
            val fill = Brush.horizontalGradient(listOf(lerp(frame.accent, Color.Black, 0.28f), frame.accent), endX = filled)
            drawRoundRect(fill, Offset(0f, top), Size(filled, height), corner)
        } else {
            drawRoundRect(frame.accent, Offset(0f, top), Size(filled, height), corner)
        }
    }
    val radius = frame.thumbRadius * thumbScale
    val thumb = thumbCenter(filled, radius)
    if (hasHalo) drawSoftGlow(thumb, radius * 2.4f, frame.accent, alpha = 0.7f)
    drawCircle(frame.accent, radius, thumb)
}

private fun DrawScope.drawConstellationSeek(frame: SeekFrame) {
    val inset = 6.dp.toPx()
    val reach = size.height / 2f - 3.dp.toPx()
    val span = size.width - inset * 2f

    fun point(fraction: Float) = Offset(inset + span * fraction, size.height / 2f + seekWireHeight(fraction) * reach)

    val now = point(frame.fraction)
    for (index in 1..SeekStars.lastIndex) {
        val from = SeekStars[index - 1].x
        val to = SeekStars[index].x
        val rest = if (from >= frame.markerStart) lerp(frame.palette.outline, frame.palette.text, 0.4f) else frame.palette.outline
        if (to > frame.fraction) drawLine(rest, if (from < frame.fraction) now else point(from), point(to), 1.dp.toPx())
        if (from < frame.fraction) {
            val end = if (to > frame.fraction) now else point(to)
            drawLine(frame.accent, point(from), end, frame.trackHeight * 0.5f, StrokeCap.Round)
        }
    }
    SeekStars.forEach { star ->
        val center = point(star.x)
        if (star.x <= frame.fraction) {
            drawSoftGlow(center, 8.dp.toPx(), WarmStar, alpha = 0.7f)
            drawCircle(WarmStar, 2.8.dp.toPx(), center)
        } else {
            drawCircle(frame.palette.outline, 2.2.dp.toPx(), center)
        }
    }
    drawSoftGlow(now, frame.thumbRadius * 2.6f, WarmStar, alpha = 0.9f)
    drawFourPointStar(now, frame.thumbRadius * 1.9f, Color(0xFFFFF6E6))
}

private fun DrawScope.drawSegmentedSeek(
    frame: SeekFrame,
    cache: SeekPathCache,
) {
    val height = 12.dp.toPx()
    val lean = 3.dp.toPx()
    val path = cache.segments(size, height, lean)
    val filled = size.width * frame.fraction
    val marker = size.width * frame.markerStart
    clipRect(left = filled) { drawPath(path, frame.palette.text, alpha = REST_ALPHA) }
    if (frame.markerStart < 0.999f) clipRect(left = maxOf(filled, marker)) { drawPath(path, frame.palette.text, alpha = MARKER_ALPHA) }
    clipRect(right = filled) { drawPath(path, frame.accent) }
    val grip = height / 2f + frame.thumbRadius * 0.6f
    val x = filled.coerceIn(lean, size.width - lean)
    drawLine(
        color = frame.palette.text,
        start = Offset(x + lean, size.height / 2f - grip),
        end = Offset(x - lean, size.height / 2f + grip),
        strokeWidth = 3.dp.toPx(),
    )
}

private fun DrawScope.drawDialSeek(frame: SeekFrame) {
    val top = (size.height - frame.trackHeight) / 2f
    drawRect(frame.palette.text, Offset(0f, top), Size(size.width, frame.trackHeight), alpha = REST_ALPHA)
    if (frame.markerStart < 0.999f) {
        val start = size.width * frame.markerStart
        drawRect(frame.palette.text, Offset(start, top), Size(size.width - start, frame.trackHeight), alpha = MARKER_ALPHA)
    }
    val filled = size.width * frame.fraction
    drawRect(frame.accent, Offset(0f, top), Size(filled, frame.trackHeight))
    val width = frame.thumbRadius * 0.9f
    val height = frame.thumbRadius * 3.2f
    val thumb = thumbCenter(filled, width / 2f)
    drawSoftGlow(thumb, frame.thumbRadius * 3f, frame.accent, alpha = 0.8f)
    drawRoundRect(
        color = MetalLight,
        topLeft = Offset(thumb.x - width / 2f, thumb.y - height / 2f),
        size = Size(width, height),
        cornerRadius = CornerRadius(1.dp.toPx()),
    )
}

private fun DrawScope.thumbCenter(
    filled: Float,
    radius: Float,
) = Offset(filled.coerceAtMost(size.width - radius).coerceAtLeast(radius), size.height / 2f)

/** Metal dos botões do Receiver, do claro para o escuro. */
internal val MetalLight = Color(0xFFDCE4E6)
internal val MetalDark = Color(0xFF9DAAAE)

private const val SEEK_SEGMENTS = 40
private const val REST_ALPHA = 0.22f
private const val MARKER_ALPHA = 0.35f
