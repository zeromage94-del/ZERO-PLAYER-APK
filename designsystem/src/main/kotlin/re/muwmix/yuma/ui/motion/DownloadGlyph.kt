package re.muwmix.yuma.ui.motion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalAnimationsDisabled

/**
 * Baixar e baixado no mesmo desenho, com as linhas de `download.xml` e `offline.xml`: a seta cai na bandeja,
 * a bandeja fecha num círculo e o visto é riscado dentro dele. Com [isRunning] a seta cai sem parar.
 * É enfeite para o leitor de tela: quem usa diz o estado por extenso.
 */
@Composable
fun DownloadGlyph(
    isDone: Boolean,
    isRunning: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    val isStill = LocalAnimationsDisabled.current
    val done by animateFloatAsState(
        targetValue = if (isDone) 1f else 0f,
        animationSpec = if (isStill) snap() else tween(DONE_MS),
        label = "DownloadDone",
    )
    val fall = rememberSceneLap(running = isRunning && !isDone, lapMs = 1_100, restMs = 250)
    Spacer(
        modifier.size(size).drawWithCache {
            val unit = this.size.width / GRID
            val stroke = Stroke(1.75f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val arrow =
                Path().apply {
                    moveTo(12f * unit, 4f * unit)
                    lineTo(12f * unit, 15f * unit)
                    moveTo(7.6f * unit, 10.8f * unit)
                    lineTo(12f * unit, 15.2f * unit)
                    lineTo(16.4f * unit, 10.8f * unit)
                }
            val tray =
                Path().apply {
                    moveTo(4.5f * unit, 16.4f * unit)
                    lineTo(4.5f * unit, 17.4f * unit)
                    cubicTo(4.5f * unit, 18.9f * unit, 5.6f * unit, 20f * unit, 7.1f * unit, 20f * unit)
                    lineTo(16.9f * unit, 20f * unit)
                    cubicTo(18.4f * unit, 20f * unit, 19.5f * unit, 18.9f * unit, 19.5f * unit, 17.4f * unit)
                    lineTo(19.5f * unit, 16.4f * unit)
                }
            val check =
                Path().apply {
                    moveTo(8.6f * unit, 10.6f * unit)
                    lineTo(11f * unit, 13f * unit)
                    lineTo(15.4f * unit, 8.6f * unit)
                }
            val checkMeasure = PathMeasure().apply { setPath(check, false) }
            val drawn = Path()
            onDrawBehind {
                val leaving = (done / 0.35f).coerceIn(0f, 1f)
                if (leaving < 1f) {
                    val drop = fall.floatValue * ARROW_TRAVEL * unit
                    clipRect(bottom = 17.2f * unit) {
                        translate(top = drop + leaving * 5f * unit) { drawPath(arrow, tint, alpha = 1f - leaving, style = stroke) }
                        // A seta seguinte entra por cima enquanto a primeira passa pela bandeja.
                        if (drop > 0f) translate(top = drop - ARROW_TRAVEL * unit) { drawPath(arrow, tint, style = stroke) }
                    }
                    drawPath(tray, tint, alpha = 1f - leaving, style = stroke)
                }
                val closing = ((done - 0.2f) / 0.5f).coerceIn(0f, 1f)
                if (closing > 0f) {
                    val radius = 8.1f * unit
                    drawArc(
                        color = tint,
                        startAngle = 90f - 180f * closing,
                        sweepAngle = 360f * closing,
                        useCenter = false,
                        topLeft = Offset(12f * unit - radius, 12f * unit - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = stroke,
                    )
                }
                val ticking = ((done - 0.55f) / 0.45f).coerceIn(0f, 1f)
                if (ticking > 0f) {
                    drawn.reset()
                    checkMeasure.getSegment(0f, checkMeasure.length * ticking, drawn, true)
                    drawPath(drawn, tint, style = stroke)
                    val half = 3.1f * unit * ticking
                    drawLine(tint, Offset(12f * unit - half, 16.1f * unit), Offset(12f * unit + half, 16.1f * unit), 1.75f * unit, StrokeCap.Round)
                }
            }
        },
    )
}

private const val DONE_MS = 620
private const val GRID = 24f
private const val ARROW_TRAVEL = 15f
