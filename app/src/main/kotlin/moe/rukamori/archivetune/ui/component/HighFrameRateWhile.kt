/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.preferredFrameRate

/**
 * Keeps the screen at its high refresh rate while [inMotion] is true.
 *
 * On its own, Compose only asks for it on the frames where something changes place or size. The frames
 * that change just the opacity, the scale or the drawing ask for nothing, so an adaptive screen receives
 * both answers in turns and slows down in the middle of the animation. Here every frame asks for the same.
 */
@Composable
internal fun HighFrameRateWhile(
    inMotion: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val currentInMotion by rememberUpdatedState(inMotion)
    val isMoving by remember { derivedStateOf { currentInMotion() } }
    Box(
        modifier = modifier.preferredFrameRate(if (isMoving) FrameRateCategory.High else FrameRateCategory.Default),
        propagateMinConstraints = true,
    ) {
        content()
    }
}
