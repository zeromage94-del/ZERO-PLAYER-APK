/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.theme

import android.graphics.Bitmap
import androidx.compose.ui.graphics.toArgb

data class ExtractedColors(
    val vibrant: Int,
    val darkMuted: Int,
    val gradient: Int,
)

/**
 * Player color extraction system for generating gradients from album artwork
 *
 * This system analyzes album artwork and extracts vibrant, dominant colors
 * to create visually appealing gradients for the music player interface.
 */
object PlayerColorExtractor {
    fun extractColors(bitmap: Bitmap): ExtractedColors {
        val seedColor = extractSeedColor(bitmap)
        val scheme = generateDarkColorSchemeFromSeed(seedColor)
        return ExtractedColors(
            vibrant = scheme.primary.toArgb(),
            darkMuted = scheme.secondaryContainer.toArgb(),
            gradient = scheme.primaryContainer.toArgb(),
        )
    }
}
