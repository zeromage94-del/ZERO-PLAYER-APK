/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.theme.ZeroRadius

@Composable
internal fun PlayerOverlaySheet(
    fractionProvider: () -> Float,
    containerColor: Color,
    modifier: Modifier = Modifier,
    cardShape: Shape = RoundedCornerShape(topStart = ZeroRadius.Sheet, topEnd = ZeroRadius.Sheet),
    headerContent: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = PlayerOverlayMetrics.totalHeaderHeight())
                .graphicsLayer {
                    val fraction = fractionProvider().coerceIn(0f, 1f)

                    alpha = 1f
                    translationY = (1f - fraction) * size.height

                    shape = cardShape
                    clip = true
                }
                .background(containerColor, cardShape)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                content = content,
            )
        }

        if (headerContent != null) {
            headerContent()
        }
    }
}

/** Alça da fila: mostra que a folha arrasta. */
@Composable
internal fun PlayerSheetHandle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 4.dp)
                .background(PlayerColors.Palette.outline, CircleShape),
        )
    }
}
