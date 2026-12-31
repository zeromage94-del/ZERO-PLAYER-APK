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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import re.muwmix.yuma.R
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.skin.SeekFrame
import re.muwmix.yuma.ui.skin.SeekPathCache
import re.muwmix.yuma.ui.skin.drawSeekTrack
import re.muwmix.yuma.ui.theme.LocalZeroSkin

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

    val skin = LocalZeroSkin.current
    val palette = PlayerColors.Palette
    val seekPaths = remember { SeekPathCache() }
    val seekBarLabel = stringResource(R.string.player_seek_bar_description)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(PlayerSeekBarDefaults.TouchTargetHeight)
            .semantics {
                contentDescription = seekBarLabel
                progressBarRangeInfo = ProgressBarRangeInfo(currentFraction, 0f..1f)
                if (enabled) {
                    setProgress { targetFraction ->
                        val clamped = targetFraction.coerceIn(0f, 1f)
                        val range = currentValueRange
                        val span = range.endInclusive - range.start
                        val newValue = if (span > 0f) (range.start + clamped * span).coerceIn(range) else range.start
                        currentOnValueChangeStarted()
                        currentOnValueChange(newValue)
                        currentOnValueChangeFinished()
                        true
                    }
                }
            }
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    isPressed = true
                                    tryAwaitRelease()
                                    isPressed = false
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
        drawSeekTrack(
            skin = skin,
            frame =
                SeekFrame(
                    fraction = progressFractionProvider(),
                    markerStart = markerStartAnimatable.value,
                    trackHeight = trackHeight.toPx(),
                    thumbRadius = thumbSize.toPx() / 2f,
                    accent = accentColor,
                    palette = palette,
                ),
            cache = seekPaths,
        )
    }
}
