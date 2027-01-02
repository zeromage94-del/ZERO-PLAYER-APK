package re.muwmix.yuma.ui.skin

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource

/** Conta ao fundo do tema o que a lista faz: enquanto ela rola as luzes esperam, e o céu acompanha de longe. */
@Stable
class ScrollPause {
    private var lastScrollNanos = 0L
    private val travelled = mutableFloatStateOf(0f)

    val connection =
        object : NestedScrollConnection {
            override fun onPreScroll(
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                lastScrollNanos = System.nanoTime()
                return Offset.Zero
            }

            // Só o que a lista andou de verdade: no fim dela o dedo continua e o céu tem de parar.
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                travelled.floatValue += consumed.y
                return Offset.Zero
            }
        }

    val isScrolling: Boolean get() = System.nanoTime() - lastScrollNanos < SCROLL_SETTLE_NANOS

    /** Quanto já rolou, em pixels: negativo para baixo na lista. Leia só no desenho. */
    val distance: Float get() = travelled.floatValue
}

/** Deslocamento de uma camada distante, entre -[height] e 0. Ela se repete, então o céu nunca acaba. */
internal fun parallaxOffset(
    distance: Float,
    height: Float,
    depth: Float,
): Float {
    if (height <= 0f) return 0f
    val shift = (distance * depth) % height
    return if (shift > 0f) shift - height else shift
}

private const val SCROLL_SETTLE_NANOS = 400_000_000L
