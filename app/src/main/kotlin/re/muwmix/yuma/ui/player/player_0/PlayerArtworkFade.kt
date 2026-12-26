/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

internal object PlayerArtworkFadeDefaults {
    const val PeekFraction = 0.45f
    const val TopFadeEnd = 0.18f
    const val BottomFadeStart = 0.72f
    const val TopFadeIntensity = 0.75f
    const val BottomFadeIntensity = 1.0f
    const val TopScrimEnd = 0.36f
    const val BottomScrimStart = 0.58f
    const val ScrimAlpha = 0.62f
}

internal fun Modifier.playerArtworkFade(
    queueFractionProvider: () -> Float,
): Modifier = this
    .graphicsLayer {
        val q = queueFractionProvider().coerceIn(0f, 1f)
        val progress = (q / PlayerArtworkFadeDefaults.PeekFraction).coerceIn(0f, 1f)
        compositingStrategy = if (progress > 0.005f) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithCache {
        // Brushes criados uma única vez por tamanho (sem ler queueFractionProvider fora de onDrawWithContent):
        // na fase de desenho, modula apenas o alpha com zero alocações por quadro.
        val topFadeMask = Brush.verticalGradient(
            colorStops = arrayOf(
                0f to Color.Black,
                PlayerArtworkFadeDefaults.TopFadeEnd to Color.Transparent,
            ),
            startY = 0f,
            endY = size.height,
        )
        val bottomFadeMask = Brush.verticalGradient(
            colorStops = arrayOf(
                PlayerArtworkFadeDefaults.BottomFadeStart to Color.Transparent,
                1f to Color.Black,
            ),
            startY = 0f,
            endY = size.height,
        )
        // Na fila, os textos brancos ficam sobre a capa, que pode ser branca.
        val scrim = Brush.verticalGradient(
            colorStops = arrayOf(
                0f to Color.Black,
                PlayerArtworkFadeDefaults.TopFadeEnd to Color.Black,
                PlayerArtworkFadeDefaults.TopScrimEnd to Color.Transparent,
                PlayerArtworkFadeDefaults.BottomScrimStart to Color.Transparent,
                PlayerArtworkFadeDefaults.BottomFadeStart to Color.Black,
                1f to Color.Black,
            ),
            startY = 0f,
            endY = size.height,
        )

        onDrawWithContent {
            drawContent()

            val q = queueFractionProvider().coerceIn(0f, 1f)
            val progress = (q / PlayerArtworkFadeDefaults.PeekFraction).coerceIn(0f, 1f)
            if (progress > 0.001f) {
                drawRect(
                    brush = scrim,
                    alpha = (PlayerArtworkFadeDefaults.ScrimAlpha * progress).coerceIn(0f, 1f),
                    blendMode = BlendMode.SrcAtop,
                )
                drawRect(
                    brush = topFadeMask,
                    alpha = (progress * PlayerArtworkFadeDefaults.TopFadeIntensity).coerceIn(0f, 1f),
                    blendMode = BlendMode.DstOut,
                )
                drawRect(
                    brush = bottomFadeMask,
                    alpha = (progress * PlayerArtworkFadeDefaults.BottomFadeIntensity).coerceIn(0f, 1f),
                    blendMode = BlendMode.DstOut,
                )
            }
        }
    }

internal fun Modifier.artworkBottomFade(alphaProvider: () -> Float): Modifier = this
    .graphicsLayer {
        val alpha = alphaProvider()
        this.alpha = alpha
        this.compositingStrategy = if (alpha > 0.01f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithCache {
        val maskBrush = Brush.verticalGradient(
            0.0f to Color.Black,
            0.45f to Color.Black,
            0.75f to Color.Black.copy(alpha = 0.4f),
            1.0f to Color.Transparent,
            startY = 0f,
            endY = size.height
        )
        onDrawWithContent {
            if (alphaProvider() < 0.01f) return@onDrawWithContent
            drawContent()
            drawRect(
                brush = maskBrush,
                blendMode = BlendMode.DstIn
            )
        }
    }