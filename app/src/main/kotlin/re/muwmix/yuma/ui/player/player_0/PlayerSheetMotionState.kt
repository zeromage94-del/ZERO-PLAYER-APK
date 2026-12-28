/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.snap
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.FloatingToolbarHorizontalPadding
import re.muwmix.yuma.ui.player.host.PlayerDockGeometry
import re.muwmix.yuma.ui.player.player_0.scoped.FullPlayerVisualState
import re.muwmix.yuma.ui.player.player_0.scoped.SheetMotionController
import re.muwmix.yuma.ui.player.player_0.scoped.SheetMotionSpecs
import re.muwmix.yuma.ui.player.player_0.scoped.SheetVisualState
import re.muwmix.yuma.ui.player.player_0.scoped.rememberFullPlayerVisualState
import re.muwmix.yuma.ui.player.player_0.scoped.rememberSheetVisualState
import re.muwmix.yuma.ui.state.PlayerSheetState
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.YdsInsets

private val TapSheetAnimationSpec: AnimationSpec<Float> = SheetMotionSpecs.sheet()

@Stable
internal class PlayerSheetMotionScope(
    val density: Density,
    val screenHeightDp: Dp,
    val screenHeightPx: Float,
    val screenWidthDp: Dp,
    val screenWidthPx: Float,
    val miniHeightPx: Float,
    val expandedY: Float,
    val collapsedY: Float,
    val scope: CoroutineScope,
    val mutatorMutex: MutatorMutex,
    val velocityTracker: VelocityTracker,
    val translationY: Animatable<Float, AnimationVector1D>,
    val expansionFraction: Animatable<Float, AnimationVector1D>,
    val visualOvershootScaleY: Animatable<Float, AnimationVector1D>,
    val offsetAnimatable: Animatable<Float, AnimationVector1D>,
    val lyricsFraction: Animatable<Float, AnimationVector1D>,
    val queueFraction: Animatable<Float, AnimationVector1D>,
    val lyricsFractionProvider: () -> Float,
    val queueFractionProvider: () -> Float,
    val isPreparingLyricsProvider: () -> Boolean,
    val isPreparingQueueProvider: () -> Boolean,
    val motionController: SheetMotionController,
    val sheetVisualState: SheetVisualState,
    val fullPlayerVisualState: FullPlayerVisualState,
    private val currentSheetStateState: MutableState<PlayerSheetState>,
    private val predictiveBackProgressState: MutableState<Float>,
    private val isSheetSettlingState: MutableState<Boolean>,
    val handleOpenQueue: () -> Unit,
    val handleCloseQueue: () -> Unit,
    val onOpenQueue: () -> Unit,
    val onCloseQueueClick: () -> Unit,
    private val settleJobRef: MutableState<Job?>,
    private val animationsDisabled: Boolean = false,
) {
    private val tapAnimationSpec: AnimationSpec<Float>
        get() = if (animationsDisabled) snap() else TapSheetAnimationSpec

    var currentSheetState: PlayerSheetState
        get() = currentSheetStateState.value
        set(value) {
            currentSheetStateState.value = value
        }

    var predictiveBackProgress: Float
        get() = predictiveBackProgressState.value
        set(value) {
            predictiveBackProgressState.value = value
        }

    var isSheetSettling: Boolean
        get() = isSheetSettlingState.value
        private set(value) {
            isSheetSettlingState.value = value
        }

    /** The finger is moving the player, the queue or the lyrics. */
    var isDragging by mutableStateOf(false)

    /** Something of the player is moving. To be read in a derived state: it depends on what changes every frame. */
    val isInMotion: Boolean
        get() =
            isDragging ||
                isSheetSettling ||
                translationY.isRunning ||
                expansionFraction.isRunning ||
                lyricsFraction.isRunning ||
                queueFraction.isRunning ||
                visualOvershootScaleY.isRunning ||
                offsetAnimatable.isRunning ||
                isPreparingLyricsProvider() ||
                isPreparingQueueProvider() ||
                predictiveBackProgress > 0f

    fun collapse(initialVelocity: Float = translationY.velocity) = settle(expanded = false, initialVelocity = initialVelocity)

    fun expand(initialVelocity: Float = translationY.velocity) = settle(expanded = true, initialVelocity = initialVelocity)

    /** Answers at once, also in the middle of the opposite movement, which goes on from its current speed. */
    internal fun settle(expanded: Boolean, initialVelocity: Float = translationY.velocity) {
        settleJobRef.value?.cancel()
        val job =
            scope.launch {
                isSheetSettlingState.value = true
                try {
                    motionController.animateTo(
                        targetExpanded = expanded,
                        canExpand = true,
                        collapsedY = collapsedY,
                        animationSpec = tapAnimationSpec,
                        initialVelocity = initialVelocity,
                    )
                    currentSheetState = if (expanded) PlayerSheetState.EXPANDED else PlayerSheetState.COLLAPSED
                } finally {
                    if (settleJobRef.value === coroutineContext[Job]) isSheetSettlingState.value = false
                }
            }
        settleJobRef.value = job
    }
}

