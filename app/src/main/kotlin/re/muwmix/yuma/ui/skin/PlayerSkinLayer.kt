package re.muwmix.yuma.ui.skin

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroSkin

/** Marca do tema no fundo do player, por cima das cores da capa. Ela se mexe só com a música tocando. */
@Composable
internal fun PlayerSkinLayer(
    skin: ZeroSkin?,
    palette: ZeroPalette,
    isPlaying: Boolean,
    trackKey: String?,
    modifier: Modifier = Modifier,
) {
    if (skin == null || skin == ZeroSkin.ZERO) return
    val scene = rememberSkinScene(isPlaying = isPlaying, isVisible = true, trackKey = trackKey)
    when (skin) {
        ZeroSkin.CONSTELLATION -> {
            Spacer(
                modifier.fillMaxSize().drawWithCache {
                    val stars = starBatches(size, density)
                    onDrawBehind { drawStars(stars, alpha = 0.6f) }
                },
            )
            Spacer(
                modifier.fillMaxSize().graphicsLayer().drawBehind {
                    drawTwinkles(lap = scene.lap.floatValue, alpha = 0.6f)
                    drawShootingStar(scene.lap.floatValue, seed = trackKey.hashCode() and 0xFF, alpha = 0.9f)
                },
            )
        }
        ZeroSkin.OVERCLOCK -> {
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
            Spacer(modifier.fillMaxSize().graphicsLayer().drawBehind { drawSlashSweep(scene.sweep.floatValue, palette) })
        }
        ZeroSkin.RECEIVER -> ReceiverBackdrop(palette, scene, modifier)
        // Preto total: a única luz do player é a coroa em volta da capa.
        ZeroSkin.ECLIPSE -> Spacer(modifier.fillMaxSize().drawBehind { drawRect(palette.base) })
        ZeroSkin.ZERO -> Unit
    }
}

private fun fadingDown(
    color: Color,
    endY: Float,
) = Brush.verticalGradient(0f to color, 1f to color.copy(alpha = 0f), endY = endY)
