/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Применяет эффект плавного растворения (fading edge) по краям видимой области скролла.
 * Применяется к родительскому Box (контейнеру сэндвича скролла) до вызова horizontalScroll.
 */
fun Modifier.horizontalFadingEdge(
    scrollState: ScrollState,
    length: Dp = 20.dp,
): Modifier = this
    .graphicsLayer {
        // Só aloca RenderTarget offscreen quando realmente existe overflow horizontal para aplicar fade.
        compositingStrategy = if (scrollState.maxValue > 0) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithContent {
        drawContent()
        val lengthPx = length.toPx()
        val maxScroll = scrollState.maxValue.toFloat()
        if (maxScroll <= 0f || lengthPx <= 0f) return@drawWithContent

        val currentScroll = scrollState.value.toFloat()

        // Левый фейд (растворение слева при скролле вправо)
        val leftAlpha = (currentScroll / lengthPx).coerceIn(0f, 1f)
        if (leftAlpha > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 1f - leftAlpha),
                        Color.Black,
                    ),
                    startX = 0f,
                    endX = lengthPx,
                ),
                blendMode = BlendMode.DstIn,
            )
        }

        // Правый фейд (растворение справа при остатке скролла)
        val rightAlpha = ((maxScroll - currentScroll) / lengthPx).coerceIn(0f, 1f)
        if (rightAlpha > 0f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Black,
                        Color.Black.copy(alpha = 1f - rightAlpha),
                    ),
                    startX = size.width - lengthPx,
                    endX = size.width,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

fun Modifier.smoothFadingEdge(
    top: Dp? = null,
    bottom: Dp? = null,
    bottomClearance: Dp = 0.dp,
) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val topPx = top?.toPx()?.takeIf { it > 0f }
        val topBrush = topPx?.let {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.3f to Color.Black.copy(alpha = 0.15f),
                    0.5f to Color.Black.copy(alpha = 0.4f),
                    0.7f to Color.Black.copy(alpha = 0.7f),
                    0.85f to Color.Black.copy(alpha = 0.9f),
                    1.0f to Color.Black,
                ),
                startY = 0f,
                endY = it,
            )
        }

        val clearancePx = bottomClearance.toPx().coerceIn(0f, size.height)
        val fadeEndY = (size.height - clearancePx).coerceAtLeast(0f)
        val bottomPx = (bottom?.toPx() ?: 0f).coerceIn(0f, fadeEndY)
        val fadeStartY = (fadeEndY - bottomPx).coerceAtLeast(0f)
        val bottomBrush = if (bottomPx > 0f) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Black,
                    0.15f to Color.Black.copy(alpha = 0.9f),
                    0.3f to Color.Black.copy(alpha = 0.7f),
                    0.5f to Color.Black.copy(alpha = 0.4f),
                    0.7f to Color.Black.copy(alpha = 0.15f),
                    1.0f to Color.Transparent,
                ),
                startY = fadeStartY,
                endY = fadeEndY,
            )
        } else {
            null
        }
        val bottomTopLeft = Offset(0f, fadeStartY)
        val bottomSize = Size(size.width, fadeEndY - fadeStartY)
        val clearanceTopLeft = Offset(0f, fadeEndY)
        val clearanceSize = Size(size.width, size.height - fadeEndY)

        onDrawWithContent {
            drawContent()
            if (topBrush != null) {
                drawRect(brush = topBrush, blendMode = BlendMode.DstIn)
            }
            if (bottomBrush != null) {
                drawRect(
                    brush = bottomBrush,
                    topLeft = bottomTopLeft,
                    size = bottomSize,
                    blendMode = BlendMode.DstIn,
                )
            }
            if (clearancePx > 0f) {
                drawRect(
                    color = Color.Transparent,
                    topLeft = clearanceTopLeft,
                    size = clearanceSize,
                    blendMode = BlendMode.DstIn,
                )
            }
        }
    }

fun Modifier.smoothFadingEdge(vertical: Dp) =
    smoothFadingEdge(
        top = vertical,
        bottom = vertical,
    )

