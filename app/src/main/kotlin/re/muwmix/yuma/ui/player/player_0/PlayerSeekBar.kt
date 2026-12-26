package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.R
import re.muwmix.yuma.playback.TransitionMarker
import re.muwmix.yuma.ui.player.player_0.buttons.SleepTimerTopBadge
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalArchiveTuneFontFamily
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

internal object PlayerSeekBarDefaults {
    val TouchTargetHeight = 24.dp
    val ProgressToTimeGap = 0.dp
    val CompactProgressToTimeGap = 0.dp
    val TimeRowLift = 8.dp
    val HorizontalPadding = 16.dp
}

internal fun resolveTransitionMarkerMs(
    marker: TransitionMarker?,
    currentTrackId: String,
    durationMs: Long,
): Long? = marker?.takeIf { it.mediaId == currentTrackId && it.positionMs in 1L until durationMs }?.positionMs

@Composable
fun PlayerSeekBar(
    state: PlayerUiState,
    playbackProgress: StateFlow<Long>,
    durationMs: Long,
    vibrantColor: Color,
    slideOffset: () -> Float,
    showCodecInfo: Boolean = false,
    codecInfo: String = "",
    sleepTimerRemainingSeconds: Int? = null,
    onOpenSleepTimer: () -> Unit = {},
    onSeek: (Float) -> Unit,
    onSeekStarted: () -> Unit,
    isVisible: Boolean = true,
    enabled: Boolean = true,
    codecFractionProvider: () -> Float = { 0f },
    onBadgeClick: () -> Unit = {},
) {
    var progressMs by remember { mutableLongStateOf(playbackProgress.value) }
    var sliderPosition by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var localSeekTarget by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(state.trackUrl) {
        progressMs = 0L
        sliderPosition = 0f
        localSeekTarget = null
        isDragging = false
    }

    LaunchedEffect(isVisible, playbackProgress, state.trackUrl) {
        if (!isVisible) return@LaunchedEffect

        playbackProgress.collect { current ->
            if (!isDragging && progressMs != current) {
                progressMs = current
            }
        }
    }

    val animatedAccentColor by animateColorAsState(
        targetValue = vibrantColor,
        animationSpec = tween(500),
        label = "AccentPaletteColor"
    )

    LaunchedEffect(progressMs) {
        localSeekTarget?.let { target ->
            if (abs(progressMs - target) < 1500f) {
                localSeekTarget = null
            }
        }
    }

    val maxRange = maxOf(1f, durationMs.toFloat())
    val baseProgress = when {
        durationMs == 0L -> 0f
        isDragging -> sliderPosition
        localSeekTarget != null -> localSeekTarget!!
        else -> progressMs.toFloat()
    }

    val markerMs = resolveTransitionMarkerMs(state.transitionMarker, state.trackUrl, durationMs)

    val animationsDisabled = LocalAnimationsDisabled.current
    val shouldSnap = isDragging || baseProgress <= 500f || !isVisible || animationsDisabled
    val progressTarget = baseProgress.coerceIn(0f, maxRange)
    // A posição chega a cada 250 ms e a barra deslizava 250 ms até ela: a animação nunca parava e a tela
    // inteira redesenhava a 120 Hz só para a barra andar alguns pixels. O mesmo deslize, a ~30 fps.
    var animatedProgress by remember { mutableFloatStateOf(progressTarget) }
    LaunchedEffect(progressTarget, shouldSnap, isVisible, animationsDisabled) {
        if (shouldSnap || abs(progressTarget - animatedProgress) > 2_000f) {
            animatedProgress = progressTarget
            return@LaunchedEffect
        }
        val from = animatedProgress
        val startNanos = System.nanoTime()
        while (true) {
            delay(ProgressFrameMs)
            val t = ((System.nanoTime() - startNanos) / 1_000_000f / ProgressGlideMs).coerceIn(0f, 1f)
            animatedProgress = from + (progressTarget - from) * t
            if (t >= 1f) break
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PlayerSeekBarDefaults.HorizontalPadding)
    ) {
        val progressFractionProvider = {
            (animatedProgress / maxRange).coerceIn(0f, 1f)
        }

        var sliderWidthPx by remember { mutableIntStateOf(0) }
        var tooltipWidthPx by remember { mutableIntStateOf(0) }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { sliderWidthPx = it.width },
        ) {
            PlayerProgressSlider(
                value = baseProgress.coerceIn(0f, maxRange),
                valueRange = 0f..maxRange,
                onValueChange = {
                    isDragging = true
                    localSeekTarget = null
                    sliderPosition = it
                },
                onValueChangeStarted = {
                    isDragging = true
                    localSeekTarget = null
                    onSeekStarted()
                },
                onValueChangeFinished = {
                    localSeekTarget = sliderPosition
                    isDragging = false
                    onSeek(sliderPosition)
                },
                accentColor = animatedAccentColor,
                progressFractionProvider = progressFractionProvider,
                trackKey = state.trackUrl,
                markerMs = markerMs,
                durationMs = durationMs,
                maxRange = maxRange,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val offset = slideOffset()
                        alpha = if (offset > 0.5f) ((offset - 0.5f) / 0.5f) else 0f
                    }
            )

            androidx.compose.animation.AnimatedVisibility(
                visible = isDragging && durationMs > 0L,
                enter = fadeIn(if (animationsDisabled) snap() else tween(120)),
                exit = fadeOut(if (animationsDisabled) snap() else tween(140)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged { tooltipWidthPx = it.width }
                    .graphicsLayer {
                        val fraction = (sliderPosition / maxRange).coerceIn(0f, 1f)
                        val maxX = (sliderWidthPx - tooltipWidthPx).coerceAtLeast(0).toFloat()
                        val rawX = fraction * sliderWidthPx - tooltipWidthPx / 2f
                        translationX = rawX.coerceIn(0f, maxX)
                        translationY = -30.dp.toPx()
                    },
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xE6141418), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = TimeUtils.formatMs(sliderPosition.toLong().coerceAtLeast(0L)),
                        color = Color.White,
                        fontFamily = LocalArchiveTuneFontFamily.current,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }

        val currentSecText by remember {
            derivedStateOf {
                val displayMs = if (isDragging) {
                    sliderPosition.toLong()
                } else {
                    progressMs
                }
                TimeUtils.formatMs(displayMs.coerceAtLeast(0L))
            }
        }

        val durationSecText = remember(durationMs) {
            TimeUtils.formatMs(durationMs)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = PlayerSeekBarDefaults.ProgressToTimeGap)
                .graphicsLayer {
                    val q = codecFractionProvider().coerceIn(0f, 1f)
                    val p = (q / 0.45f).coerceIn(0f, 1f)
                    val liftPx = PlayerSeekBarDefaults.TimeRowLift.toPx()
                    translationY = -p * liftPx

                    val offset = slideOffset()
                    alpha = if (offset > 0.5f) ((offset - 0.5f) / 0.5f) else 0f
                }
        ) {
            Text(
                text = currentSecText,
                color = Color(0x80FFFFFF),
                fontFamily = LocalArchiveTuneFontFamily.current,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterStart)
            )

            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isBadgeVisible = state.isMixing || (showCodecInfo && codecInfo.isNotEmpty())
                        // Enquanto o selo some, o texto fica como estava em vez de trocar no meio do fade.
                        var badgeMixing by remember { mutableStateOf(state.isMixing) }
                        if (isBadgeVisible) badgeMixing = state.isMixing
                        var badgeCodecInfo by remember { mutableStateOf(codecInfo) }
                        if (codecInfo.isNotEmpty()) badgeCodecInfo = codecInfo
                        AnimatedVisibility(
                            visible = isBadgeVisible,
                            enter = fadeIn(tween(300)),
                            exit = fadeOut(tween(300))
                        ) {
                            val badgeActionDesc = stringResource(R.string.content_desc_open_signal_path)
                            Box(
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics { contentDescription = badgeActionDesc }
                                    .yumaClickable(enabled = enabled, onClick = onBadgeClick),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color(0x1AFFFFFF), CircleShape)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AnimatedContent(
                                        targetState = badgeMixing,
                                        transitionSpec = {
                                            if (animationsDisabled) {
                                                fadeIn(snap()) togetherWith fadeOut(snap())
                                            } else {
                                                fadeIn(tween(240)) togetherWith fadeOut(tween(240))
                                            }
                                        },
                                        label = "QualityBadgeContent"
                                    ) { mixing ->
                                        if (mixing) {
                                            val pulseAlpha =
                                                if (isVisible && !animationsDisabled) {
                                                    val pulseTransition = rememberInfiniteTransition(label = "MixingPulse")
                                                    pulseTransition.animateFloat(
                                                        initialValue = 0.45f,
                                                        targetValue = 1.0f,
                                                        animationSpec = infiniteRepeatable(
                                                            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
                                                            repeatMode = RepeatMode.Reverse
                                                        ),
                                                        label = "MixingAlpha"
                                                    ).value
                                                } else {
                                                    0.85f
                                                }
                                            Text(
                                                text = stringResource(R.string.mixing),
                                                color = Color(0xCCFFFFFF),
                                                fontFamily = LocalArchiveTuneFontFamily.current,
                                                fontSize = 10.sp,
                                                modifier = Modifier.graphicsLayer { alpha = pulseAlpha }
                                            )
                                        } else {
                                            Text(
                                                text = badgeCodecInfo,
                                                color = Color(0xCCFFFFFF),
                                                fontFamily = LocalArchiveTuneFontFamily.current,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = state.isImmersiveEnabled && sleepTimerRemainingSeconds != null,
                            enter = fadeIn(tween(300)),
                            exit = fadeOut(tween(300))
                        ) {
                            SleepTimerTopBadge(
                                state = state,
                                onClick = onOpenSleepTimer,
                                enabled = enabled
                            )
                        }
                    }
            }

            Text(
                text = durationSecText,
                color = Color(0x80FFFFFF),
                fontFamily = LocalArchiveTuneFontFamily.current,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

/** ~30 fps: a barra anda menos de um pixel por quadro, mais quadros não se veem. */
private const val ProgressFrameMs = 33L

/** Igual ao intervalo de posição do player, para a barra chegar quando a próxima posição chega. */
private const val ProgressGlideMs = 250f
