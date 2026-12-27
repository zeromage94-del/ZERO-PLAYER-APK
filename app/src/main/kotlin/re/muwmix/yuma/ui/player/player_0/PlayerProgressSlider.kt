package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun PlayerProgressSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeStarted: () -> Unit,
    onValueChangeFinished: () -> Unit,
    accentColor: Color,
    progressFractionProvider: () -> Float,
    trackKey: String,
    markerMs: Long?,
    durationMs: Long,
    maxRange: Float,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var isPressed by remember { mutableStateOf(false) }
    var isDragged by remember { mutableStateOf(false) }
    val isInteracting = isPressed || isDragged

    val trackHeight by animateDpAsState(
        targetValue = if (isInteracting) 6.dp else 4.dp,
        animationSpec = tween(durationMillis = 250),
        label = "PlayerProgressSliderTrackHeight",
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isInteracting) 16.dp else 12.dp,
        animationSpec = tween(durationMillis = 150),
        label = "PlayerProgressSliderThumbSize",
    )

    val targetMarkerStart = if (markerMs != null && durationMs > 0L && maxRange > 0f) {
        (markerMs / maxRange).coerceIn(0f, 1f)
    } else {
        1f
    }
    val markerStartAnimatable = remember(trackKey, durationMs) { Animatable(targetMarkerStart) }
    LaunchedEffect(trackKey, durationMs, targetMarkerStart) {
        markerStartAnimatable.animateTo(
            targetValue = targetMarkerStart,
            animationSpec = tween(durationMillis = 220, easing = LinearEasing),
        )
    }

    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeStarted by rememberUpdatedState(onValueChangeStarted)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val currentValueRange by rememberUpdatedState(valueRange)
    val currentMarkerMs by rememberUpdatedState(markerMs)
    val haptic = LocalHapticFeedback.current
    var lastDragValue by remember { mutableStateOf<Float?>(null) }

    val rangeSpan = valueRange.endInclusive - valueRange.start
    val currentFraction = if (rangeSpan > 0f) {
        ((value - valueRange.start) / rangeSpan).coerceIn(0f, 1f)
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(PlayerSeekBarDefaults.TouchTargetHeight)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(currentFraction, 0f..1f)
            }
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isPressed = true
                                    val released = tryAwaitRelease()
                                    isPressed = false
                                    if (released) {
                                        currentOnValueChangeFinished()
                                    }
                                },
                                onTap = { offset ->
                                    currentOnValueChangeStarted()
                                    val range = currentValueRange
                                    val span = range.endInclusive - range.start
                                    val fraction = if (size.width > 0) (offset.x / size.width.toFloat()).coerceIn(0f, 1f) else 0f
                                    val newValue = if (span > 0f) (range.start + fraction * span).coerceIn(range) else range.start
                                    currentOnValueChange(newValue)
                                    currentOnValueChangeFinished()
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { offset ->
                                    isPressed = false
                                    isDragged = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnValueChangeStarted()
                                    val range = currentValueRange
                                    val span = range.endInclusive - range.start
                                    val fraction = if (size.width > 0) (offset.x / size.width.toFloat()).coerceIn(0f, 1f) else 0f
                                    val newValue = if (span > 0f) (range.start + fraction * span).coerceIn(range) else range.start
                                    lastDragValue = newValue
                                    currentOnValueChange(newValue)
                                },
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    val range = currentValueRange
                                    val span = range.endInclusive - range.start
                                    val fraction = if (size.width > 0) (change.position.x / size.width.toFloat()).coerceIn(0f, 1f) else 0f
                                    val newValue = if (span > 0f) (range.start + fraction * span).coerceIn(range) else range.start
                                    val marker = currentMarkerMs?.toFloat()
                                    val prev = lastDragValue
                                    if (marker != null && prev != null && ((prev < marker && newValue >= marker) || (prev > marker && newValue <= marker))) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    lastDragValue = newValue
                                    currentOnValueChange(newValue)
                                },
                                onDragEnd = {
                                    isDragged = false
                                    lastDragValue = null
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnValueChangeFinished()
                                },
                                onDragCancel = {
                                    isDragged = false
                                    lastDragValue = null
                                    currentOnValueChangeFinished()
                                },
                            )
                        }
                } else Modifier
            ),
    ) {
        val trackHeightPx = trackHeight.toPx()
        val top = (size.height - trackHeightPx) / 2f

        drawRoundRect(
            color = PlayerColors.Text.copy(alpha = 0.22f),
            topLeft = Offset(0f, top),
            size = Size(size.width, trackHeightPx),
            cornerRadius = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f),
        )

        val animatedMarkerStart = markerStartAnimatable.value
        if (animatedMarkerStart < 0.999f) {
            val startX = size.width * animatedMarkerStart
            drawRoundRect(
                color = PlayerColors.Text.copy(alpha = 0.35f),
                topLeft = Offset(startX, top),
                size = Size(size.width - startX, trackHeightPx),
                cornerRadius = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f),
            )
        }

        val fraction = progressFractionProvider()
        val fillWidth = size.width * fraction
        drawRoundRect(
            color = accentColor,
            topLeft = Offset(0f, top),
            size = Size(fillWidth, trackHeightPx),
            cornerRadius = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f),
        )
        val thumbRadius = thumbSize.toPx() / 2f
        drawCircle(
            color = accentColor,
            radius = thumbRadius,
            center = Offset(fillWidth.coerceAtMost(size.width - thumbRadius).coerceAtLeast(thumbRadius), size.height / 2f),
        )
    }
}
