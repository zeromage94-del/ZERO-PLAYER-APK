/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.download.DownloadBatchSummary
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.TestThemeWrapper
import re.muwmix.yuma.ui.theme.ThemePreviews
import re.muwmix.yuma.ui.theme.YumaSegmentPosition
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.theme.yumaGlassCard
import kotlin.math.roundToInt

private const val AUTO_DISMISS_DELAY_MS = 6_000L
private const val SWIPE_DISMISS_THRESHOLD_PX = -72f

@Immutable
sealed interface DownloadPopupState {
    @Immutable
    data class Active(
        val activeCount: Int,
        val finishedCount: Int,
        val totalCount: Int,
        val progress: Float,
        val contextLabel: String? = null,
        val formatLabel: String? = null,
    ) : DownloadPopupState

    @Immutable
    data class Summary(
        val summary: DownloadBatchSummary,
        val contextLabel: String? = null,
        val formatLabel: String? = null,
    ) : DownloadPopupState
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DownloadBatchSummaryPopup(
    state: DownloadPopupState?,
    onOpenDownloads: () -> Unit,
    onCancelDownloads: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRetryFailed: (() -> Unit)? = null,
) {
    var lastState by remember { mutableStateOf<DownloadPopupState?>(null) }
    if (state != null) {
        lastState = state
    }

    val summaryTimestampMs = (state as? DownloadPopupState.Summary)?.summary?.timestampMs
    LaunchedEffect(summaryTimestampMs) {
        if (summaryTimestampMs != null) {
            delay(AUTO_DISMISS_DELAY_MS)
            onDismiss()
        }
    }

    val disableAnimations = LocalAnimationsDisabled.current
    val motionScheme = MaterialTheme.motionScheme
    val enterTransition =
        if (disableAnimations) {
            fadeIn(tween(0))
        } else {
            slideInVertically(animationSpec = motionScheme.defaultSpatialSpec()) { -it } +
                fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
        }
    val exitTransition =
        if (disableAnimations) {
            fadeOut(tween(0))
        } else {
            slideOutVertically(animationSpec = motionScheme.fastSpatialSpec()) { -it } +
                fadeOut(animationSpec = motionScheme.fastEffectsSpec())
        }

    AnimatedVisibility(
        visible = state != null,
        modifier = modifier,
        enter = enterTransition,
        exit = exitTransition,
        label = "downloadBatchSummaryPopup",
    ) {
        lastState?.let { activeState ->
            DownloadBatchBannerCard(
                state = activeState,
                onOpenDownloads = onOpenDownloads,
                onCancelDownloads = onCancelDownloads,
                onDismiss = onDismiss,
                onRetryFailed = onRetryFailed,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadBatchBannerCard(
    state: DownloadPopupState,
    onOpenDownloads: () -> Unit,
    onCancelDownloads: () -> Unit,
    onDismiss: () -> Unit,
    onRetryFailed: (() -> Unit)? = null,
) {
    val hasFailures = state is DownloadPopupState.Summary && state.summary.failed > 0
    val cardShape = RoundedCornerShape(SettingsDimensions.SegmentedCornerLarge)
    val badgeShape = MaterialTheme.shapes.medium
    val yumaColors = LocalYumaColors.current
    val disableAnimations = LocalAnimationsDisabled.current
    val motionScheme = MaterialTheme.motionScheme

    val borderColor =
        if (hasFailures) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        } else {
            yumaColors.glassBorder
        }
    val iconContainerColor =
        if (hasFailures) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
    val iconTint =
        if (hasFailures) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        }
    val statusIconRes =
        when (state) {
            is DownloadPopupState.Active -> R.drawable.download
            is DownloadPopupState.Summary ->
                if (state.summary.failed > 0) R.drawable.error else R.drawable.check
        }
    val titleText =
        when (state) {
            is DownloadPopupState.Active -> {
                val base = stringResource(R.string.download_batch_active_title)
                val withFormat = state.formatLabel?.takeIf(String::isNotBlank)?.let { "$base $it" } ?: base
                state.contextLabel?.takeIf(String::isNotBlank)?.let { "$withFormat · $it" } ?: withFormat
            }
            is DownloadPopupState.Summary -> {
                val summary = state.summary
                val base =
                    when {
                        summary.failed == 0 -> stringResource(R.string.download_complete)
                        summary.completed == 0 -> stringResource(R.string.download_batch_failed_title)
                        else -> stringResource(R.string.download_batch_partial_title)
                    }
                val withFormat = state.formatLabel?.takeIf(String::isNotBlank)?.let { "$base ($it)" } ?: base
                state.contextLabel?.takeIf(String::isNotBlank)?.let { "$withFormat · $it" } ?: withFormat
            }
        }
    val subtitleText =
        when (state) {
            is DownloadPopupState.Active -> {
                val percent = (state.progress.coerceIn(0f, 1f) * 100f).roundToInt()
                stringResource(
                    R.string.download_batch_active_progress,
                    state.finishedCount,
                    state.totalCount,
                    percent,
                )
            }
            is DownloadPopupState.Summary -> {
                val summary = state.summary
                val failuresLabel =
                    if (summary.failed > 0) {
                        pluralStringResource(R.plurals.download_batch_failures_short, summary.failed, summary.failed)
                    } else {
                        null
                    }
                val qualityParts = buildList {
                    if (summary.hiRes24Bit > 0) add("${summary.hiRes24Bit} Hi-Res 24-bit")
                    if (summary.cd16Bit > 0) add("${summary.cd16Bit} CD 16-bit")
                    if (summary.youtubeFallback > 0) add("${summary.youtubeFallback} YouTube")
                    if (failuresLabel != null) add(failuresLabel)
                }
                val baseText =
                    if (qualityParts.isNotEmpty() && (summary.hiRes24Bit > 0 || summary.cd16Bit > 0 || summary.youtubeFallback > 0)) {
                        qualityParts.joinToString(" · ")
                    } else {
                        when {
                            summary.failed == 0 -> stringResource(R.string.download_batch_completed_only, summary.completed)
                            summary.completed == 0 -> stringResource(R.string.download_batch_failed_only, summary.failed)
                            else -> stringResource(R.string.download_batch_mixed_counts, summary.completed, summary.failed)
                        }
                    }
                if (summary.matchFailed > 0) {
                    "$baseText · ${stringResource(R.string.download_batch_match_failed_suffix, summary.matchFailed)}"
                } else {
                    baseText
                }
            }
        }

    val targetProgress = (state as? DownloadPopupState.Active)?.progress?.coerceIn(0f, 1f) ?: 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (disableAnimations) tween(0) else motionScheme.defaultEffectsSpec(),
        label = "downloadBatchProgress",
    )

    val dragOffsetY = remember { Animatable(0f) }
    val dragScope = rememberCoroutineScope()

    Column(
        modifier =
            Modifier
                .statusBarsPadding()
                .padding(
                    horizontal = SettingsDimensions.ScreenHorizontalPadding,
                    vertical = 8.dp,
                )
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val y = dragOffsetY.value
                    translationY = y
                    alpha = (1f + y / 180f).coerceIn(0.25f, 1f)
                }
                .yumaClickable(onClick = onOpenDownloads)
                .yumaGlassCard(
                    shape = cardShape,
                    backgroundColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                    borderColor = borderColor,
                    position = YumaSegmentPosition.Single,
                )
                .clip(cardShape)
                .pointerInput(onDismiss, disableAnimations) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragScope.launch { dragOffsetY.snapTo(0f) }
                        },
                        onDragEnd = {
                            if (dragOffsetY.value < SWIPE_DISMISS_THRESHOLD_PX) {
                                onDismiss()
                            } else {
                                dragScope.launch {
                                    if (disableAnimations) {
                                        dragOffsetY.snapTo(0f)
                                    } else {
                                        dragOffsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            dragScope.launch {
                                if (disableAnimations) {
                                    dragOffsetY.snapTo(0f)
                                } else {
                                    dragOffsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                }
                            }
                        },
                        onVerticalDrag = { _, dragAmount ->
                            val next = (dragOffsetY.value + dragAmount).coerceAtMost(0f)
                            dragScope.launch { dragOffsetY.snapTo(next) }
                        },
                    )
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(38.dp)
                        .clip(badgeShape)
                        .background(iconContainerColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(statusIconRes),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (hasFailures) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            FilledTonalButton(
                onClick =
                    when (state) {
                        is DownloadPopupState.Active -> onCancelDownloads
                        is DownloadPopupState.Summary ->
                            if (hasFailures && onRetryFailed != null) onRetryFailed else onOpenDownloads
                    },
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors =
                    if (hasFailures) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
            ) {
                Text(
                    text =
                        stringResource(
                            when (state) {
                                is DownloadPopupState.Active -> R.string.download_batch_cancel
                                is DownloadPopupState.Summary ->
                                    if (hasFailures && onRetryFailed != null) R.string.download_batch_retry_failed else R.string.download_batch_open
                            },
                        ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier =
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape),
            ) {
                Icon(
                    painter = painterResource(R.drawable.close),
                    contentDescription = stringResource(R.string.download_batch_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = state is DownloadPopupState.Active,
            enter =
                if (disableAnimations) {
                    fadeIn(tween(0))
                } else {
                    expandVertically(animationSpec = motionScheme.defaultSpatialSpec()) +
                        fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
                },
            exit =
                if (disableAnimations) {
                    fadeOut(tween(0))
                } else {
                    shrinkVertically(animationSpec = motionScheme.fastSpatialSpec()) +
                        fadeOut(animationSpec = motionScheme.fastEffectsSpec())
                },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
        }
    }
}

@ThemePreviews
@Composable
private fun DownloadBatchSummaryPopupActivePreview() {
    TestThemeWrapper {
        DownloadBatchSummaryPopup(
            state =
                DownloadPopupState.Active(
                    activeCount = 9,
                    finishedCount = 3,
                    totalCount = 12,
                    progress = 0.35f,
                ),
            onOpenDownloads = {},
            onCancelDownloads = {},
            onDismiss = {},
        )
    }
}

@ThemePreviews
@Composable
private fun DownloadBatchSummaryPopupSuccessPreview() {
    TestThemeWrapper {
        DownloadBatchSummaryPopup(
            state = DownloadPopupState.Summary(DownloadBatchSummary(completed = 12, failed = 0, timestampMs = 1L)),
            onOpenDownloads = {},
            onCancelDownloads = {},
            onDismiss = {},
        )
    }
}

@ThemePreviews
@Composable
private fun DownloadBatchSummaryPopupPartialFailurePreview() {
    TestThemeWrapper {
        DownloadBatchSummaryPopup(
            state = DownloadPopupState.Summary(DownloadBatchSummary(completed = 9, failed = 3, timestampMs = 2L)),
            onOpenDownloads = {},
            onCancelDownloads = {},
            onDismiss = {},
        )
    }
}
