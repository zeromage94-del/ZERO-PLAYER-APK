/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.queue_0

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Timeline
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CropThumbnailToSquareKey
import re.muwmix.yuma.constants.EnableHapticFeedbackKey
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.main.LocalSnackbarHostState
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.state.QueueUiState
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.groupTitle
import re.muwmix.yuma.ui.utils.showDislikeUndoSnackbar
import re.muwmix.yuma.utils.rememberPreference
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import re.muwmix.yuma.ui.theme.zeroShape

private const val BackwardPreloadThreshold = 2
private const val UP_NEXT_KEY = "queue_up_next"
private val DragHandleSize = 48.dp

internal val Timeline.Window.queueItemKey: Long
    get() =
        (uid.hashCode().toLong() shl Int.SIZE_BITS) xor
            (mediaItem.mediaId.hashCode().toLong() and UInt.MAX_VALUE.toLong())

/**
 * Põe o item de [fromKey] no lugar do de [toKey]. Trabalha pela chave porque o título "A seguir" ocupa uma
 * posição na lista da tela, mas não na fila.
 */
internal fun <T> MutableList<T>.moveByKey(
    fromKey: Any?,
    toKey: Any?,
    keyOf: (T) -> Any,
): Boolean {
    val from = indexOfFirst { keyOf(it) == fromKey }
    val to = indexOfFirst { keyOf(it) == toKey }
    if (from < 0 || to < 0 || from == to) return false
    add(to, removeAt(from))
    return true
}

