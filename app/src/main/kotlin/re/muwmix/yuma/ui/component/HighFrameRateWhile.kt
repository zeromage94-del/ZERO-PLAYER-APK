/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.preferredFrameRate
import kotlinx.coroutines.flow.collectLatest

/** The content still fades for a moment after the movement ends. */
private const val HOLD_NANOS = 250_000_000L

/**
 * Keeps the screen at its high refresh rate while [inMotion] is true, and a moment longer.
 *
 * On its own, Compose only asks for it on the frames where a layer changes, so an adaptive screen receives
 * both answers in turns and slows down in the middle of the animation. While a finger drags, for example,
 * there are frames between two touches where nothing moves. Here an empty layer changes on every frame,
 * and with it every frame asks for the same.
 */
@Composable
internal fun HighFrameRateWhile(
    inMotion: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val currentInMotion by rememberUpdatedState(inMotion)
    var isHigh by remember { mutableStateOf(false) }
    var frame by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        snapshotFlow { currentInMotion() }.collectLatest { moving ->
            if (moving) {
                isHigh = true
                while (true) withFrameNanos { frame++ }
            } else if (isHigh) {
                val start = withFrameNanos { it }
                while (withFrameNanos { frame++; it } - start < HOLD_NANOS) Unit
                isHigh = false
            }
        }
    }

    // Out of motion no frame rate is requested at all: asking for Default (NaN) on the box while the
    // spacer kept asking for High (-4) sent both values to ViewRootImpl.setRequestedFrameRate in turns.
    Box(
        modifier = if (isHigh) modifier.preferredFrameRate(FrameRateCategory.High) else modifier,
        propagateMinConstraints = true,
    ) {
        content()
        if (isHigh) {
            // Camada de tela inteira (acima do limiar de área do Android ARR) com deslocamento
            // sub-pixel invisível mantém o voto contínuo em HIGH (-4.0) sem oscilar com NaN.
            Spacer(
                Modifier
                    .fillMaxSize()
                    .preferredFrameRate(FrameRateCategory.High)
                    .graphicsLayer { translationY = (frame and 1) * 0.001f },
            )
        }
    }
}
