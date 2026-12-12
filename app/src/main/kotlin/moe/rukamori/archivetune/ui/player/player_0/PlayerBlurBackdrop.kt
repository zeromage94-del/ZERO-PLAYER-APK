package moe.rukamori.archivetune.ui.player.player_0

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale

private val BlurScrim = Color.Black.copy(alpha = 0.35f)

@Composable
internal fun PlayerBlurBackdrop(
    carousel: SongCarousel?,
    targetUrl: String?,
    needsBlur: Boolean,
    blurOverlayAlpha: Float,
    modifier: Modifier = Modifier,
) {
    if (!needsBlur) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = blurOverlayAlpha
            }
    ) {
        if (carousel != null && carousel.slots.isNotEmpty()) {
            for (slot in carousel.slots) {
                key(slot.uid) {
                    val blurPainter = rememberPlayerBlurPainter(slot.artworkUri?.trim()?.takeIf(String::isNotBlank))
                    val isSlotVisible by remember(carousel, slot) {
                        derivedStateOf { carousel.crossfadeAlpha(slot) > 0f }
                    }
                    if (isSlotVisible && blurPainter != null) {
                        Image(
                            painter = blurPainter,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    alpha = carousel.crossfadeAlpha(slot)
                                },
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
        } else {
            val blurPainter = rememberPlayerBlurPainter(targetUrl)
            if (blurPainter != null) {
                Image(
                    painter = blurPainter,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BlurScrim)
        )
    }
}
