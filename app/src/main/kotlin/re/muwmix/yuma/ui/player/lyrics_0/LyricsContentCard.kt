package re.muwmix.yuma.ui.player.lyrics_0

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import re.muwmix.yuma.constants.ShowLyricsPlayerControlsKey
import re.muwmix.yuma.ui.component.lyrics.LyricsEnhanced
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.player.player_0.PlayerSeekBar
import re.muwmix.yuma.ui.player.player_0.PlayerTransportControls
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.player.player_0.isWidePlayer
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.utils.rememberPreference

@Composable
internal fun LyricsContentCard(
    state: PlayerUiState,
    animateProgressProvider: () -> Float,
    playbackProgress: StateFlow<Long>,
    modifier: Modifier = Modifier,
    onAction: (PlayerAction) -> Unit,
    onSeek: (Float) -> Unit,
    onSeekStarted: () -> Unit,
    onSearchClick: () -> Unit = {},
    onMoreClick: () -> Unit = {},
    lazyListState: LazyListState = rememberLazyListState(),
    isReadyToParse: Boolean = true,
    isVisible: Boolean = true,
) {
    val (showControlsPreference) = rememberPreference(ShowLyricsPlayerControlsKey, defaultValue = true)
    // Com o player ao lado, os controles já estão à vista.
    val showPlayerControls = showControlsPreference && !isWidePlayer()
    var controlsOverlayHeightPx by remember { mutableIntStateOf(0) }
    val bottomOverlayPadding = if (showPlayerControls) {
        with(LocalDensity.current) { controlsOverlayHeightPx.toDp() }
    } else {
        0.dp
    }

    Box(modifier = modifier.fillMaxSize()) {
        LyricsEnhanced(
            sliderPositionProvider = { null },
            lyricsSyncOffset = state.effectiveLyricsOffset,
            textColorOverride = Color.White,
            isReadyToParse = isReadyToParse,
            isLyricsVisible = isVisible,
            lazyListState = lazyListState,
            bottomOverlayPadding = bottomOverlayPadding,
            onRetry = onSearchClick,
            onOpenOptions = onMoreClick,
            modifier = Modifier.fillMaxSize(),
        )

        if (showPlayerControls) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { controlsOverlayHeightPx = it.height }
                    .navigationBarsPadding()
                    .padding(
                        start = SettingsDimensions.PlayerControlsHorizontalPadding,
                        end = SettingsDimensions.PlayerControlsHorizontalPadding,
                        top = 8.dp,
                        bottom = 16.dp,
                    )
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        if (animateProgressProvider() >= 0.05f) {
                            layout(placeable.width, placeable.height) {
                                placeable.placeRelative(0, 0)
                            }
                        } else {
                            layout(0, 0) {}
                        }
                    }
                    .graphicsLayer {
                        val progress = animateProgressProvider()
                        alpha = progress
                        translationY = 40f * (1f - progress)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlayerSeekBar(
                    state = state,
                    playbackProgress = playbackProgress,
                    durationMs = state.durationMs,
                    accentColor = PlayerColors.accent,
                    slideOffset = { 1f },
                    onSeek = onSeek,
                    onSeekStarted = onSeekStarted,
                    isVisible = isVisible,
                )
                PlayerTransportControls(
                    state = state,
                    isPlaying = state.isPlaying,
                    slideOffset = { 1f },
                    onAction = onAction,
                )
            }
        }
    }
}
