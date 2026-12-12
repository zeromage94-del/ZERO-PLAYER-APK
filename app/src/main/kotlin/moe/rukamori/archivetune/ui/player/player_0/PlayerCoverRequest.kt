/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.player.player_0

import android.content.Context
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Scale

private const val MaxCoverPx = 1_440

/**
 * Side of the covers of the player: the one that fills the widest of them, which is a third taller than the
 * screen is wide. Without a size, a 3000 px cover is decoded whole and the memory it takes stops the animations.
 */
internal fun playerCoverSizePx(
    screenWidthPx: Int,
    screenHeightPx: Int,
): Int = (minOf(screenWidthPx, screenHeightPx) * 4 / 3).coerceIn(1, MaxCoverPx)

/** The same size for every cover of the player, so that they share one picture in memory. */
internal fun ImageRequest.Builder.playerCoverSize(context: Context): ImageRequest.Builder {
    val screen = context.resources.displayMetrics
    return size(playerCoverSizePx(screen.widthPixels, screen.heightPixels))
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
}
