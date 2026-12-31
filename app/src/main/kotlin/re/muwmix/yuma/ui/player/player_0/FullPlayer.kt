/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import re.muwmix.yuma.constants.ShowInlineLyricsKey
import re.muwmix.yuma.ui.component.LikeBurstState
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.player.player_0.full.FullPlayerCoverSlot
import re.muwmix.yuma.ui.player.player_0.full.FullPlayerToolbarSlot
import re.muwmix.yuma.ui.player.player_0.sett.PlayerMenuScreen
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.UpdateState
import re.muwmix.yuma.utils.rememberPreference

private val NoQueue: () -> Float = { 0f }

@Composable
fun FullPlayer(
    state: PlayerUiState,
    playbackProgress: StateFlow<Long>,
    slideOffset: () -> Float,
    onCollapseClick: () -> Unit,
    onAction: (PlayerAction) -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onSeekStarted: () -> Unit,
    updateState: UpdateState,
    onOpenSettingsMenu: (PlayerMenuScreen) -> Unit,
    onOpenQueue: () -> Unit = {},
    lyricsFractionProvider: () -> Float = { if (state.isLyricsVisible) 1f else 0f },
    queueFractionProvider: () -> Float = { 0f },
    isVisible: Boolean = true,
    likeBurst: LikeBurstState? = null,
    onBadgeClick: () -> Unit = {},
) {
    val motionState = rememberFullPlayerMotionState(
        state = state,
        slideOffset = slideOffset,
        lyricsFractionProvider = lyricsFractionProvider,
        queueFractionProvider = queueFractionProvider,
    )

    // Deitado, a fila e a letra ocupam o lugar da capa: a barra e os controles continuam onde estão.
    val isWide = isWidePlayer()
    val controlsQueueFraction: () -> Float = if (isWide) NoQueue else queueFractionProvider

    val localDensity = LocalDensity.current
    val overlayHeaderHeightPx = with(localDensity) { PlayerOverlayMetrics.totalHeaderHeight().roundToPx().toFloat() }
    val (showInlineLyrics) = rememberPreference(ShowInlineLyricsKey, defaultValue = true)
    // O FullPlayer fica montado (fora da tela) com o player recolhido: sem isto a faixa de letra
    // inline pedia um quadro a cada vsync enquanto tocava, ~120 fps e CPU alta em qualquer tela.
    val isPlayerExpanded by remember(slideOffset) {
        derivedStateOf { slideOffset() > 0.005f }
    }
    val isInlineLyricsInteractive by remember(queueFractionProvider) {
        derivedStateOf { queueFractionProvider() < 0.30f }
    }
    // Com a fila ou a letra cheia por cima, a faixa fica transparente: a posição não precisa correr.
    val isInlineLyricsUncovered by remember(lyricsFractionProvider, queueFractionProvider) {
        derivedStateOf { queueFractionProvider() < 0.30f && lyricsFractionProvider() < 1f }
    }

    var isControlsOverflow by remember { mutableStateOf(false) }
    // A rolagem recorta o que sai da própria área, e com a fila aberta os controles sobem para fora dela.
    val isQueueClosed by remember(queueFractionProvider) {
        derivedStateOf { queueFractionProvider() <= 0f }
    }

    var rootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rootHeightPx by remember { mutableFloatStateOf(0f) }
    var safeWidthPx by remember { mutableFloatStateOf(0f) }
    var toolbarTopInRoot by remember { mutableFloatStateOf(0f) }
    var toolbarBottomInRoot by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { rootHeightPx = it.height.toFloat() }
            .onGloballyPositioned { rootCoordinates = it }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            PlayerLayout(
                isWide = isWide,
                onControlsOverflow = { isControlsOverflow = it },
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { safeWidthPx = it.width.toFloat() }
                    .graphicsLayer {
                        val lyricsFraction = if (isWide) 0f else lyricsFractionProvider()
                        alpha = (1f - lyricsFraction).coerceIn(0f, 1f)
                    },
                toolbar = {
                    FullPlayerToolbarSlot(
                        state = state,
                        updateState = updateState,
                        rootCoordinates = rootCoordinates,
                        queueFractionProvider = controlsQueueFraction,
                        onCollapseClick = onCollapseClick,
                        onOpenSettingsMenu = onOpenSettingsMenu,
                        onAction = onAction,
                        onPositionedInRoot = { top, bottom ->
                            toolbarTopInRoot = top
                            toolbarBottomInRoot = bottom
                        },
                    )
                },
                cover = {
                    FullPlayerCoverSlot(
                        state = state,
                        playbackProgress = playbackProgress,
                        motionState = motionState,
                        rootCoordinates = rootCoordinates,
                        rootHeightPx = rootHeightPx,
                        safeWidthPx = safeWidthPx,
                        overlayHeaderHeightPx = overlayHeaderHeightPx,
                        toolbarTopInRoot = toolbarTopInRoot,
                        slideOffset = slideOffset,
                        queueFractionProvider = queueFractionProvider,
                        lyricsFractionProvider = lyricsFractionProvider,
                        isWide = isWide,
                        onAction = onAction,
                        likeBurst = likeBurst,
                    )
                },
                controls = {
                    FullPlayerControlsGroup(
                        state = state,
                        playbackProgress = playbackProgress,
                        slideOffset = slideOffset,
                        controlsOffsetY = { motionState.controlsOffsetY },
                        queueFractionProvider = controlsQueueFraction,
                        isWide = isWide,
                        isScrollable = isWide || (isControlsOverflow && isQueueClosed),
                        onAction = onAction,
                        onSeek = onSeek,
                        onSeekStarted = onSeekStarted,
                        onOpenSettingsMenu = onOpenSettingsMenu,
                        onOpenQueue = onOpenQueue,
                        isVisible = isVisible,
                        likeBurst = likeBurst,
                        rootHeightPx = rootHeightPx,
                        overlayHeaderHeightPx = overlayHeaderHeightPx,
                        toolbarBottomInRootPx = toolbarBottomInRoot,
                        rootCoordinates = rootCoordinates,
                        onBadgeClick = onBadgeClick,
                    )
                },
                inlineLyrics = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = SettingsDimensions.PlayerControlsHorizontalPadding)
                            .widthIn(max = 420.dp)
                            .graphicsLayer {
                                val q = queueFractionProvider().coerceIn(0f, 1f)
                                val p = (q / 0.30f).coerceIn(0f, 1f)
                                alpha = 1f - p
                                translationY = motionState.controlsOffsetY.toPx() - p * 12.dp.toPx()
                            },
                    ) {
                        PlayerInlineLyricsStrip(
                            trackId = state.trackUrl,
                            playbackProgress = playbackProgress,
                            isPlaying = state.isPlaying,
                            lyricsSyncOffset = state.effectiveLyricsOffset,
                            // Deitado não sobra altura entre a barra e os controles: a letra abre no lugar da capa.
                            visible = showInlineLyrics && isPlayerExpanded && !isWide,
                            enabled = isInlineLyricsInteractive,
                            running = isInlineLyricsUncovered,
                            onOpenLyrics = { onAction(PlayerAction.Lyrics) },
                        )
                    }
                },
            )
        }
    }
}
