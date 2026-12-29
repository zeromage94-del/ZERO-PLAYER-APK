package re.muwmix.yuma.ui.skin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.sin
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.QualityTier
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.zeroShape

/**
 * Posição do ponteiro para o formato que toca de verdade: 0 é 16/44 e 1 é 24/192. Com perda, ou
 * enquanto o formato não foi confirmado, ele descansa antes do começo da escala.
 */
internal fun qualityMeterPosition(quality: AudioQuality?): Float =
    when (quality?.tier) {
        null, QualityTier.LOSSY -> METER_REST
        QualityTier.LOSSLESS -> 0f
        QualityTier.HIGH_RES ->
            if (quality.sampleRateHz <= 0) {
                METER_24_48
            } else {
                (METER_24_48 * (1f + log2(quality.sampleRateHz / 48_000f))).coerceIn(METER_24_48 * 0.8f, 1f)
            }
    }

/** Mostrador do tema Receiver. É enfeite para o leitor de tela: o selo logo abaixo já diz o formato por extenso. */
@Composable
internal fun QualityMeter(
    quality: AudioQuality?,
    palette: ZeroPalette,
    modifier: Modifier = Modifier,
) {
    val animationsDisabled = LocalAnimationsDisabled.current
    val needle by animateFloatAsState(
        targetValue = qualityMeterPosition(quality),
        animationSpec = if (animationsDisabled) snap() else spring(dampingRatio = 0.45f, stiffness = 60f),
        label = "QualityNeedle",
    )
    val measurer = rememberTextMeasurer()
    val labelStyle =
        TextStyle(
            color = palette.text,
            fontFamily = LocalArchiveTuneFontFamily.current,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    val shape = zeroShape(ZeroRadius.Medium)
    Spacer(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(GlassTop, GlassBottom)))
            .border(1.dp, palette.line, shape)
            .drawWithCache {
                val labels = MeterLabels.map { measurer.measure(it, labelStyle) }
                val dial = Dial(size)
                val light =
                    Brush.radialGradient(
                        listOf(palette.gold.copy(alpha = 0.34f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height * 1.1f),
                        radius = size.width * 0.55f,
                    )
                onDrawBehind {
                    drawRect(light)
                    drawArc(
                        color = palette.goldStrong,
                        startAngle = dial.degrees(0f),
                        sweepAngle = dial.degrees(1f) - dial.degrees(0f),
                        useCenter = false,
                        topLeft = dial.center - Offset(dial.radius, dial.radius),
                        size = Size(dial.radius * 2f, dial.radius * 2f),
                        style = Stroke(1.5.dp.toPx()),
                    )
                    for (tick in 0..METER_TICKS) {
                        val position = tick / METER_TICKS.toFloat()
                        val length = (if (tick % (METER_TICKS / 3) == 0) 9.dp else 4.dp).toPx()
                        drawLine(palette.goldStrong, dial.at(position), dial.at(position, length), 1.5.dp.toPx())
                    }
                    labels.forEachIndexed { index, label ->
                        val anchor = dial.at(index / 3f, 18.dp.toPx())
                        drawText(label, topLeft = anchor - Offset(label.size.width / 2f, label.size.height / 2f))
                    }
                }
            }
            // O ponteiro fica numa camada só dele: a escala não é desenhada de novo enquanto ele balança.
            .graphicsLayer()
            .drawBehind {
                val dial = Dial(size)
                drawLine(NeedleColor, dial.at(needle, -size.height * 0.7f), dial.at(needle, 7.dp.toPx()), 2.dp.toPx())
            },
    )
}

/** Arco com o centro bem abaixo do vidro, como num medidor de verdade. */
private class Dial(
    size: Size,
) {
    // A curva acompanha a largura do vidro: a escala inteira cabe em qualquer tela.
    private val halfChord = size.width * 0.37f
    private val rise = size.height * 0.26f
    val radius = (halfChord * halfChord + rise * rise) / (2f * rise)
    val center = Offset(size.width / 2f, size.height * 0.42f + radius)
    private val sweep = 2f * asin(halfChord / radius)

    private fun radians(position: Float) = -PI.toFloat() / 2f + (position - 0.5f) * sweep

    fun degrees(position: Float) = radians(position) * 180f / PI.toFloat()

    fun at(
        position: Float,
        outward: Float = 0f,
    ): Offset {
        val angle = radians(position)
        return center + Offset(cos(angle), sin(angle)) * (radius + outward)
    }
}

internal const val METER_REST = -0.07f
internal const val METER_24_48 = 1f / 3f
private const val METER_TICKS = 24
private val MeterLabels = listOf("16/44", "24/48", "24/96", "24/192")
private val GlassTop = Color(0xFF0B3A4C)
private val GlassBottom = Color(0xFF06161D)
private val NeedleColor = Color(0xFFFF6A4D)
