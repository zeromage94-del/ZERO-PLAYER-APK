package re.muwmix.yuma.ui.skin

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.random.Random
import re.muwmix.yuma.ui.scaffold.smoothstep

/** Vértices do Z do app (`about_splash`), com o centro em 0 e a largura do desenho valendo cerca de 1. */
internal val ZLogoOutline: List<Offset> =
    listOf(
        224f to 176f, 832f to 176f, 832f to 280f, 408f to 744f, 800f to 744f,
        800f to 848f, 192f to 848f, 192f to 744f, 616f to 280f, 256f to 280f,
    ).map { (x, y) -> Offset((x - LOGO_CENTER) / LOGO_SPAN, (y - LOGO_CENTER) / LOGO_SPAN) }

/** As mesmas 28 estrelas da abertura, espalhadas a passos iguais pelo contorno do Z. */
internal val ZLogoStars: List<Offset> = samplePolygon(ZLogoOutline, count = 28)

internal fun samplePolygon(
    vertices: List<Offset>,
    count: Int,
): List<Offset> {
    val lengths = vertices.indices.map { i -> distance(vertices[i], vertices[(i + 1) % vertices.size]) }
    val step = lengths.sum() / count
    return List(count) { index ->
        var remaining = step * index
        var side = 0
        while (side < vertices.lastIndex && remaining > lengths[side]) {
            remaining -= lengths[side]
            side++
        }
        val from = vertices[side]
        val to = vertices[(side + 1) % vertices.size]
        from + (to - from) * (remaining / lengths[side]).coerceIn(0f, 1f)
    }
}

/** Quanto o Z aparece em cada ponto. Do lado esquerdo ele quase some, porque ali passam os títulos das seções. */
internal fun zVisibility(vertex: Offset): Float = Z_FADED + (1f - Z_FADED) * smoothstep(-0.2f, 0.25f, vertex.x)

/** Força do brilho que percorre o Z: 1 na estrela por onde ele passa e 0 longe dela. [lap] vai de 0 a 1. */
internal fun waveStrength(
    index: Int,
    count: Int,
    lap: Float,
): Float {
    val distance = abs((index + 0.5f) / count - lap)
    val around = if (distance > 0.5f) 1f - distance else distance
    val strength = (1f - around / WAVE_WIDTH).coerceAtLeast(0f)
    return strength * strength
}

@Immutable
internal class Star(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    val alpha: Float,
    val isWarm: Boolean,
    val isTwinkling: Boolean,
)

/** Céu fixo: a semente não muda, então as estrelas ficam no mesmo lugar em toda abertura do app. */
internal val StarField: List<Star> =
    Random(STAR_SEED).let { random ->
        List(STAR_COUNT) { index ->
            val size = random.nextFloat()
            Star(
                x = random.nextFloat(),
                y = random.nextFloat().pow(1.3f),
                radiusDp = 0.4f + size * size * size * 1.3f,
                alpha = 0.25f + random.nextFloat() * 0.6f,
                isWarm = random.nextFloat() < 0.25f,
                isTwinkling = index % TWINKLE_EVERY == 0,
            )
        }
    }

/** Barra de tempo da Constelação: posição na faixa e desvio vertical, de -1 a 1, de cada estrela. */
internal val SeekStars: List<Offset> =
    listOf(
        Offset(0f, 0.15f),
        Offset(0.1f, -0.7f),
        Offset(0.19f, 0.35f),
        Offset(0.31f, -0.25f),
        Offset(0.42f, 0.75f),
        Offset(0.55f, -0.45f),
        Offset(0.64f, 0.3f),
        Offset(0.78f, -0.8f),
        Offset(0.89f, 0.45f),
        Offset(1f, -0.1f),
    )

/** Altura do fio da constelação em [fraction], no mesmo intervalo de -1 a 1. */
internal fun seekWireHeight(fraction: Float): Float {
    val position = fraction.coerceIn(0f, 1f)
    val next = SeekStars.indexOfFirst { it.x >= position }.coerceAtLeast(1)
    val from = SeekStars[next - 1]
    val to = SeekStars[next]
    return from.y + (to.y - from.y) * ((position - from.x) / (to.x - from.x))
}

private fun distance(
    a: Offset,
    b: Offset,
): Float = hypot(b.x - a.x, b.y - a.y)

private const val Z_FADED = 0.18f
private const val LOGO_CENTER = 512f
private const val LOGO_SPAN = 672f
private const val WAVE_WIDTH = 0.12f
private const val STAR_SEED = 77
private const val STAR_COUNT = 150
private const val TWINKLE_EVERY = 12
