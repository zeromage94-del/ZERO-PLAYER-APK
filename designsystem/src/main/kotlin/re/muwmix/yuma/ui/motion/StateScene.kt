package re.muwmix.yuma.ui.motion

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.zeroShape

/** Desenho de uma tela vazia ou com erro: o ícone no meio e, em volta dele, uma cena pequena do tema. */
@Composable
internal fun StateScene(
    @DrawableRes iconRes: Int,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val skin = LocalZeroSkin.current
    val accent = if (isError) colors.error else colors.primary
    val line = colors.outlineVariant
    val lap = rememberSceneLap(running = !isError, lapMs = 5_200, restMs = 1_400)
    val isStill = LocalAnimationsDisabled.current
    val shake = remember { Animatable(0f) }
    LaunchedEffect(isError, isStill) {
        if (!isError || isStill) return@LaunchedEffect
        // O erro se apresenta uma vez, com um não de cabeça, e fica quieto.
        shake.animateTo(
            0f,
            keyframes {
                durationMillis = 420
                0f at 0
                -1f at 80
                0.8f at 170
                -0.5f at 260
                0.25f at 340
            },
        )
    }
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(SceneSize)) {
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val plate = cutPlate(size, size.minDimension * 0.44f)
                onDrawBehind {
                    when (skin) {
                        ZeroSkin.CONSTELLATION -> drawOrbitStars(lap.floatValue, accent, line)
                        ZeroSkin.OVERCLOCK -> drawPlateLights(plate, lap.floatValue, accent, line)
                        ZeroSkin.RECEIVER -> drawSearchingDial(lap.floatValue, accent, line)
                        ZeroSkin.ECLIPSE -> drawBreathingCorona(lap.floatValue, accent)
                        ZeroSkin.ZERO, null -> drawOrbitLight(lap.floatValue, accent, line)
                    }
                }
            },
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .graphicsLayer {
                        translationY = -3.dp.toPx() * sin(lap.floatValue * 2f * PI.toFloat())
                        translationX = 7.dp.toPx() * shake.value
                    }.size(BadgeSize)
                    .background(
                        color = if (isError) colors.errorContainer else colors.surfaceContainerHigh,
                        shape = if (skin == ZeroSkin.OVERCLOCK) zeroShape(ZeroRadius.Sheet) else CircleShape,
                    ),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (isError) colors.onErrorContainer else colors.onSurface,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

/** ZERO: dois aros finos e uma luz dourada que dá a volta no de fora. */
private fun DrawScope.drawOrbitLight(
    lap: Float,
    accent: Color,
    line: Color,
) {
    val outer = size.minDimension * 0.47f
    val thin = Stroke(1.dp.toPx())
    drawCircle(line, outer, style = thin, alpha = 0.9f)
    drawCircle(line, size.minDimension * 0.385f, style = thin, alpha = 0.5f)
    val shown = envelope(lap)
    drawRingComet(center, outer, head = lap * 540f, tail = 110f, color = accent, stroke = Stroke(2.dp.toPx()), alpha = shown)
    if (shown > 0f) drawSoftGlow(pointOnRing(center, outer, lap * 540f), 7.dp.toPx(), accent, alpha = shown)
}

/** Constelação: as estrelas em volta se ligam uma a uma. */
private fun DrawScope.drawOrbitStars(
    lap: Float,
    accent: Color,
    line: Color,
) {
    val count = OrbitStars.size
    for (index in 0 until count) {
        val star = OrbitStars[index]
        val next = OrbitStars[(index + 1) % count]
        val from = pointOnRing(center, size.minDimension * star.y, star.x)
        val to = pointOnRing(center, size.minDimension * next.y, next.x)
        val light = ringLight(index, count, lap) * envelope(lap)
        drawLine(line, from, to, 1.dp.toPx(), StrokeCap.Round)
        if (light > 0f) drawLine(accent, from, to, 1.5.dp.toPx(), StrokeCap.Round, alpha = light)
        drawFourPointStar(from, (4f + index % 3 * 1.5f + 4f * light).dp.toPx(), accent, alpha = 0.55f + 0.45f * light)
    }
}

