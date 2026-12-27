/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerOrigin
import re.muwmix.yuma.ui.player.player_0.buttons.ToolbarButtonSize
import re.muwmix.yuma.ui.player.player_0.scoped.ActiveDragSheet
import re.muwmix.yuma.ui.player.player_0.scoped.SheetVerticalDragGestureHandler
import re.muwmix.yuma.ui.player.player_0.scoped.playerSheetVerticalDragGesture
import re.muwmix.yuma.ui.player.queue_0.QueueHeader
import re.muwmix.yuma.ui.player.queue_0.QueueScreen
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.state.QueueUiState

/** Até esta distância a fila rola até a faixa nova; mais longe, vai direto. */
private const val MAX_ANIMATED_SCROLL_ITEMS = 12

@Composable
internal fun PlayerQueueLayer(
    state: PlayerUiState,
    queueState: QueueUiState,
    queueFractionProvider: () -> Float,
    onAction: (PlayerAction) -> Unit,
    onCloseQueueClick: () -> Unit = {},
    onSaveQueueClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    dragHandler: SheetVerticalDragGestureHandler? = null,
) {
    val playerConnection = LocalPlayerConnection.current
    val animationsDisabled = LocalAnimationsDisabled.current
    var isQueueReordering by remember { mutableStateOf(false) }
    val initialTrackIndex = remember {
        queueState.currentWindowIndex.takeIf { it in queueState.queueWindows.indices } ?: 0
    }
    val queueListState = rememberLazyListState(initialFirstVisibleItemIndex = initialTrackIndex)

    val isQueueVisible by remember {
        derivedStateOf { queueFractionProvider() > 0.05f }
    }

    val currentPlayingUid =
        queueState.queueWindows.getOrNull(queueState.currentWindowIndex)?.uid

    var isPositioned by remember { mutableStateOf(false) }
    LaunchedEffect(isQueueVisible, currentPlayingUid) {
        if (!isQueueVisible) {
            isPositioned = false
            return@LaunchedEffect
        }
        if (currentPlayingUid == null) return@LaunchedEffect
        val targetIndex = queueState.currentWindowIndex.coerceAtLeast(0)
        val distance = abs(targetIndex - queueListState.firstVisibleItemIndex)
        if (isPositioned && !animationsDisabled && distance <= MAX_ANIMATED_SCROLL_ITEMS) {
            queueListState.animateScrollToItem(targetIndex)
        } else {
            queueListState.scrollToItem(targetIndex)
        }
        isPositioned = true
    }

    val canDragQueue by remember(queueListState, isQueueReordering) {
        derivedStateOf {
            queueFractionProvider() > 0.05f &&
                    !isQueueReordering &&
                    queueListState.firstVisibleItemIndex == 0 &&
                    queueListState.firstVisibleItemScrollOffset == 0
        }
    }
    val queueNestedScrollConnection = remember(dragHandler, playerConnection) {
        dragHandler?.createNestedScrollConnection(
            canDragProvider = {
                canDragQueue &&
                        playerConnection?.service?.hasPreviousQueuePage() != true
            },
            targetSheet = ActiveDragSheet.QUEUE
        )
    }

    PlayerOverlayTheme {
        PlayerOverlaySheet(
            fractionProvider = queueFractionProvider,
            containerColor = PlayerColors.Palette.surface2,
            modifier = modifier,
            headerContent = {
                val isTopBarVisible by remember {
                    derivedStateOf { queueFractionProvider() > 0.85f }
                }

                if (isTopBarVisible) {
                    PlayerOverlayTopBar(
                        progressProvider = { (queueFractionProvider() - 0.85f) / 0.15f },
                        onCloseClick = onCloseQueueClick,
                        modifier = Modifier.align(Alignment.TopCenter),
                    ) {
                        // Com o player ao lado, a origem já aparece lá.
                        if (!isWidePlayer()) {
                            PlayerOrigin(
                                state = state,
                                enabled = true,
                                onOpenOrigin = { route -> onAction(PlayerAction.OpenQueueOrigin(route)) },
                                modifier = Modifier.padding(horizontal = ToolbarButtonSize + 8.dp),
                            )
                        } else if (isShortPlayer()) {
                            PlayerOverlayTitle(stringResource(R.string.queue))
                        }
                    }
                }
            },
        ) {
            var sheetHeightPx by remember { mutableIntStateOf(0) }
            val density = LocalDensity.current
            val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            // Com a fila pela metade, o resto da folha está fora da tela: a lista precisa rolar até lá.
            val listPadding = remember(density, navBottomPadding) {
                QueueListPadding {
                    val hiddenPx = sheetHeightPx * (1f - queueFractionProvider().coerceIn(0f, 1f))
                    navBottomPadding + 24.dp + with(density) { hiddenPx.toDp() }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { sheetHeightPx = it.height }
                    .then(
                        if (queueNestedScrollConnection != null && !isQueueReordering) {
                            Modifier.nestedScroll(queueNestedScrollConnection)
                        } else {
                            Modifier
                        }
                    )
            ) {
                Column(
                    modifier = if (dragHandler != null) {
                        Modifier.playerSheetVerticalDragGesture(enabled = true, handler = dragHandler)
                    } else {
                        Modifier
                    },
                ) {
                    PlayerSheetHandle()
                    QueueHeader(
                        queueState = queueState,
                        isShuffleOn = state.shuffleState != "off",
                        isAutoMixOn = state.isAutoMixEnabled,
                        onAction = onAction,
                        onSaveAsPlaylist = onSaveQueueClick,
                    )
                }
                QueueScreen(
                    state = queueState,
                    onAction = onAction,
                    queueFractionProvider = queueFractionProvider,
                    isSheetActive = isQueueVisible,
                    lazyListState = queueListState,
                    contentPadding = listPadding,
                    onReorderStateChange = { isQueueReordering = it },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** A folga de baixo muda a cada quadro do arrasto; lida só na medição, a lista não se recompõe junto. */
@Stable
private class QueueListPadding(private val bottom: () -> Dp) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 0.dp

    override fun calculateTopPadding(): Dp = 4.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 0.dp

    override fun calculateBottomPadding(): Dp = bottom()
}
