package re.muwmix.yuma.ui.skin

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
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
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.motion.drawZComet
import re.muwmix.yuma.ui.motion.envelope
import re.muwmix.yuma.ui.motion.rememberSceneBurst
import re.muwmix.yuma.ui.motion.rememberSceneLap
import re.muwmix.yuma.ui.theme.ZeroMotion
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.zeroPalette

/**
 * Fundo do tema, atrás de todas as telas. [isHome] mostra a peça principal, que nas outras telas
 * disputaria a leitura, e [isSplash] é a abertura, quando ainda não há conteúdo por cima.
 *
 * O fundo acorda com a música e adormece na pausa. [trackKey] muda a cada faixa.
 */
@Composable
internal fun SkinBackdrop(
    skin: ZeroSkin,
    isHome: Boolean,
    isSplash: Boolean,
    isObscured: Boolean,
    isPlaying: Boolean,
    trackKey: String?,
    scrollPause: ScrollPause,
    modifier: Modifier = Modifier,
) {
    val palette = zeroPalette()
    // No preto puro o usuário pediu fundo preto: o desenho fica, os degradês saem.
    val surface = MaterialTheme.colorScheme.surface
    val scene =
        rememberSkinScene(
            isPlaying = isPlaying,
            isVisible = !isObscured && !isSplash,
            trackKey = trackKey,
            scrollPause = scrollPause,
        )
    Box(modifier.fillMaxSize().clipToBounds()) {
        when (skin) {
            ZeroSkin.ZERO -> ZeroBackdrop(palette = palette, surface = surface, isHome = isHome, scene = scene)
            ZeroSkin.CONSTELLATION ->
                ConstellationBackdrop(
                    surface = surface,
                    isHome = isHome,
                    // Atrás de textos o céu é mais fraco: uma estrela acesa ao lado de uma letra parece pontuação.
                    starAlpha = if (isSplash) 0.9f else 0.5f,
                    scene = scene,
                )
            ZeroSkin.OVERCLOCK -> OverclockBackdrop(palette = palette, surface = surface, isHome = isHome, scene = scene)
            ZeroSkin.RECEIVER -> ReceiverBackdrop(palette, scene)
            ZeroSkin.ECLIPSE -> EclipseBackdrop(palette = palette, isHome = isHome, isSplash = isSplash, scene = scene)
        }
    }
}

/** O que faz um fundo se mexer. Tudo aqui é lido só no desenho. */
@Stable
internal class SkinScene(
    /** Volta da luz do tema, de 0 a 1. Em 0 ela está apagada. */
    val lap: FloatState,
    /** 0 com a música parada e 1 com ela tocando, com a subida lenta de uma válvula. */
    val energy: FloatState,
    /** Passada única ao trocar de faixa. */
    val sweep: FloatState,
    /** Passada única ao começar a tocar. */
    val ignition: FloatState,
    val scrollPause: ScrollPause,
)

@Composable
internal fun rememberSkinScene(
    isPlaying: Boolean,
    isVisible: Boolean,
    trackKey: String?,
    scrollPause: ScrollPause = remember { ScrollPause() },
): SkinScene {
    val lap =
        rememberSceneLap(
            running = isPlaying && isVisible,
            lapMs = SCENE_LAP_MS,
            restMs = SCENE_REST_MS,
            isPaused = { scrollPause.isScrolling },
        )
    val energy = remember { mutableFloatStateOf(if (isPlaying) 1f else 0f) }
    val isInstant = LocalAnimationsDisabled.current || !isVisible
    LaunchedEffect(isPlaying, isInstant) {
        val target = if (isPlaying) 1f else 0f
        if (isInstant) {
            energy.floatValue = target
        } else {
            animate(energy.floatValue, target, animationSpec = tween(ZeroMotion.WakeMs, easing = FastOutSlowInEasing)) { value, _ ->
                energy.floatValue = value
            }
        }
    }
    val sweep = rememberSceneBurst(trigger = trackKey, durationMs = SWEEP_MS, plays = { it != null && isVisible })
    val ignition = rememberSceneBurst(trigger = isPlaying, durationMs = IGNITION_MS, plays = { it && isVisible })
    return remember(lap, energy, sweep, ignition, scrollPause) { SkinScene(lap, energy, sweep, ignition, scrollPause) }
}

