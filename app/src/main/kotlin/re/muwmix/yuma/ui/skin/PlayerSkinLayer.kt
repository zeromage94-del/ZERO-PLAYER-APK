package re.muwmix.yuma.ui.skin

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroSkin

/** Marca do tema no fundo do player, por cima das cores da capa. Nada aqui se mexe. */
@Composable
internal fun PlayerSkinLayer(
    skin: ZeroSkin?,
    palette: ZeroPalette,
    modifier: Modifier = Modifier,
) {
    when (skin) {
        ZeroSkin.CONSTELLATION ->
            Spacer(
                modifier.fillMaxSize().drawWithCache {
                    val stars = starBatches(size, density)
                    onDrawBehind {
                        drawStars(stars, alpha = 0.6f)
                        drawTwinkles(lap = 0f, alpha = 0.6f)
                    }
                },
            )
        ZeroSkin.OVERCLOCK ->
            Spacer(
                modifier.fillMaxSize().drawWithCache {
                    val unit = minOf(size.width, size.height)
                    // As faixas somem antes do título: um risco por trás do texto atrapalharia a leitura.
                    val metal = fadingDown(palette.surface4.copy(alpha = 0.5f), size.height * 0.6f)
                    val stripe = fadingDown(palette.gold.copy(alpha = 0.8f), size.height * 0.5f)
                    onDrawBehind {
                        drawSlash(left = size.width + unit * 0.2f, width = unit * 0.34f, brush = metal)
                        drawSlash(left = size.width + unit * 0.14f, width = 3.dp.toPx(), brush = stripe)
                    }
                },
            )
        ZeroSkin.RECEIVER -> ReceiverBackdrop(palette, modifier)
        // Preto total: a única luz do player é a coroa em volta da capa.
        ZeroSkin.ECLIPSE -> Spacer(modifier.fillMaxSize().drawBehind { drawRect(palette.base) })
        ZeroSkin.ZERO, null -> Unit
    }
}

private fun fadingDown(
    color: Color,
    endY: Float,
) = Brush.verticalGradient(0f to color, 1f to color.copy(alpha = 0f), endY = endY)
