package re.muwmix.yuma.ui.player.queue_0

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceAtLeast
import androidx.media3.common.Timeline
import kotlinx.coroutines.isActive
import re.muwmix.yuma.R
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.theme.ZeroRadius

@Composable
internal fun QueueItem(
    window: Timeline.Window,
    isActive: Boolean,
    isPlaying: Boolean,
    isDisliked: Boolean,
    isDragging: Boolean,
    cropToSquare: Boolean,
    itemWidthPx: Float,
    enableHapticFeedback: Boolean,
    hapticView: View,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    onToggleDislike: () -> Unit,
    dragHandle: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val metadata = window.mediaItem.metadata ?: return
    val dismissScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissOffsetAnimatable = remember(window.queueItemKey) { Animatable(0f) }
    var showRowMenu by remember { mutableStateOf(false) }
    val artists = remember(metadata) { metadata.artists.joinToString { it.name } }

    val dismissEnabled = !isDragging
    val dismissHandler =
        remember(window.queueItemKey, dismissEnabled, itemWidthPx, enableHapticFeedback) {
            if (dismissEnabled && itemWidthPx > 0f) {
                QueueItemDismissGestureHandler(
                    scope = dismissScope,
                    density = density,
                    hapticView = hapticView,
                    hapticFeedbackEnabled = enableHapticFeedback,
                    offsetAnimatable = dismissOffsetAnimatable,
                    itemWidthPx = itemWidthPx,
                    onDismiss = onRemove,
                )
            } else {
                null
            }
        }

    val isDismissActive by remember {
        derivedStateOf { dismissOffsetAnimatable.value != 0f }
    }

    val dismissGestureModifier =
        if (dismissEnabled && dismissHandler != null) {
            Modifier.pointerInput(window.queueItemKey, dismissHandler) {
                detectHorizontalDragGestures(
                    onDragStart = { dismissHandler.onDragStart() },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dismissHandler.onHorizontalDrag(dragAmount)
                    },
                    onDragEnd = { dismissHandler.onDragEnd() },
                    onDragCancel = { dismissHandler.onDragCancel() },
                )
            }
        } else {
            Modifier
        }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.weight(1f)) {
            if (isDismissActive) {
                QueueItemDismissReveal(
                    dismissHandler = dismissHandler,
                    dismissOffsetAnimatable = dismissOffsetAnimatable,
                    modifier = Modifier.matchParentSize(),
                )
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer { translationX = dismissOffsetAnimatable.value }
                        .then(dismissGestureModifier),
            ) {
                YumaTrackRow(
                    title = metadata.title,
                    subtitle = artists,
                    thumbnailUrl = metadata.thumbnailUrl,
                    durationMs = metadata.duration.coerceAtLeast(0) * 1000L,
                    isExplicit = metadata.explicit,
                    album = metadata.album?.title,
                    isActive = isActive,
                    isPlaying = isPlaying,
                    cropToSquare = cropToSquare,
                    onClick = { if (dismissOffsetAnimatable.value == 0f) onPlay() },
                    onLongClick = { if (dismissOffsetAnimatable.value == 0f) showRowMenu = true },
                    modifier = Modifier.graphicsLayer { alpha = if (isDisliked) 0.45f else 1f },
                )

                QueueItemMenu(
                    expanded = showRowMenu,
                    isDisliked = isDisliked,
                    onDismiss = { showRowMenu = false },
                    onToggleDislike = onToggleDislike,
                    onRemove = onRemove,
                )
            }
        }

        dragHandle()
    }
}

/** Abre ao segurar a linha. Repete o remover do gesto para quem usa leitor de tela. */
@Composable
private fun QueueItemMenu(
    expanded: Boolean,
    isDisliked: Boolean,
    onDismiss: () -> Unit,
    onToggleDislike: () -> Unit,
    onRemove: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ZeroRadius.Medium),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(if (isDisliked) R.string.remove_dislike else R.string.dislike)) },
            leadingIcon = {
                Icon(
                    imageVector = if (isDisliked) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown,
                    contentDescription = null,
                )
            },
            onClick = {
                onDismiss()
                onToggleDislike()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.remove_from_queue)) },
            leadingIcon = { Icon(painterResource(R.drawable.close), contentDescription = null) },
            onClick = {
                onDismiss()
                onRemove()
            },
        )
    }
}