/** Luz fraca no topo e o Z riscado no grafite. O dourado só acende com a música, que é o que ele marca no app. */
@Composable
private fun ZeroBackdrop(
    palette: ZeroPalette,
    surface: Color,
    isHome: Boolean,
    scene: SkinScene,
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
            val strength = if (surface.luminance() > 0.5f) 0.32f else 0.6f
            val engraving = zEngraving(center = center, span = span, color = palette.outline.copy(alpha = strength))
            val line = 1.5.dp.toPx()
            onDrawBehind {
                drawRect(light)
                if (isHome) engraving.forEach { edge -> drawLine(edge.brush, edge.from, edge.to, line) }
            }
        },
    )
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawWithCache {
            val unit = minOf(size.width, size.height)
            val corner = Offset(size.width * 0.9f, 0f)
            val warmth =
                Brush.radialGradient(
                    listOf(palette.gold.copy(alpha = 0.13f), Color.Transparent),
                    center = corner,
                    radius = unit * 0.95f,
                )
            val span = unit * if (size.height > size.width) 0.92f else 0.74f
            val center = homeZCenter(size, span)
            onDrawBehind {
                val energy = scene.energy.floatValue
                if (energy > 0f && surface != Color.Black) drawCircle(warmth, unit * 0.95f, corner, alpha = energy)
                if (!isHome) return@onDrawBehind
                val lap = scene.lap.floatValue
                drawZComet(
                    center = center,
                    span = span,
                    head = lap * 1.4f,
                    tail = 0.26f,
                    color = palette.gold,
                    width = 2.dp.toPx(),
                    alpha = 0.6f * envelope(lap),
                )
            }
        },
    )
}

@Composable
private fun ConstellationBackdrop(
    surface: Color,
    isHome: Boolean,
    starAlpha: Float,
    scene: SkinScene,
) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val sky = Brush.verticalGradient(0f to SkyTop, 0.55f to surface)
            onDrawBehind { if (surface != Color.Black) drawRect(sky) }
        },
    )
    // As estrelas ficam longe: andam uma fração do que a lista anda. Só a posição da camada muda, sem redesenho.
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = parallaxOffset(scene.scrollPause.distance, size.height, STAR_DEPTH) }
            .drawWithCache {
                val stars = starBatches(size, density)
                onDrawBehind {
                    drawStars(stars, alpha = starAlpha)
                    translate(top = size.height) { drawStars(stars, alpha = starAlpha) }
                }
            },
    )
    // Camada própria: a cada quadro só ela é gravada de novo, e o céu acima continua pronto.
    val flights = remember { intArrayOf(0) }
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val lap = scene.lap.floatValue
            drawTwinkles(lap = lap, alpha = starAlpha)
            if (lap == 0f) flights[0]++
            drawShootingStar(lap, seed = flights[0], alpha = 0.9f)
            if (isHome) {
                val span = minOf(size.width, size.height) * if (size.height > size.width) 0.86f else 0.74f
                drawZConstellation(
                    center = homeZCenter(size, span),
                    span = span,
                    color = WarmStar,
                    alpha = 0.24f + 0.08f * scene.energy.floatValue,
                    lap = lap,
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
    scene: SkinScene,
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
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawWithCache {
            val unit = minOf(size.width, size.height)
            val stripe = slashPath(size, left = size.width + unit * 0.125f, width = 5.dp.toPx())
            val plate = slashPath(size, left = size.width - unit * 0.38f, width = unit * 0.21f)
            val reach = size.height * 0.24f
            val hot = lightPulse(palette.goldStrong, reach)
            val cold = lightPulse(palette.gold.copy(alpha = 0.2f), reach)
            onDrawBehind {
                val lap = scene.lap.floatValue
                drawSlashPulse(plate, cold, reach, lap = (lap * 1.25f).coerceAtMost(1f), alpha = 1f)
                if (isHome) drawSlashPulse(stripe, hot, reach, lap = ((lap - 0.2f) * 1.25f).coerceIn(0f, 1f), alpha = 1f)
                drawSlashSweep(scene.sweep.floatValue, palette)
            }
        },
    )
}

private fun lightPulse(
    color: Color,
    reach: Float,
) = Brush.verticalGradient(0f to color.copy(alpha = 0f), 0.8f to color, 1f to color.copy(alpha = 0f), startY = 0f, endY = reach)