@Composable
fun QueueScreen(
    state: QueueUiState,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    lazyListState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    queueFractionProvider: () -> Float = { 1f },
    isSheetActive: Boolean = true,
    onReorderStateChange: (Boolean) -> Unit = {},
) {
    val (enableHapticFeedback) = rememberPreference(EnableHapticFeedbackKey, true)
    val (cropToSquare) = rememberPreference(CropThumbnailToSquareKey, false)
    val haptics = rememberYumaHaptics()
    val hapticView = LocalView.current
    val playerConnection = LocalPlayerConnection.current
    val snackbarHostState = LocalSnackbarHostState.current
    val fallbackScope = rememberCoroutineScope()
    val snackbarScope = playerConnection?.scope ?: fallbackScope
    val dislikedIds by (playerConnection?.dislikedIds ?: remember { MutableStateFlow<Set<String>>(emptySet()) }).collectAsStateWithLifecycle()
    val isPlaying by (playerConnection?.isPlaying ?: remember { MutableStateFlow(false) }).collectAsStateWithLifecycle()
    val dislikedTrackText = stringResource(R.string.disliked_track)
    val undoText = stringResource(R.string.undo)
    val containerWidthPx = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current
    val itemWidthPx = remember(containerWidthPx, density) {
        containerWidthPx - with(density) { DragHandleSize.toPx() }
    }

    val mutableQueueWindows = remember { mutableStateListOf<Timeline.Window>() }
    var dragFromKey by remember { mutableStateOf<Any?>(null) }
    var dragToKey by remember { mutableStateOf<Any?>(null) }
    var initialWindowsSnapshot by remember { mutableStateOf<List<Timeline.Window>?>(null) }
    var reorderHandleInUse by remember { mutableStateOf(false) }
    var backwardRequestLatched by remember { mutableStateOf(false) }

    val currentPlayingUid =
        remember(state.currentWindowIndex, state.queueWindows) {
            state.queueWindows.getOrNull(state.currentWindowIndex)?.uid
        }

    LaunchedEffect(lazyListState) {
        snapshotFlow {
            if (queueFractionProvider() <= 0.05f) {
                false
            } else {
                val layoutInfo = lazyListState.layoutInfo
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
                lastVisibleIndex != null && lastVisibleIndex >= layoutInfo.totalItemsCount - 3
            }
        }.distinctUntilChanged()
            .collect { shouldLoadMore ->
                if (shouldLoadMore) {
                    playerConnection?.service?.requestQueuePagination()
                }
            }
    }

    val reorderableState =
        rememberReorderableLazyListState(
            lazyListState = lazyListState,
            onMove = { from, to ->
                if (dragFromKey == null) {
                    initialWindowsSnapshot = mutableQueueWindows.toList()
                    dragFromKey = from.key
                }
                dragToKey = to.key
                mutableQueueWindows.moveByKey(from.key, to.key) { it.queueItemKey }
            },
        )

    val queueActive = rememberUpdatedState(isSheetActive)
    LaunchedEffect(lazyListState) {
        lazyListState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                backwardRequestLatched = false
            }
        }
    }
    val previousPageNestedScroll =
        remember(lazyListState, reorderableState, playerConnection) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                    if (!queueActive.value || reorderableState.isAnyItemDragging || reorderHandleInUse) {
                        return Offset.Zero
                    }
                    val firstVisibleIndex =
                        lazyListState.layoutInfo.visibleItemsInfo.firstOrNull()?.index
                            ?: return Offset.Zero
                    if (firstVisibleIndex > BackwardPreloadThreshold) {
                        backwardRequestLatched = false
                        return Offset.Zero
                    }
                    if (backwardRequestLatched) return Offset.Zero
                    val service = playerConnection?.service ?: return Offset.Zero
                    if (service.previousQueueLoading.value || !service.hasPreviousQueuePage()) {
                        return Offset.Zero
                    }
                    backwardRequestLatched = service.requestPreviousQueuePage()
                    return Offset.Zero
                }
            }
        }

    LaunchedEffect(state.queueWindows) {
        if (!reorderableState.isAnyItemDragging) {
            val isContentIdentical =
                mutableQueueWindows.size == state.queueWindows.size &&
                    mutableQueueWindows.indices.all { i ->
                        mutableQueueWindows[i].queueItemKey == state.queueWindows[i].queueItemKey
                    }
            if (!isContentIdentical) {
                mutableQueueWindows.clear()
                mutableQueueWindows.addAll(state.queueWindows)
            }
        }
    }

    LaunchedEffect(reorderableState.isAnyItemDragging) {
        onReorderStateChange(reorderableState.isAnyItemDragging)
        if (!reorderableState.isAnyItemDragging) {
            val fromKey = dragFromKey
            val toKey = dragToKey
            val snapshot = initialWindowsSnapshot
            if (fromKey != null && toKey != null && fromKey != toKey && snapshot != null) {
                val fromWindow = snapshot.firstOrNull { it.queueItemKey == fromKey }
                val toWindow = snapshot.firstOrNull { it.queueItemKey == toKey }
                if (fromWindow != null && toWindow != null) {
                    onAction(PlayerAction.MoveQueueItem(fromWindow.uid, toWindow.uid))
                }
            }
            dragFromKey = null
            dragToKey = null
            initialWindowsSnapshot = null
        }
    }

    val row: @Composable LazyItemScope.(Timeline.Window) -> Unit = { window ->
        ReorderableItem(
            state = reorderableState,
            key = window.queueItemKey,
            modifier = if (reorderableState.isAnyItemDragging) Modifier else Modifier.animateItem(),
        ) { isDragging ->
            val scale by animateFloatAsState(
                targetValue = if (isDragging) 1.02f else 1f,
                animationSpec =
                    spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                label = "queueItemScale",
            )

            val songId = window.mediaItem.mediaId
            val isDisliked = songId in dislikedIds
            val isActive = currentPlayingUid != null && window.uid == currentPlayingUid

            QueueItem(
                window = window,
                isActive = isActive,
                isPlaying = isActive && isPlaying,
                isDisliked = isDisliked,
                isDragging = isDragging,
                cropToSquare = cropToSquare,
                itemWidthPx = itemWidthPx,
                enableHapticFeedback = enableHapticFeedback,
                hapticView = hapticView,
                onPlay = remember(window.uid, onAction) {
                    {
                        haptics.click()
                        onAction(PlayerAction.PlayQueueItem(window.uid))
                    }
                },
                onRemove = remember(window.uid, onAction) {
                    {
                        mutableQueueWindows.removeAll { it.uid == window.uid }
                        onAction(PlayerAction.RemoveQueueItem(window.uid))
                    }
                },
                onToggleDislike = remember(songId, isDisliked, playerConnection) {
                    {
                        val targetDisliked = !isDisliked
                        playerConnection?.setDislike(songId, targetDisliked)
                        if (targetDisliked) {
                            showDislikeUndoSnackbar(
                                scope = snackbarScope,
                                snackbarHostState = snackbarHostState,
                                message = dislikedTrackText,
                                undoLabel = undoText,
                                onUndo = { playerConnection?.setDislike(songId, false) },
                            )
                        }
                    }
                },
                dragHandle = {
                    QueueDragHandle(
                        onMove = { step ->
                            val index = mutableQueueWindows.indexOfFirst { it.uid == window.uid }
                            val target = mutableQueueWindows.getOrNull(index + step)
                            if (index >= 0 && target != null) {
                                onAction(PlayerAction.MoveQueueItem(window.uid, target.uid))
                            }
                        },
                        modifier = Modifier.draggableHandle(
                            onDragStarted = {
                                reorderHandleInUse = true
                                onReorderStateChange(true)
                                if (enableHapticFeedback) {
                                    ViewCompat.performHapticFeedback(
                                        hapticView,
                                        HapticFeedbackConstantsCompat.GESTURE_START,
                                    )
                                }
                            },
                            onDragStopped = {
                                reorderHandleInUse = false
                                onReorderStateChange(false)
                                if (enableHapticFeedback) {
                                    ViewCompat.performHapticFeedback(
                                        hapticView,
                                        HapticFeedbackConstantsCompat.GESTURE_END,
                                    )
                                }
                            },
                        ),
                    )
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            compositingStrategy =
                                if (isDragging) CompositingStrategy.Offscreen
                                else CompositingStrategy.Auto
                        }
                        // Opaca enquanto anda por cima das outras, para os textos não se misturarem.
                        .then(
                            if (isDragging) {
                                Modifier.background(
                                    MaterialTheme.colorScheme.surfaceContainerHighest,
                                    zeroShape(ZeroRadius.Medium),
                                )
                            } else {
                                Modifier
                            },
                        ),
            )
        }
    }

    LazyColumn(
        state = lazyListState,
        userScrollEnabled = !(reorderableState.isAnyItemDragging || reorderHandleInUse),
        modifier = modifier.fillMaxSize().nestedScroll(previousPageNestedScroll),
        contentPadding = contentPadding,
    ) {
        val windows = mutableQueueWindows.toList()
        val upNextStart = windows.indexOfFirst { it.uid == currentPlayingUid } + 1
        queueRows(windows.subList(0, upNextStart), row)
        if (upNextStart in 1 until windows.size) {
            item(key = UP_NEXT_KEY, contentType = UP_NEXT_KEY) { UpNextTitle() }
        }
        queueRows(windows.subList(upNextStart, windows.size), row)
    }
}

private fun LazyListScope.queueRows(
    windows: List<Timeline.Window>,
    row: @Composable LazyItemScope.(Timeline.Window) -> Unit,
) {
    items(
        items = windows,
        key = { window -> window.queueItemKey },
        contentType = { "queue_item" },
        itemContent = row,
    )
}

@Composable
private fun UpNextTitle() {
    Text(
        text = stringResource(R.string.queue_up_next),
        style = MaterialTheme.typography.groupTitle,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** Alça de arrastar. O leitor de tela, que não arrasta, recebe mover para cima e para baixo. */
@Composable
private fun QueueDragHandle(
    onMove: (step: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reorderText = stringResource(R.string.content_desc_reorder_track)
    val moveUpText = stringResource(R.string.queue_move_up)
    val moveDownText = stringResource(R.string.queue_move_down)
    Box(
        modifier = modifier
            .size(DragHandleSize)
            .semantics {
                contentDescription = reorderText
                customActions = listOf(
                    CustomAccessibilityAction(moveUpText) { onMove(-1); true },
                    CustomAccessibilityAction(moveDownText) { onMove(1); true },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.drag_handle),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
