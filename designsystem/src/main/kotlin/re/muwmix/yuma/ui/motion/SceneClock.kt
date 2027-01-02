package re.muwmix.yuma.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.theme.ZeroMotion

/** Cenas que se mexem sozinhas: fundo do tema, luz da capa e desenhos de tela vazia. Toque e transição não dependem disto. */
val LocalLiveScenes = staticCompositionLocalOf { true }

@Composable
@ReadOnlyComposable
fun areScenesEnabled(): Boolean = LocalLiveScenes.current && !LocalAnimationsDisabled.current

/**
 * Volta de 0 a 1 em [lapMs], a uns 30 quadros por segundo, seguida de [restMs] sem pedir quadro nenhum.
 * Uma animação contínua faria a tela redesenhar o tempo todo só pelo enfeite. Parado, vale 0.
 */
@Composable
fun rememberSceneLap(
    running: Boolean,
    lapMs: Int,
    restMs: Int,
    isPaused: () -> Boolean = { false },
): FloatState {
    val lap = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val isRunning = running && areScenesEnabled()
    LaunchedEffect(isRunning, lapMs, restMs, lifecycleOwner) {
        if (!isRunning) {
            // Termina a volta depressa em vez de apagar a luz no meio do caminho.
            if (lap.floatValue > 0f) animate(lap.floatValue, 1f, animationSpec = tween(SETTLE_MS, easing = LinearEasing)) { value, _ -> lap.floatValue = value }
            lap.floatValue = 0f
            return@LaunchedEffect
        }
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                var elapsedMs = lap.floatValue * lapMs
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

/**
 * Uma passada só, de 0 a 1, quando [trigger] muda e [plays] aceita o valor novo. Em repouso vale 0.
 * A primeira composição não conta: a tela não pode estourar só por ter sido aberta.
 */
@Composable
fun <T> rememberSceneBurst(
    trigger: T,
    durationMs: Int,
    plays: (T) -> Boolean = { true },
): FloatState {
    val burst = remember { mutableFloatStateOf(0f) }
    val seen = remember { Seen(trigger) }
    val isEnabled = areScenesEnabled()
    LaunchedEffect(trigger) {
        val isNew = seen.value != trigger
        seen.value = trigger
        burst.floatValue = 0f
        if (!isNew || !isEnabled || !plays(trigger)) return@LaunchedEffect
        animate(0f, 1f, animationSpec = tween(durationMs, easing = LinearEasing)) { value, _ -> burst.floatValue = value }
        burst.floatValue = 0f
    }
    return burst
}

/** Conteúdo novo no mesmo lugar, como o nome da próxima música: entra deslizando de leve. */
@Composable
fun Modifier.enterOnChange(
    key: Any?,
    from: Dp = 18.dp,
): Modifier {
    val isInstant = LocalAnimationsDisabled.current
    val seen = remember { Seen(key) }
    // Já nasce apagado na composição em que muda: num efeito, o texto novo piscaria inteiro por um quadro.
    val shown = remember(key) { Animatable(if (seen.value == key || isInstant) 1f else 0f) }
    LaunchedEffect(shown) {
        seen.value = key
        shown.animateTo(1f, ZeroMotion.wide())
    }
    return graphicsLayer {
        alpha = shown.value
        translationX = (1f - shown.value) * from.toPx()
    }
}

private class Seen<T>(
    var value: T,
)

private const val FRAME_MS = 24L
private const val MAX_STEP_MS = 100f
private const val SETTLE_MS = 300