/** Luz do mostrador vazando pelo topo do vidro preto. Ela esquenta devagar, como uma válvula, e esfria na pausa. */
@Composable
internal fun ReceiverBackdrop(
    palette: ZeroPalette,
    scene: SkinScene,
    modifier: Modifier = Modifier,
) {
    Spacer(
        modifier.fillMaxSize().graphicsLayer().drawWithCache {
            val radius = minOf(size.width, size.height) * 0.95f
            val center = Offset(size.width / 2f, 0f)
            val light =
                Brush.radialGradient(
                    0f to palette.gold.copy(alpha = 0.36f),
                    0.3f to palette.gold.copy(alpha = 0.15f),
                    1f to Color.Transparent,
                    center = center,
                    radius = radius,
                )
            onDrawBehind {
                val warmth = tubeWarmth(scene.energy.floatValue)
                val breath = 0.07f * sin(scene.lap.floatValue * 4f * PI.toFloat())
                scale(scaleX = 1f, scaleY = 0.36f + 0.08f * warmth, pivot = center) {
                    drawCircle(light, radius, center, alpha = (RESTING_TUBE + (1f - RESTING_TUBE) * warmth + breath).coerceIn(0f, 1f))
                }
            }
        },
    )
}

/** Brilho da válvula enquanto esquenta: sobe com duas falhas curtas, e em 0 e em 1 fica firme. */
internal fun tubeWarmth(energy: Float): Float {
    val heat = energy.coerceIn(0f, 1f)
    return heat * (1f - 0.5f * (1f - heat) * abs(sin(heat * 9f)))
}

@Composable
private fun EclipseBackdrop(
    palette: ZeroPalette,
    isHome: Boolean,
    isSplash: Boolean,
    scene: SkinScene,
) {
    val animationsDisabled = LocalAnimationsDisabled.current
    val splash by animateFloatAsState(
        targetValue = if (isSplash) 1f else 0f,
        animationSpec = if (animationsDisabled) snap() else tween(500),
        label = "EclipseSplash",
    )
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawWithCache {
            val unit = minOf(size.width, size.height)
            val opening = Corona(Offset(size.width / 2f, size.height / 2f), unit * 0.42f, palette)
            val corner = Corona(Offset(size.width * 0.98f, 0f), unit * 0.36f, palette)
            onDrawBehind {
                if (splash > 0f) opening.draw(this, splash)
                if (isHome) {
                    corner.draw(
                        scope = this,
                        alpha = (0.55f + 0.35f * scene.energy.floatValue) * (1f - splash),
                        breath = envelope((scene.lap.floatValue * 2f) % 1f),
                        diamond = scene.ignition.floatValue,
                    )
                }
            }
        },
    )
}

/** Miniatura do tema para a tela de escolha: o fundo do Início e a barra de tempo. Com [isAnimated] ela toca. */
@Composable
internal fun SkinPreview(
    skin: ZeroSkin,
    modifier: Modifier = Modifier,
    isAnimated: Boolean = false,
) {
    val palette = skin.palette
    val scene = rememberSkinScene(isPlaying = isAnimated, isVisible = true, trackKey = null)
    val seekPaths = remember(skin) { SeekPathCache() }
    Box(modifier.background(palette.base).clipToBounds()) {
        when (skin) {
            ZeroSkin.ZERO -> ZeroBackdrop(palette = palette, surface = palette.base, isHome = true, scene = scene)
            ZeroSkin.CONSTELLATION ->
                ConstellationBackdrop(
                    surface = palette.base,
                    isHome = true,
                    starAlpha = 0.9f,
                    scene = scene,
                )
            ZeroSkin.OVERCLOCK -> OverclockBackdrop(palette = palette, surface = palette.base, isHome = true, scene = scene)
            ZeroSkin.RECEIVER -> ReceiverBackdrop(palette, scene)
            ZeroSkin.ECLIPSE -> EclipseBackdrop(palette = palette, isHome = true, isSplash = false, scene = scene)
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
private const val SCENE_LAP_MS = 5_600
private const val SCENE_REST_MS = 3_800
private const val SWEEP_MS = 900
private const val IGNITION_MS = 1_200
private const val STAR_DEPTH = 0.07f

/** Brilho da válvula com a música parada. Apagada de todo, a tela pareceria desligada. */
private const val RESTING_TUBE = 0.5f
