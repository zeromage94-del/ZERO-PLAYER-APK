package re.muwmix.yuma.ui.screens.history

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * O título do dia fica preso no topo enquanto as músicas passam. Aqui elas somem ao chegar nele, senão os dois textos se
 * misturam. Apaga em vez de pintar por cima, para o desenho do tema continuar inteiro atrás.
 *
 * Só funciona dentro de uma lista com `CompositingStrategy.Offscreen`.
 */
internal fun Modifier.hideRowsBehind(): Modifier =
    drawWithCache {
        val eraser = Brush.verticalGradient(0.85f to Color.Black, 1f to Color.Transparent)
        onDrawBehind { drawRect(eraser, blendMode = BlendMode.DstOut) }
    }
