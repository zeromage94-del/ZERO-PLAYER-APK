package re.muwmix.yuma.ui.skin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.zeroPalette

/**
 * Fundo do tema, atrás de todas as telas. [isHome] mostra a peça principal, que nas outras telas
 * disputaria a leitura, e [isSplash] é a abertura, quando ainda não há conteúdo por cima.
 */
@Composable
internal fun SkinBackdrop(
    skin: ZeroSkin,
    isHome: Boolean,
    isSplash: Boolean,
    isObscured: Boolean,
    scrollPause: ScrollPause,
    modifier: Modifier = Modifier,
) {
    val palette = zeroPalette()
    // No preto puro o usuário pediu fundo preto: o desenho fica, os degradês saem.
    val surface = MaterialTheme.colorScheme.surface
    Box(modifier.fillMaxSize().clipToBounds()) {
        when (skin) {
            ZeroSkin.ZERO -> ZeroBackdrop(palette = palette, surface = surface, isHome = isHome)
            ZeroSkin.CONSTELLATION ->
                ConstellationBackdrop(
                    surface = surface,
                    isHome = isHome,
                    isAnimated = !isObscured && !isSplash && !LocalAnimationsDisabled.current,
                    scrollPause = scrollPause,
                )
            ZeroSkin.OVERCLOCK -> OverclockBackdrop(palette = palette, surface = surface, isHome = isHome)
            ZeroSkin.RECEIVER -> ReceiverBackdrop(palette)
            ZeroSkin.ECLIPSE -> EclipseBackdrop(palette = palette, isHome = isHome, isSplash = isSplash)
        }
    }
}

/** Luz fraca no topo e o Z riscado no grafite. Nada em dourado: ele continua reservado ao que toca. */
@Composable
private fun ZeroBackdrop(
    palette: ZeroPalette,
    surface: Color,
    isHome: Boolean,
) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val unit = minOf(size.width, size.height)
            val light =
                Brush.radialGradient(
                    0f to lerp(surface, palette.surface4, 0.9f),
                    0.45f to lerp(surface, palette.surface3, 0.45f),
                    1f to surface,
                    center = Offset(size.width * 0.82f, 0f),
                    radius = unit * 1.35f,
                )
            val span = unit * if (size.height > size.width) 0.92f else 0.74f
            val center = homeZCenter(size, span)
            val outline = zOutlinePath(center = center, span = span)
            val strength = if (surface.luminance() > 0.5f) 0.32f else 0.6f
            val engraving =
                Brush.verticalGradient(
                    0f to palette.outline.copy(alpha = strength),
                    1f to palette.outline.copy(alpha = 0f),
                    startY = center.y - span * 0.45f,
                    endY = center.y + span * 0.5f,
                )
            val stroke = Stroke(width = 1.5.dp.toPx())
            onDrawBehind {
                drawRect(light)
                if (isHome) drawPath(outline, engraving, style = stroke)
            }
        },
    )
}

@Composable
private fun ConstellationBackdrop(
    surface: Color,
    isHome: Boolean,
    isAnimated: Boolean,
    scrollPause: ScrollPause,
) {
    val lap = rememberSkinLap(running = isAnimated, lapMs = 5_200, restMs = 7_000, isPaused = { scrollPause.isScrolling })
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val sky = Brush.verticalGradient(0f to SkyTop, 0.55f to surface)
            val stars = starBatches(size, density)
            onDrawBehind {
                if (surface != Color.Black) drawRect(sky)
                drawStars(stars, alpha = 0.9f)
            }
        },
    )
    // Camada própria: a cada quadro só ela é gravada de novo, e o céu acima continua pronto.
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            drawTwinkles(lap = lap.floatValue, alpha = 0.9f)
            if (isHome) {
                val span = minOf(size.width, size.height) * if (size.height > size.width) 0.86f else 0.74f
                drawZConstellation(
                    center = homeZCenter(size, span),
                    span = span,
                    color = WarmStar,
                    alpha = 0.24f,
                    lap = lap.floatValue,
                )
            }
        },
    )
}

