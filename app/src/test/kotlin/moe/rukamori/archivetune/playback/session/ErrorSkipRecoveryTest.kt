/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.session

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorSkipRecoveryTest {
    private var currentError: PlaybackException? = mockk(relaxed = true)
    private val player =
        mockk<Player>(relaxed = true) {
            every { playerError } answers { currentError }
        }
    private val pending = mutableListOf<() -> Unit>()

    private fun send(command: Int) = ErrorSkipRecovery.onCommand(player, command) { pending += it }

    @Test
    fun aSkipAfterAnErrorStartsTheNextSong() {
        send(Player.COMMAND_SEEK_TO_NEXT)
        player.seekToNext()
        pending.forEach { it() }

        verifyOrder {
            player.seekToNext()
            player.prepare()
            player.play()
        }
    }

    @Test
    fun aSkipWithoutAnErrorKeepsThePlayerAsItIs() {
        currentError = null

        send(Player.COMMAND_SEEK_TO_NEXT)

        assertTrue(pending.isEmpty())
    }

    @Test
    fun otherCommandsDoNotRestartAFailedPlayer() {
        send(Player.COMMAND_PLAY_PAUSE)
        send(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        send(Player.COMMAND_STOP)

        assertTrue(pending.isEmpty())
    }

    @Test
    fun aPlayerThatRecoveredMeanwhileIsLeftAlone() {
        send(Player.COMMAND_SEEK_TO_PREVIOUS)
        currentError = null
        pending.forEach { it() }

        verify(exactly = 0) { player.prepare() }
        verify(exactly = 0) { player.play() }
    }
}