@Composable
internal fun rememberPlayerSheetMotionScope(
    state: PlayerUiState,
    maxHeight: Dp,
    maxWidth: Dp,
    bottomBarHeight: Dp,
    useRail: Boolean = false,
    collapsedHorizontalInset: Dp = FloatingToolbarHorizontalPadding,
    density: Density,
    onExpansionFractionChanged: (Float) -> Unit,
    onCloseLyricsClick: () -> Unit,
    onOpenQueue: () -> Unit,
    onCloseQueueClick: () -> Unit,
): PlayerSheetMotionScope {
    val currentState by rememberUpdatedState(state)
    val animationsDisabled = LocalAnimationsDisabled.current
    val currentOnExpansionFractionChanged by rememberUpdatedState(onExpansionFractionChanged)
    val currentOnCloseLyricsClick by rememberUpdatedState(onCloseLyricsClick)
    val currentOnOpenQueue by rememberUpdatedState(onOpenQueue)
    val currentOnCloseQueueClick by rememberUpdatedState(onCloseQueueClick)

    val screenHeightDp = maxHeight
    val screenHeightPx = with(density) { screenHeightDp.toPx() }
    val screenWidthDp = maxWidth
    val screenWidthPx = with(density) { screenWidthDp.toPx() }

    val rawNavBarsPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val safeBottomPadding = if (useRail) rawNavBarsPadding else YdsInsets.safeBottomPadding()
    val miniHeightPx = with(density) { PlayerDockGeometry.miniPlayerHeight.toPx() }

    val expandedY = 0f

    val totalOffsetPx = with(density) {
        PlayerDockGeometry.sheetCollapsedOffset(
            safeBottomPadding = safeBottomPadding,
            bottomBarHeight = bottomBarHeight,
        ).toPx()
    }

    val collapsedY = if (state.trackUrl.isEmpty()) {
        screenHeightPx
    } else {
        screenHeightPx - totalOffsetPx
    }

    val scope = rememberCoroutineScope()
    val mutatorMutex = remember { MutatorMutex() }
    val lyricsMutex = remember { MutatorMutex() }
    val queueMutex = remember { MutatorMutex() }
    val velocityTracker = remember { VelocityTracker() }

    val currentSheetStateState = remember { mutableStateOf(PlayerSheetState.COLLAPSED) }
    var currentSheetState by currentSheetStateState
    val translationY = remember { Animatable(collapsedY) }
    val expansionFraction = remember { Animatable(0f) }
    val visualOvershootScaleY = remember { Animatable(1f) }
    val predictiveBackProgressState = remember { mutableFloatStateOf(0f) }
    val isSheetSettlingState = remember { mutableStateOf(false) }
    val settleJobRef = remember { mutableStateOf<Job?>(null) }
    val predictiveBackProgressProvider = remember { { predictiveBackProgressState.floatValue } }

    val offsetAnimatable = remember { Animatable(0f) }

    // Reset determinístico do deslocamento horizontal do mini-player quando a faixa muda ou volta após Desfazer.
    LaunchedEffect(state.trackUrl) {
        if (state.trackUrl.isNotEmpty() && offsetAnimatable.value != 0f) {
            offsetAnimatable.snapTo(0f)
        }
    }

    val lyricsFraction = remember { Animatable(0f) }
    val queueFraction = remember { Animatable(0f) }
    val isPreparingLyricsState = remember { mutableStateOf(false) }
    val isPreparingQueueState = remember { mutableStateOf(false) }

    LaunchedEffect(state.isLyricsVisible, animationsDisabled) {
        lyricsMutex.mutate {
            if (state.isLyricsVisible) {
                if (animationsDisabled) {
                    isPreparingLyricsState.value = false
                    lyricsFraction.snapTo(1f)
                } else if (lyricsFraction.value <= 0.001f) {
                    isPreparingLyricsState.value = true
                    try {
                        withFrameNanos { }
                        withFrameNanos { }
                        lyricsFraction.animateTo(
                            targetValue = 1f,
                            animationSpec = SheetMotionSpecs.layer
                        )
                    } finally {
                        isPreparingLyricsState.value = false
                    }
                } else {
                    lyricsFraction.animateTo(
                        targetValue = 1f,
                        animationSpec = SheetMotionSpecs.layer
                    )
                }
            } else {
                isPreparingLyricsState.value = false
                if (animationsDisabled) {
                    lyricsFraction.snapTo(0f)
                } else {
                    lyricsFraction.animateTo(
                        targetValue = 0f,
                        animationSpec = SheetMotionSpecs.layer
                    )
                }
            }
        }
    }

    LaunchedEffect(state.isQueueVisible, animationsDisabled) {
        queueMutex.mutate {
            if (!state.isQueueVisible) {
                isPreparingQueueState.value = false
                if (animationsDisabled) {
                    if (queueFraction.value != 0f) queueFraction.snapTo(0f)
                } else if (queueFraction.value != 0f) {
                    // A posição, não o alvo: quem fechou já apontou para 0 e este bloco acaba de cancelar a animação.
                    queueFraction.animateTo(
                        targetValue = 0f,
                        animationSpec = SheetMotionSpecs.layer
                    )
                }
            } else {
                if (animationsDisabled) {
                    isPreparingQueueState.value = false
                    if (queueFraction.value < 0.05f) queueFraction.snapTo(0.45f)
                } else if (queueFraction.value <= 0.001f) {
                    isPreparingQueueState.value = true
                    try {
                        withFrameNanos { }
                        withFrameNanos { }
                        queueFraction.animateTo(
                            targetValue = 0.45f,
                            animationSpec = SheetMotionSpecs.layer
                        )
                    } finally {
                        isPreparingQueueState.value = false
                    }
                } else if (queueFraction.value < 0.05f && queueFraction.targetValue < 0.05f) {
                    queueFraction.animateTo(
                        targetValue = 0.45f,
                        animationSpec = SheetMotionSpecs.layer
                    )
                }
            }
        }
    }

    val lyricsFractionProvider = { lyricsFraction.value }
    val queueFractionProvider = { queueFraction.value }
    val isPreparingLyricsProvider = { isPreparingLyricsState.value }
    val isPreparingQueueProvider = { isPreparingQueueState.value }

    val handleOpenQueue: () -> Unit = {
        scope.launch {
            queueMutex.mutate {
                val target = if (queueFraction.value < 0.40f) 0.45f else 1f
                if (animationsDisabled) {
                    isPreparingQueueState.value = false
                    queueFraction.snapTo(target)
                } else if (queueFraction.value <= 0.001f) {
                    isPreparingQueueState.value = true
                    try {
                        withFrameNanos { }
                        withFrameNanos { }
                        if (currentState.isQueueVisible) {
                            queueFraction.animateTo(
                                targetValue = target,
                                animationSpec = SheetMotionSpecs.layer
                            )
                        }
                    } finally {
                        isPreparingQueueState.value = false
                    }
                } else {
                    queueFraction.animateTo(
                        targetValue = target,
                        animationSpec = SheetMotionSpecs.layer
                    )
                }
            }
        }
        currentOnOpenQueue()
    }

    val handleCloseQueue: () -> Unit = {
        scope.launch {
            queueMutex.mutate {
                isPreparingQueueState.value = false
                if (animationsDisabled) {
                    queueFraction.snapTo(0f)
                } else {
                    queueFraction.animateTo(
                        targetValue = 0f,
                        animationSpec = SheetMotionSpecs.layer
                    )
                }
            }
        }
        currentOnCloseQueueClick()
    }

    // Coletor único de expansionFraction (elimina o segundo snapshotFlow duplicado).
    LaunchedEffect(Unit) {
        snapshotFlow { expansionFraction.value }.collect { fraction ->
            currentOnExpansionFractionChanged(fraction)
            if (fraction == 0f) {
                if (currentState.isLyricsVisible) {
                    currentOnCloseLyricsClick()
                }
                if (currentState.isQueueVisible) {
                    currentOnCloseQueueClick()
                }
                if (lyricsFraction.value > 0f) {
                    lyricsMutex.mutate { lyricsFraction.snapTo(0f) }
                }
                if (queueFraction.value > 0f) {
                    queueMutex.mutate { queueFraction.snapTo(0f) }
                }
            }
        }
    }

    val motionController = remember(translationY, expansionFraction, mutatorMutex) {
        SheetMotionController(
            translationY = translationY,
            expansionFraction = expansionFraction,
            mutex = mutatorMutex,
            defaultAnimationSpec = SheetMotionSpecs.sheet(),
            expandedY = expandedY
        )
    }

    LaunchedEffect(collapsedY, motionController, animationsDisabled) {
        if (currentSheetState == PlayerSheetState.COLLAPSED) {
            if (translationY.value >= screenHeightPx - 1f && collapsedY < screenHeightPx) {
                if (animationsDisabled) {
                    mutatorMutex.mutate { translationY.snapTo(collapsedY) }
                } else {
                    mutatorMutex.mutate { translationY.animateTo(collapsedY, SheetMotionSpecs.sheet()) }
                }
                return@LaunchedEffect
            }
        }
        // Outside this effect: the next change of place must take over the movement with its speed, not cancel it.
        scope.launch { motionController.syncToExpansion(collapsedY) }
    }

    val sheetVisualState = rememberSheetVisualState(
        showPlayerContentArea = true,
        collapsedStateHorizontalPadding = collapsedHorizontalInset,
        predictiveBackCollapseProgress = predictiveBackProgressProvider,
        currentSheetContentState = currentSheetState,
        playerContentExpansionFraction = expansionFraction,
        containerHeight = screenHeightDp,
        currentSheetTranslationY = translationY,
        sheetCollapsedTargetY = collapsedY,
        isPlaying = state.isPlaying,
        hasCurrentSong = true
    )

    val fullPlayerVisualState = rememberFullPlayerVisualState(
        expansionFraction = expansionFraction,
        initialOffsetY = 150f
    )

    val motionScope =
        remember(
            density,
            screenHeightDp,
            screenHeightPx,
            screenWidthDp,
            screenWidthPx,
            miniHeightPx,
            expandedY,
            collapsedY,
            scope,
            mutatorMutex,
            velocityTracker,
            translationY,
            expansionFraction,
            visualOvershootScaleY,
            offsetAnimatable,
            lyricsFraction,
            queueFraction,
            motionController,
            sheetVisualState,
            fullPlayerVisualState,
            animationsDisabled,
        ) {
            PlayerSheetMotionScope(
                density = density,
                screenHeightDp = screenHeightDp,
                screenHeightPx = screenHeightPx,
                screenWidthDp = screenWidthDp,
                screenWidthPx = screenWidthPx,
                miniHeightPx = miniHeightPx,
                expandedY = expandedY,
                collapsedY = collapsedY,
                scope = scope,
                mutatorMutex = mutatorMutex,
                velocityTracker = velocityTracker,
                translationY = translationY,
                expansionFraction = expansionFraction,
                visualOvershootScaleY = visualOvershootScaleY,
                offsetAnimatable = offsetAnimatable,
                lyricsFraction = lyricsFraction,
                queueFraction = queueFraction,
                lyricsFractionProvider = lyricsFractionProvider,
                queueFractionProvider = queueFractionProvider,
                isPreparingLyricsProvider = isPreparingLyricsProvider,
                isPreparingQueueProvider = isPreparingQueueProvider,
                motionController = motionController,
                sheetVisualState = sheetVisualState,
                fullPlayerVisualState = fullPlayerVisualState,
                currentSheetStateState = currentSheetStateState,
                predictiveBackProgressState = predictiveBackProgressState,
                isSheetSettlingState = isSheetSettlingState,
                handleOpenQueue = handleOpenQueue,
                handleCloseQueue = handleCloseQueue,
                onOpenQueue = { currentOnOpenQueue() },
                onCloseQueueClick = { currentOnCloseQueueClick() },
                settleJobRef = settleJobRef,
                animationsDisabled = animationsDisabled,
            )
        }

    // Roteia isSheetCollapseRequested pelo mesmo settleJob / isSheetSettlingState para evitar corridas.
    LaunchedEffect(state.isSheetCollapseRequested, motionScope) {
        if (state.isSheetCollapseRequested) {
            if (currentSheetState == PlayerSheetState.EXPANDED || expansionFraction.value > 0.01f) {
                motionScope.collapse()
            }
        }
    }

    return motionScope
}
