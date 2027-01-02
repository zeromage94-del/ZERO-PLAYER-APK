package re.muwmix.yuma.ui.motion

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/** O Z do app (`about_splash`) como linha contínua, com o centro em 0 e a largura valendo cerca de 1. */
object ZeroMark {
    val outline: List<Offset> =
        listOf(
            224f to 176f, 832f to 176f, 832f to 280f, 408f to 744f, 800f to 744f,
            800f to 848f, 192f to 848f, 192f to 744f, 616f to 280f, 256f to 280f,
        ).map { (x, y) -> Offset((x - CENTER) / SPAN, (y - CENTER) / SPAN) }

    /** Distância percorrida até o começo de cada lado, com o contorno inteiro valendo 1. */
    private val starts: FloatArray =
        FloatArray(outline.size + 1).also { starts ->
            outline.forEachIndexed { index, from ->
                val to = outline[(index + 1) % outline.size]
                starts[index + 1] = starts[index] + hypot(to.x - from.x, to.y - from.y)
            }
            val total = starts.last()
            for (index in starts.indices) starts[index] /= total
        }

    /** Ponto do contorno em [fraction]. Passa de 1 e de 0 sem parar: o contorno é fechado. */
    fun pointAt(fraction: Float): Offset {
        val position = fraction - floor(fraction)
        var side = 0
        while (side < outline.lastIndex && starts[side + 1] < position) side++
        val from = outline[side]
        val to = outline[(side + 1) % outline.size]
        val length = starts[side + 1] - starts[side]
        return from + (to - from) * ((position - starts[side]) / length).coerceIn(0f, 1f)
    }

    private const val CENTER = 512f
    private const val SPAN = 672f
}

/** Ponto na circunferência. Ângulo em graus, com 0 no alto. */
fun pointOnRing(
    center: Offset,
    radius: Float,
    degrees: Float,
): Offset {
    val radians = (degrees - 90f) * PI.toFloat() / 180f
    return center + Offset(cos(radians), sin(radians)) * radius
}

/** Sobe e desce uma vez: 0 nas pontas e 1 no meio. É o que faz uma luz entrar e sair sem corte. */
fun envelope(lap: Float): Float = sin(lap.coerceIn(0f, 1f) * PI.toFloat())

/** Brilho de cada peça enquanto a luz dá a volta: 1 onde ela está, com um rastro curto atrás. */
internal fun ringLight(
    index: Int,
    count: Int,
    lap: Float,
): Float {
    val distance = abs(index / count.toFloat() - lap % 1f)
    val around = if (distance > 0.5f) 1f - distance else distance
    val strength = (1f - around / 0.3f).coerceAtLeast(0f)
    return strength * strength
}
