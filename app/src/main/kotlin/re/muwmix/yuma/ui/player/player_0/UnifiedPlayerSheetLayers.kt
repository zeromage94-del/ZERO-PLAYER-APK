/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import re.muwmix.yuma.constants.FloatingToolbarHorizontalPadding
import re.muwmix.yuma.ui.component.LikeBurstState
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.player.player_0.scoped.FullPlayerVisualState
import re.muwmix.yuma.ui.player.player_0.scoped.SheetVerticalDragGestureHandler
import re.muwmix.yuma.ui.player.player_0.sett.PlayerMenuScreen
import re.muwmix.yuma.ui.scaffold.statusBarScrim
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.QueueUiState
import re.muwmix.yuma.ui.state.UpdateState
import re.muwmix.yuma.ui.theme.YdsInsets

@Composable
internal fun UnifiedPlayerSheetLayers(
    state: PlayerUiState,
    queueState: QueueUiState,
    updateState: UpdateState,
    likeBurst: LikeBurstState? = null,
    miniHorizontalInset: Dp = FloatingToolbarHorizontalPadding,
    expansionFractionProvider: () -> Float,
    lyricsFractionProvider: () -> Float,
    queueFractionProvider: () -> Float,
    isPreparingLyricsProvider: () -> Boolean = { false },
    isPreparingQueueProvider: () -> Boolean = { false },
    playbackProgress: StateFlow<Long>,
    fullPlayerVisualState: FullPlayerVisualState,
    onAction: (PlayerAction) -> Unit,
    onCloseLyricsClick: () -> Unit,
    onCloseQueueClick: () -> Unit = {},
    onSaveQueueClick: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onMoreLyricsClick: () -> Unit,
    onSearchLyricsClick: () -> Unit,
    onCollapseClick: () -> Unit,
    onExpandClick: () -> Unit,
    onSeek: (Float) -> Unit,
    onImmersiveChanged: (Boolean) -> Unit,
    onOpenSettingsMenu: (PlayerMenuScreen) -> Unit,
    modifier: Modifier = Modifier,
    onSeekStarted: () -> Unit,
    dragHandler: SheetVerticalDragGestureHandler? = null,
    onBadgeClick: () -> Unit = {},
) {
    // Deitado, a fila e a letra ficam na metade da capa; a fila abre de uma vez, sem parar no meio.
    val isWide = isWidePlayer()
    val layerModifier = if (isWide) Modifier.fillMaxWidth(0.5f) else Modifier
    val layerQueueFraction =
        remember(isWide, queueFractionProvider) {
            if (isWide) ({ (queueFractionProvider() / PlayerArtworkFadeDefaults.PeekFraction).coerceIn(0f, 1f) }) else queueFractionProvider
        }
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = expansionFractionProvider().coerceIn(0f, 1f)
                }
        ) {
            PlayerBackgroundLayers(
                state = state,
                expansionFractionProvider = expansionFractionProvider,
                lyricsFractionProvider = lyricsFractionProvider,
                queueFractionProvider = queueFractionProvider,
                onColorsExtracted = { vibrant, darkMuted, gradient ->
                    onAction(PlayerAction.UpdateColors(vibrant, darkMuted, gradient))
                },
                likeBurst = likeBurst,
                onAction = onAction,
            )
        }

        val isMiniPlayerVisible by remember {
            derivedStateOf { expansionFractionProvider() < 0.05f }
        }

        val showMiniPlayer by remember {
            derivedStateOf { expansionFractionProvider() < 1f }
        }

        if (showMiniPlayer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val fraction = expansionFractionProvider()
                        alpha = (1f - (fraction / 0.3f)).coerceIn(0f, 1f)
                    }
                    .padding(horizontal = miniHorizontalInset)
            ) {
                MiniPlayerContentInternal(
                    state = state,
                    playbackProgress = playbackProgress,
                    onAction = onAction,
                    onMediaAreaClick = onExpandClick,
                    isVisible = isMiniPlayerVisible,
                )
            }
        }

        val hasTrack by remember(state.title) {
            derivedStateOf { state.title.isNotEmpty() }
        }

        if (hasTrack) {
            val isFullPlayerMounted by remember {
                derivedStateOf { expansionFractionProvider() > 0.005f }
            }

            val isFullPlayerVisible by remember(isWide) {
                derivedStateOf {
                    expansionFractionProvider() > 0.005f &&
                        (isWide || maxOf(lyricsFractionProvider(), queueFractionProvider()) < 1f)
                }
            }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val lyricsFraction = if (isWide) 0f else lyricsFractionProvider()
                            val expansionFraction = expansionFractionProvider()

                            alpha = expansionFraction.coerceIn(0f, 1f) *
                                    (1f - lyricsFraction.coerceIn(0f, 1f))

                            translationY = if (expansionFraction <= 0.005f) {
                                10000f
                            } else {
                                (1f - expansionFraction) * (150f * density) -
                                        (200f * density * lyricsFraction)
                            }
                        }
                ) {
                    FullPlayer(
                        state = state,
                        playbackProgress = playbackProgress,
                        updateState = updateState,
                        slideOffset = expansionFractionProvider,
                        onCollapseClick = onCollapseClick,
                        onAction = onAction,
                        onSeek = onSeek,
                        onOpenSettingsMenu = onOpenSettingsMenu,
                        onOpenQueue = onOpenQueue,
                        onSeekStarted = onSeekStarted,
                        lyricsFractionProvider = lyricsFractionProvider,
                        queueFractionProvider = queueFractionProvider,
                        isVisible = isFullPlayerVisible,
                        likeBurst = likeBurst,
                        onBadgeClick = onBadgeClick,
                    )
                }


            val isLyricsMounted by remember {
                derivedStateOf { lyricsFractionProvider() > 0.001f || isPreparingLyricsProvider() }
            }

            if (isLyricsMounted) {
                PlayerLyricsLayer(
                    state = state,
                    lyricsFractionProvider = lyricsFractionProvider,
                    playbackProgress = playbackProgress,
                    onAction = onAction,
                    onCloseLyricsClick = onCloseLyricsClick,
                    onMoreLyricsClick = onMoreLyricsClick,
                    onSearchLyricsClick = onSearchLyricsClick,
                    onSeek = onSeek,
                    onSeekStarted = onSeekStarted,
                    modifier = layerModifier,
                    dragHandler = dragHandler,
                )
            }

            val isQueueMounted by remember {
                derivedStateOf { queueFractionProvider() > 0.001f || isPreparingQueueProvider() }
            }

            if (isQueueMounted) {
                PlayerQueueLayer(
                    state = state,
                    queueState = queueState,
                    queueFractionProvider = layerQueueFraction,
                    onAction = onAction,
                    onCloseQueueClick = onCloseQueueClick,
                    onSaveQueueClick = onSaveQueueClick,
                    modifier = layerModifier,
                    dragHandler = dragHandler,
                )
            }

            // Na fila e na capa imersiva a foto chega ao topo da tela e esconderia o relógio e os ícones.
            val statusBarHeight = with(LocalDensity.current) { YdsInsets.stableSystemBars.getTop(this).toDp() }
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(statusBarHeight + 24.dp)
                    .graphicsLayer { alpha = expansionFractionProvider().coerceIn(0f, 1f) }
                    .statusBarScrim(Color.Black, statusBarHeight)
            )
        }
    }
}
