/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.constants.MiniPlayerBottomSpacing
import re.muwmix.yuma.ui.PlayerViewModel

private val FadeAboveBar = 32.dp

/**
 * A lista some no fundo ao chegar na barra de abas e no mini player: sem isto o texto dela aparece cru na fresta
 * entre os dois e embaixo da barra. Desce junto quando a barra se esconde.
 */
@Composable
internal fun BoxScope.DockScrim(
    playerViewModel: PlayerViewModel,
    navSlideDistance: Dp,
    bottomPadding: Dp,
    barVisibility: Float,
    miniPlayerHideFraction: () -> Float,
    pureBlack: Boolean,
) {
    val hasMiniPlayer by remember(playerViewModel) {
        playerViewModel.uiState
            .map { it.trackUrl.isNotEmpty() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val background = if (pureBlack) Color.Black else MaterialTheme.colorScheme.surface
    val brush =
        remember(background) {
            Brush.verticalGradient(
                0f to background.copy(alpha = 0f),
                0.38f to background.copy(alpha = 0.68f),
                0.72f to background.copy(alpha = 0.96f),
                0.88f to background,
                1f to background,
            )
        }
    val aboveBar = if (hasMiniPlayer) PlayerDockGeometry.miniPlayerHeight + MiniPlayerBottomSpacing else FadeAboveBar

    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(navSlideDistance + aboveBar)
            .graphicsLayer {
                val hidden = 1f - barVisibility
                // Encolhe até o que sobra na tela: o mini player desce para o lugar da barra, e sem ele não fica nada.
                val leaving = if (hasMiniPlayer) (navSlideDistance - bottomPadding).toPx() / size.height else 1f
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleY = 1f - hidden * leaving
                alpha = if (hasMiniPlayer) 1f - miniPlayerHideFraction() * hidden else 1f
            }.background(brush),
    )
}
