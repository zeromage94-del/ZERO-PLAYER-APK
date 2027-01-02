package re.muwmix.yuma.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.motion.envelope
import re.muwmix.yuma.ui.theme.ZeroMotion

/** O que o desenho de um botão faz ao ser tocado. Cada gesto repete o que o botão quer dizer. */
internal enum class IconGesture {
    /** Vai para a direita e volta: próxima. */
    FORWARD,

    /** Vai para a esquerda e volta: anterior. */
    BACK,

    /** As duas setas trocam de lugar: aleatório. */
    SWAP,

    /** Meia-volta, e o desenho cai em cima dele mesmo: repetir. */
    TURN,
}

@Stable
internal class IconGestureState(
    private val scope: CoroutineScope,
) {
    internal var isStill = false
    private val motion = Animatable(1f)

    /** 0 no toque e 1 em repouso. */
    val progress: Float get() = motion.value

    fun play() {
        if (isStill) return
        scope.launch {
            motion.snapTo(0f)
            motion.animateTo(1f, tween(GESTURE_MS, easing = ZeroMotion.Emphasized))
        }
    }
}

@Composable
internal fun rememberIconGesture(): IconGestureState {
    val scope = rememberCoroutineScope()
    val state = remember(scope) { IconGestureState(scope) }
    state.isStill = LocalAnimationsDisabled.current
    return state
}

internal fun Modifier.iconGesture(
    state: IconGestureState,
    gesture: IconGesture,
): Modifier =
    graphicsLayer {
        val progress = state.progress
        when (gesture) {
            IconGesture.FORWARD -> translationX = Travel.toPx() * envelope(progress)
            IconGesture.BACK -> translationX = -Travel.toPx() * envelope(progress)
            IconGesture.SWAP -> scaleY = cos(2f * PI.toFloat() * progress)
            IconGesture.TURN -> rotationZ = 180f * (progress - 1f)
        }
    }

private val Travel = 7.dp
private const val GESTURE_MS = 420
