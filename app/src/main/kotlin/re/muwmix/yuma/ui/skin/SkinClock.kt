package re.muwmix.yuma.ui.skin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** Avisa o fundo do tema que uma lista está rolando: a tela já redesenha por ela, e o céu espera. */
@Stable
class ScrollPause {
    private var lastScrollNanos = 0L

    val connection =
        object : NestedScrollConnection {
            override fun onPreScroll(
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                lastScrollNanos = System.nanoTime()
                return Offset.Zero
            }
        }

    val isScrolling: Boolean get() = System.nanoTime() - lastScrollNanos < SCROLL_SETTLE_NANOS
}

/**
 * Volta de 0 a 1 em [lapMs], a uns 30 quadros por segundo, seguida de [restMs] sem pedir quadro nenhum.
 * Uma animação contínua faria a tela redesenhar o tempo todo só pelo enfeite. Parado, vale 0.
 */
@Composable
internal fun rememberSkinLap(
    running: Boolean,
    lapMs: Int,
    restMs: Int,
    isPaused: () -> Boolean = { false },
): FloatState {
    val lap = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(running, lapMs, restMs, lifecycleOwner) {
        lap.floatValue = 0f
        if (!running) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                var elapsedMs = 0f
                var last = withFrameNanos { it }
                while (elapsedMs < lapMs) {
                    delay(FRAME_MS)
                    val now = withFrameNanos { it }
                    if (!isPaused()) {
                        elapsedMs += ((now - last) / 1_000_000f).coerceAtMost(MAX_STEP_MS)
                        lap.floatValue = (elapsedMs / lapMs).coerceAtMost(1f)
                    }
                    last = now
                }
                lap.floatValue = 0f
                if (restMs > 0) delay(restMs.toLong())
            }
        }
    }
    return lap
}

private const val FRAME_MS = 24L
private const val MAX_STEP_MS = 100f
private const val SCROLL_SETTLE_NANOS = 400_000_000L
