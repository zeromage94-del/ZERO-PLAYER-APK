/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.player.player_0.scoped

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/** Springs of the player sheet and of the sheets over it. Quick to answer and without a slow tail. */
internal object SheetMotionSpecs {
    const val DampingRatio = 0.88f
    const val Stiffness = 480f

    /** Opens and closes the player, by tap or after a drag. */
    fun sheet(dampingRatio: Float = DampingRatio): SpringSpec<Float> = spring(dampingRatio, Stiffness)

    /** Opens and closes the queue and the lyrics. A thousandth of their height is under three pixels. */
    val layer: SpringSpec<Float> = spring(DampingRatio, Stiffness, visibilityThreshold = 0.001f)

    /** Small squash of the player when it lands on the mini player. */
    val squash: SpringSpec<Float> = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium, visibilityThreshold = 0.001f)
}

/** The same spring, over once it is [threshold] away: the rest of the way could not be seen. */
internal fun AnimationSpec<Float>.endingWithin(threshold: Float): AnimationSpec<Float> =
    if (this is SpringSpec) spring(dampingRatio, stiffness, threshold) else this

/** The blur behind the mini player is only for the mini player at rest: turning it on costs whole frames. */
internal fun isMiniPlayerBlurAllowed(
    expansionFraction: Float,
    inMotion: Boolean,
): Boolean = !inMotion && expansionFraction < MINI_PLAYER_BLUR_MAX_FRACTION

private const val MINI_PLAYER_BLUR_MAX_FRACTION = 0.08f
