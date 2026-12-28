package re.muwmix.yuma.innertube.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.innertube.live.YouTubeServiceCheck.FallbackClientResult

class YouTubeServiceCheckPolicyTest {
    @Test
    fun signInAndBotChallengesAreClassifiedAsDatacenterBlocks() {
        assertTrue(YouTubeServiceCheck.isDatacenterSignInBlock("LOGIN_REQUIRED", "Sign in to confirm you're not a bot"))
        assertTrue(YouTubeServiceCheck.isDatacenterSignInBlock("LOGIN_REQUIRED", null))
        assertTrue(YouTubeServiceCheck.isDatacenterSignInBlock("UNPLAYABLE", "Confirm you are not a Bot"))
    }

    @Test
    fun realClientBreakagesAreNotClassifiedAsDatacenterBlocks() {
        assertFalse(YouTubeServiceCheck.isDatacenterSignInBlock("UNPLAYABLE", "The following content is not available on this app."))
        assertFalse(YouTubeServiceCheck.isDatacenterSignInBlock("ERROR", "Video unavailable"))
        assertFalse(YouTubeServiceCheck.isDatacenterSignInBlock("OK", null))
    }

    @Test
    fun allSignInBlockedMarksCheckForSkipWithoutHardFailures() {
        val evaluation =
            YouTubeServiceCheck.evaluateFallbackClients(
                listOf(
                    FallbackClientResult.SignInBlocked("ANDROID_VR@1.65.10: LOGIN_REQUIRED"),
                    FallbackClientResult.SignInBlocked("ANDROID@20.10.38: LOGIN_REQUIRED"),
                    FallbackClientResult.SignInBlocked("IOS@20.10.4: LOGIN_REQUIRED"),
                ),
            )

        assertTrue(evaluation.failureMessages.isEmpty())
        assertEquals(3, evaluation.blockedMessages.size)
        assertTrue(evaluation.allSignInBlocked)
    }

    @Test
    fun partialSignInBlockWithWorkingFallbackPasses() {
        val evaluation =
            YouTubeServiceCheck.evaluateFallbackClients(
                listOf(
                    FallbackClientResult.Ok("ANDROID_VR@1.65.10"),
                    FallbackClientResult.SignInBlocked("ANDROID@20.10.38: LOGIN_REQUIRED"),
                    FallbackClientResult.Ok("IOS@20.10.4"),
                ),
            )

        assertTrue(evaluation.failureMessages.isEmpty())
        assertEquals(1, evaluation.blockedMessages.size)
        assertFalse(evaluation.allSignInBlocked)
    }

    @Test
    fun realClientFailureAlwaysFailsEvenWhenOtherClientsAreSignInBlocked() {
        val evaluation =
            YouTubeServiceCheck.evaluateFallbackClients(
                listOf(
                    FallbackClientResult.SignInBlocked("ANDROID_VR@1.65.10: LOGIN_REQUIRED"),
                    FallbackClientResult.Failure("IOS@20.10.4: UNPLAYABLE not available on this app"),
                ),
            )

        assertEquals(1, evaluation.failureMessages.size)
        assertFalse(evaluation.allSignInBlocked)
    }
}
