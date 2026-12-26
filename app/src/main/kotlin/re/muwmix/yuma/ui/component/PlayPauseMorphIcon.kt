package re.muwmix.yuma.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import re.muwmix.yuma.LocalAnimationsDisabled

/**
 * Ícone vetorial que se transforma entre "play" (triângulo) e "pause" (duas barras).
 *
 * As duas metades do triângulo viram as duas barras, ponto a ponto, com uma mola curta:
 * o toque responde na hora e a forma assenta sem exagero. Com animações desativadas a troca é
 * imediata. As proporções seguem os ícones arredondados do Material (viewport 24) usados antes,
 * então o tamanho visual dentro dos botões não muda.
 */
@Composable
fun PlayPauseMorphIcon(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val disabled = LocalAnimationsDisabled.current
    val target = if (isPlaying) 1f else 0f
    val progress by animateFloatAsState(
        targetValue = target,
        animationSpec = if (disabled) snap() else spring(dampingRatio = 0.82f, stiffness = 520f),
        label = "PlayPauseMorph",
    )
    val path = remember { Path() }
    val pointsBuffer = remember { FloatArray(16) }
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Spacer(
        modifier = modifier
            .then(semanticsModifier)
            .drawWithCache {
                val stroke = Stroke(width = size.width * PlayPauseMorph.CORNER, join = StrokeJoin.Round)
                onDrawBehind {
                    PlayPauseMorph.fillPoints(progress, pointsBuffer)
                    val w = size.width
                    val h = size.height
                    path.reset()
                    for (half in 0 until 2) {
                        val o = half * 8
                        path.moveTo(pointsBuffer[o] * w, pointsBuffer[o + 1] * h)
                        path.lineTo(pointsBuffer[o + 2] * w, pointsBuffer[o + 3] * h)
                        path.lineTo(pointsBuffer[o + 4] * w, pointsBuffer[o + 5] * h)
                        path.lineTo(pointsBuffer[o + 6] * w, pointsBuffer[o + 7] * h)
                        path.close()
                    }
                    drawPath(path, color, style = Fill)
                    // traço fino com junção redonda: cantos suaves como os ícones "Rounded"
                    drawPath(path, color, style = stroke)
                }
            },
    )
}

/** Geometria do morph, em coordenadas 0..1 (testável sem Compose). */
object PlayPauseMorph {
    const val CORNER = 0.07f

    // Pausa: duas barras (x 6..10 e 14..18, y 5..19 no viewport 24 do ícone Material).
    private val PAUSE = floatArrayOf(
        0.25f, 0.21f, 0.4167f, 0.21f, 0.4167f, 0.79f, 0.25f, 0.79f,
        0.5833f, 0.21f, 0.75f, 0.21f, 0.75f, 0.79f, 0.5833f, 0.79f,
    )

    // Play: triângulo (8,5)-(19,12)-(8,19) dividido ao meio; a metade direita termina na ponta.
    private val PLAY = run {
        val l = 8f / 24f
        val r = 19f / 24f
        val top = 5f / 24f
        val bot = 19f / 24f
        val mid = 0.5f
        val mx = (l + r) / 2f
        val my1 = top + (mid - top) / 2f
        val my2 = bot - (bot - mid) / 2f
        floatArrayOf(
            l, top, mx, my1, mx, my2, l, bot,
            mx, my1, r, mid, r, mid, mx, my2,
        )
    }

    /** Preenche [out] (tamanho >= 16) sem alocar arrays por quadro. */
    fun fillPoints(progress: Float, out: FloatArray) {
        val t = progress.coerceIn(0f, 1f)
        for (i in 0 until 16) {
            out[i] = PLAY[i] + (PAUSE[i] - PLAY[i]) * t
        }
    }

    /** progress 0 = play, 1 = pause. Retorna 16 floats: dois quadriláteros (x, y) no sentido horário. */
    fun points(progress: Float): FloatArray =
        FloatArray(16).also { fillPoints(progress, it) }
}