/** Overclock: chapa cortada com os LEDs correndo pela borda. */
private fun DrawScope.drawPlateLights(
    plate: Path,
    lap: Float,
    accent: Color,
    line: Color,
) {
    drawPath(plate, line, style = Stroke(1.dp.toPx()))
    val half = size.minDimension * 0.44f
    for (index in 0 until PLATE_LIGHTS) {
        val side = index / (PLATE_LIGHTS / 2)
        val fraction = (index % (PLATE_LIGHTS / 2) + 0.5f) / (PLATE_LIGHTS / 2)
        val x = center.x + half * (if (side == 0) -0.52f + 1.04f * fraction else 0.52f - 1.04f * fraction)
        val y = if (side == 0) center.y - half else center.y + half
        val light = ringLight(index, PLATE_LIGHTS, lap * 2f) * envelope(lap)
        drawLine(
            color = accent,
            start = Offset(x - 3.dp.toPx(), y),
            end = Offset(x + 3.dp.toPx(), y),
            strokeWidth = 3.dp.toPx(),
            alpha = 0.25f + 0.75f * light,
        )
    }
}

/** Receiver: o ponteiro procura uma estação de ponta a ponta do mostrador. */
private fun DrawScope.drawSearchingDial(
    lap: Float,
    accent: Color,
    line: Color,
) {
    val radius = size.minDimension * 0.47f
    for (tick in 0..DIAL_TICKS) {
        val angle = -DIAL_HALF + 2f * DIAL_HALF * tick / DIAL_TICKS
        val inner = if (tick % 4 == 0) 0.88f else 0.94f
        drawLine(line, pointOnRing(center, radius * inner, angle), pointOnRing(center, radius, angle), 1.5.dp.toPx(), StrokeCap.Round)
    }
    val angle = DIAL_HALF * 0.9f * sin(lap * 2f * PI.toFloat())
    drawSoftGlow(pointOnRing(center, radius * 0.94f, angle), 9.dp.toPx(), accent, alpha = 0.9f)
    drawLine(accent, pointOnRing(center, radius * 0.8f, angle), pointOnRing(center, radius * 1.03f, angle), 2.5.dp.toPx(), StrokeCap.Round)
}

/** Eclipse: a coroa respira em volta do disco. */
private fun DrawScope.drawBreathingCorona(
    lap: Float,
    accent: Color,
) {
    val breath = envelope(lap)
    val radius = size.minDimension * (0.35f + 0.02f * breath)
    drawCircle(accent, radius + 9.dp.toPx(), style = Stroke(16.dp.toPx()), alpha = 0.07f + 0.07f * breath)
    drawCircle(accent, radius + 4.dp.toPx(), style = Stroke(7.dp.toPx()), alpha = 0.14f + 0.14f * breath)
    drawCircle(accent, radius, style = Stroke(1.5.dp.toPx()), alpha = 0.85f)
}

private fun cutPlate(
    size: Size,
    half: Float,
): Path {
    val cut = half * 0.38f
    val left = size.width / 2f - half
    val right = size.width / 2f + half
    val top = size.height / 2f - half
    val bottom = size.height / 2f + half
    return Path().apply {
        moveTo(left, top)
        lineTo(right - cut, top)
        lineTo(right, top + cut)
        lineTo(right, bottom)
        lineTo(left + cut, bottom)
        lineTo(left, bottom - cut)
        close()
    }
}

private val SceneSize = 136.dp
private val BadgeSize = 80.dp

/** Ângulo em graus e distância do centro, em fração da cena. */
private val OrbitStars =
    listOf(
        Offset(8f, 0.44f),
        Offset(58f, 0.48f),
        Offset(112f, 0.42f),
        Offset(160f, 0.47f),
        Offset(214f, 0.43f),
        Offset(262f, 0.48f),
        Offset(314f, 0.42f),
    )
private const val PLATE_LIGHTS = 12
private const val DIAL_TICKS = 24
private const val DIAL_HALF = 78f
