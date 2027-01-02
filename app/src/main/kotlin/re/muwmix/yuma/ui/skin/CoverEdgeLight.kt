package re.muwmix.yuma.ui.skin

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import re.muwmix.yuma.ui.motion.envelope
import re.muwmix.yuma.ui.motion.rememberSceneLap
import re.muwmix.yuma.ui.theme.ZeroRadius

/** Fio de luz que dá uma volta na borda da capa, no tema ZERO. Só com [running]. */
@Composable
internal fun CoverEdgeLight(
    color: Color,
    running: Boolean,
    isShown: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val lap = rememberSceneLap(running = running, lapMs = 4_200, restMs = 4_600)
    Spacer(
        modifier.fillMaxSize().graphicsLayer().drawWithCache {
            val width = 2.5.dp.toPx()
            val inset = width / 2f
            val radius = ZeroRadius.Large.toPx() - inset
            val frame =
                Path().apply {
                    addRoundRect(
                        RoundRect(Rect(Offset(inset, inset), Size(size.width - width, size.height - width)), CornerRadius(radius, radius)),
                    )
                }
            val measure = PathMeasure().apply { setPath(frame, true) }
            val length = measure.length
            onDrawBehind {
                val progress = lap.floatValue
                if (progress <= 0f || length <= 0f || !isShown()) return@onDrawBehind
                val shown = envelope(progress)
                var from = measure.getPosition(wrap(progress * 1.15f, length))
                for (step in 1..EDGE_STEPS) {
                    val to = measure.getPosition(wrap(progress * 1.15f - EDGE_TAIL * step / EDGE_STEPS, length))
                    val fade = 1f - (step - 1f) / EDGE_STEPS
                    drawLine(color, from, to, width, StrokeCap.Butt, alpha = shown * fade * fade)
                    from = to
                }
            }
        },
    )
}

private fun wrap(
    fraction: Float,
    length: Float,
): Float = (fraction - floor(fraction)) * length

private const val EDGE_STEPS = 28
private const val EDGE_TAIL = 0.3f