@Composable
private fun OverclockBackdrop(
    palette: ZeroPalette,
    surface: Color,
    isHome: Boolean,
) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val fade =
                Brush.verticalGradient(
                    0f to surface.copy(alpha = 0f),
                    1f to surface,
                    startY = size.height * 0.1f,
                    endY = size.height * 0.5f,
                )
            onDrawBehind {
                val unit = minOf(size.width, size.height)
                drawSlash(left = size.width - unit * 0.38f, width = unit * 0.21f, color = palette.surface1)
                drawSlash(left = size.width, width = unit * 0.4f, color = palette.surface1)
                drawSlash(left = size.width + unit * 0.14f, width = unit * 0.05f, color = palette.surface3)
                if (isHome) drawSlash(left = size.width + unit * 0.13f, width = 3.dp.toPx(), color = palette.gold)
                drawRect(fade)
            }
        },
    )
}

/** Luz do mostrador vazando pelo topo do vidro preto. */
@Composable
internal fun ReceiverBackdrop(
    palette: ZeroPalette,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier.fillMaxSize().drawWithCache {
            val radius = minOf(size.width, size.height) * 0.95f
            val center = Offset(size.width / 2f, 0f)
            val light =
                Brush.radialGradient(
                    0f to palette.gold.copy(alpha = 0.3f),
                    0.3f to palette.gold.copy(alpha = 0.12f),
                    1f to Color.Transparent,
                    center = center,
                    radius = radius,
                )
            onDrawBehind {
                scale(scaleX = 1f, scaleY = 0.42f, pivot = center) {
                    drawCircle(light, radius, center)
                }
            }
        },
    )
}

@Composable
private fun EclipseBackdrop(
    palette: ZeroPalette,
    isHome: Boolean,
    isSplash: Boolean,
) {
    val animationsDisabled = LocalAnimationsDisabled.current
    val splash by animateFloatAsState(
        targetValue = if (isSplash) 1f else 0f,
        animationSpec = if (animationsDisabled) snap() else tween(500),
        label = "EclipseSplash",
    )
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val unit = minOf(size.width, size.height)
            if (splash > 0f) drawCorona(Offset(size.width / 2f, size.height / 2f), unit * 0.42f, palette, splash)
            if (isHome) drawCorona(Offset(size.width * 0.98f, 0f), unit * 0.36f, palette, 0.8f * (1f - splash))
        },
    )
}

/** Miniatura parada do tema para a tela de escolha: o fundo do Início e a barra de tempo. */
@Composable
internal fun SkinPreview(
    skin: ZeroSkin,
    modifier: Modifier = Modifier,
) {
    val palette = skin.palette
    val seekPaths = remember(skin) { SeekPathCache() }
    Box(modifier.background(palette.base).clipToBounds()) {
        when (skin) {
            ZeroSkin.ZERO -> ZeroBackdrop(palette = palette, surface = palette.base, isHome = true)
            ZeroSkin.CONSTELLATION ->
                ConstellationBackdrop(
                    surface = palette.base,
                    isHome = true,
                    isAnimated = false,
                    scrollPause = remember { ScrollPause() },
                )
            ZeroSkin.OVERCLOCK -> OverclockBackdrop(palette = palette, surface = palette.base, isHome = true)
            ZeroSkin.RECEIVER -> ReceiverBackdrop(palette)
            ZeroSkin.ECLIPSE -> EclipseBackdrop(palette = palette, isHome = true, isSplash = false)
        }
        Canvas(Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().height(24.dp)) {
            drawSeekTrack(
                skin = skin,
                frame =
                    SeekFrame(
                        fraction = 0.58f,
                        markerStart = 1f,
                        trackHeight = 4.dp.toPx(),
                        thumbRadius = 6.dp.toPx(),
                        accent = palette.gold,
                        palette = palette,
                    ),
                cache = seekPaths,
            )
        }
    }
}

/**
 * No celular em pé o Z fica atrás da lista de músicas, que não tem fundo próprio. No alto ele sumiria
 * atrás dos cartões. Deitado e nas miniaturas não há essa altura, e ele fica no meio.
 */
private fun homeZCenter(
    size: Size,
    span: Float,
): Offset =
    if (size.height > size.width) {
        Offset(size.width * 0.55f, size.height * 0.64f)
    } else {
        Offset(size.width * 0.7f, maxOf(size.height * 0.5f, span * 0.45f))
    }

private val SkyTop = Color(0xFF101B33)
