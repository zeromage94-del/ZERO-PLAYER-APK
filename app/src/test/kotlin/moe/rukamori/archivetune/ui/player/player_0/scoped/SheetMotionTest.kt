package moe.rukamori.archivetune.ui.player.player_0.scoped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val COLLAPSED_Y = 2_200f
private const val FRAME_NANOS = 8_333_333L

@OptIn(ExperimentalCoroutinesApi::class)
class SheetMotionTest {
    private fun closing(spec: AnimationSpec<Float>) =
        TargetBasedAnimation(spec, Float.VectorConverter, initialValue = 0f, targetValue = COLLAPSED_Y)

    @Test
    fun closingHasNoSlowTail() {
        val now = closing(SheetMotionSpecs.sheet().endingWithin(0.5f))
        val before = closing(spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow))

        assertTrue("${now.durationNanos / 1e6} ms", now.durationNanos < 500_000_000L)
        assertTrue(now.durationNanos < before.durationNanos * 3 / 4)
        assertTrue(now.getValueFromNanos(200_000_000L) > COLLAPSED_Y * 0.9f)
    }

    @Test
    fun theMovementEndsWhereItCannotBeSeen() {
        val closing = closing(SheetMotionSpecs.sheet().endingWithin(0.5f))
        val lastFrame = closing.getValueFromNanos(closing.durationNanos - FRAME_NANOS)
        assertEquals(COLLAPSED_Y, lastFrame, 1.5f)
    }

    @Test
    fun theBlurIsOnlyForTheMiniPlayerAtRest() {
        assertTrue(isMiniPlayerBlurAllowed(0f, inMotion = false))
        assertTrue(isMiniPlayerBlurAllowed(0.079f, inMotion = false))
        assertFalse(isMiniPlayerBlurAllowed(0f, inMotion = true))
        assertFalse(isMiniPlayerBlurAllowed(0.08f, inMotion = false))
        // First frame of the closing, where it used to be turned on.
        assertFalse(isMiniPlayerBlurAllowed(0.989f, inMotion = true))
        assertFalse(isMiniPlayerBlurAllowed(0.989f, inMotion = false))
    }

    /** Runs [move] frame by frame at 120 Hz and gives the position and the fraction of each one. */
    private fun TestScope.frames(
        translationY: Animatable<Float, *>,
        fraction: Animatable<Float, *>,
        move: suspend () -> Unit,
    ): List<Pair<Float, Float>> {
        val clock = BroadcastFrameClock()
        val job = launch(clock) { move() }
        val frames = mutableListOf<Pair<Float, Float>>()
        var time = 0L
        while (!job.isCompleted) {
            runCurrent()
            clock.sendFrame(time)
            runCurrent()
            frames += translationY.value to fraction.value
            time += FRAME_NANOS
            check(frames.size < 1_000) { "It never ends" }
        }
        return frames
    }

    @Test
    fun aFlingMovesThePositionAndTheFractionTogether() =
        runTest {
            val translationY = Animatable(800f)
            val fraction = Animatable(1f - 800f / COLLAPSED_Y)
            val controller = SheetMotionController(translationY, fraction, MutatorMutex(), SheetMotionSpecs.sheet())

            val frames =
                frames(translationY, fraction) {
                    controller.animateTo(targetExpanded = false, canExpand = true, collapsedY = COLLAPSED_Y, initialVelocity = 6_000f)
                }

            for ((y, f) in frames) assertEquals(1f - y / COLLAPSED_Y, f, 0.002f)
            assertEquals(COLLAPSED_Y to 0f, frames.last())
        }
}
