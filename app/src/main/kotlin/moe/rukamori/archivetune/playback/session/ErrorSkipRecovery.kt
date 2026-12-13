/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.session

import androidx.media3.common.Player

/**
 * A skip sent by a headset, the notification or a car only moves to another song. A player that
 * stopped on an error stays stopped until it is prepared again, so the new song never started.
 */
internal object ErrorSkipRecovery {
    fun isSkip(
        @Player.Command command: Int,
    ): Boolean =
        when (command) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            -> true

            else -> false
        }

    /** [afterCommand] must run its argument once the player has handled the command. */
    fun onCommand(
        player: Player,
        @Player.Command command: Int,
        afterCommand: (() -> Unit) -> Unit,
    ) {
        if (player.playerError == null || !isSkip(command)) return
        afterCommand {
            if (player.playerError != null) {
                player.prepare()
                player.play()
            }
        }
    }
}
