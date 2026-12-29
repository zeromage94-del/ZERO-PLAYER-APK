/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0.full

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.DisablePlayerCoverAnimationsKey
import re.muwmix.yuma.ui.component.LikeBurstState
import re.muwmix.yuma.ui.player.player_0.FullPlayerMotionState
import re.muwmix.yuma.ui.player.player_0.LocalCoverMorphState
import re.muwmix.yuma.ui.player.player_0.PlayerColors
import re.muwmix.yuma.ui.player.player_0.PlayerCoverCard
import re.muwmix.yuma.ui.player.player_0.PlayerCoverGlow
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.player.player_0.playerArtworkFade
import re.muwmix.yuma.ui.skin.EclipseCorona
import re.muwmix.yuma.ui.skin.coverInset
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.utils.rememberPreference

/** A mesma margem do título e da barra de tempo. O CoverMorphLayer parte dela para animar a abertura. */
internal val FullPlayerCoverHorizontalPadding = 24.dp

@Composable
internal fun FullPlayerCoverSlot(
    state: PlayerUiState,
    playbackProgress: StateFlow<Long>,
    motionState: FullPlayerMotionState,
    rootCoordinates: LayoutCoordinates?,
    rootHeightPx: Float,
    safeWidthPx: Float,
    overlayHeaderHeightPx: Float,
    toolbarTopInRoot: Float,
    slideOffset: () -> Float,
    queueFractionProvider: () -> Float,
    lyricsFractionProvider: () -> Float = { 0f },
    onAction: (PlayerAction) -> Unit,
    likeBurst: LikeBurstState? = null,
    modifier: Modifier = Modifier,
    isWide: Boolean = false,
) {
    val globalDisableAnimations = LocalAnimationsDisabled.current
    val (disableCoverAnimationsPref) = rememberPreference(DisablePlayerCoverAnimationsKey, defaultValue = false)
    val disableCoverAnimations = globalDisableAnimations || disableCoverAnimationsPref

    val playPauseScaleState = rememberCoverPlayPauseScale(
        isPlaying = state.isPlaying,
        disabled = disableCoverAnimations || isWide,
    )
    val trackSwitchScale = remember { Animatable(1f) }
    val coroutineScope = rememberCoroutineScope()
    val coverMorphState = LocalCoverMorphState.current

    val isCoverGlowEnabled by remember(
        state.isAlbumCoverGlowEnabled,
        state.isPlaying,
        state.isImmersiveEnabled,
        motionState.isOverlayVisible,
        slideOffset,
        queueFractionProvider,
        lyricsFractionProvider,
    ) {
        derivedStateOf {
            val isCoverVisible = !state.isImmersiveEnabled && !motionState.isOverlayVisible
            isCoverVisible &&
                    state.isAlbumCoverGlowEnabled &&
                    state.isPlaying &&
                    slideOffset() > 0.95f &&
                    queueFractionProvider().coerceIn(0f, 1f) < 0.05f &&
                    lyricsFractionProvider().coerceIn(0f, 1f) < 0.05f
        }
    }

    val isPlayerOpen by remember(slideOffset) { derivedStateOf { slideOffset() >= 0.99f } }
    val skin = LocalZeroSkin.current
    val coverInset = skin.coverInset
    val coverInsetPx = with(LocalDensity.current) { coverInset.toPx() }

    var cardWidthPx by remember { mutableFloatStateOf(0f) }
    var cardTopInRoot by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = FullPlayerCoverHorizontalPadding)
            .onGloballyPositioned { slotCoords ->
                if (rootCoordinates != null && rootCoordinates.isAttached && slotCoords.isAttached) {
                    val top = rootCoordinates.localPositionOf(slotCoords, Offset.Zero).y
                    cardTopInRoot = top
                    if (top > 0f) {
                        coverMorphState?.updateCardTopPx(top)
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .onSizeChanged { size ->
                    cardWidthPx = if (size.width > 0) size.width.toFloat() else 0f
                }
                .onGloballyPositioned { coverCoords ->
                    if (rootCoordinates != null && rootCoordinates.isAttached && coverCoords.isAttached) {
                        val pos = rootCoordinates.localPositionOf(coverCoords, Offset.Zero)
                        val w = coverCoords.size.width.toFloat()
                        val h = coverCoords.size.height.toFloat()
                        if (w > 0f && h > 0f) {
                            coverMorphState?.updateCardRect(Rect(pos.x, pos.y, pos.x + w, pos.y + h).deflate(coverInsetPx))
                        }
                    }
                }
                .graphicsLayer {
                    val isCoverVisible = !state.isImmersiveEnabled && !motionState.isOverlayVisible
                    val effectiveScale = playPauseScaleState.value * trackSwitchScale.value
                    coverMorphState?.updateFullCardScale(playPauseScaleState.value)

                    val kinematics = calculateCoverKinematics(
                        q = if (isWide) 0f else queueFractionProvider().coerceIn(0f, 1f),
                        playPauseScale = effectiveScale,
                        isCoverVisible = isCoverVisible,
                        safeWidthPx = safeWidthPx,
                        cardWidthPx = cardWidthPx,
                        cardTopInRoot = cardTopInRoot,
                        toolbarTopInRoot = toolbarTopInRoot,
                        rootHeightPx = rootHeightPx,
                        overlayHeaderHeightPx = overlayHeaderHeightPx,
                        extraLiftPx = 40.dp.toPx(),
                        gapPx = 16.dp.toPx(),
                    )
                    val hideForMorph = !state.isImmersiveEnabled && (coverMorphState?.isMorphActive() == true)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    scaleX = kinematics.scale
                    scaleY = kinematics.scale
                    translationY = kinematics.translationY
                    // Deitado, a capa sai aos poucos para dar lugar à fila ou à letra.
                    val covered = if (isWide) maxOf(queueFractionProvider() / 0.45f, lyricsFractionProvider() * 2f).coerceIn(0f, 1f) else 0f
                    alpha = if (hideForMorph) 0f else kinematics.alpha * (1f - covered)
                }
        ) {
            if (skin == ZeroSkin.ECLIPSE) {
                EclipseProgress(
                    state = state,
                    playbackProgress = playbackProgress,
                    slideOffset = slideOffset,
                    // A capa se apaga para dar lugar à fila, e a coroa sai antes para não riscar o título.
                    modifier = Modifier.graphicsLayer { alpha = (1f - queueFractionProvider() / 0.3f).coerceIn(0f, 1f) },
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(coverInset)
                    .then(if (isWide) Modifier else Modifier.playerArtworkFade(queueFractionProvider))
            ) {
                PlayerCoverGlow(
                    coverUrl = state.coverUrl,
                    enabled = isCoverGlowEnabled,
                    modifier = Modifier.fillMaxSize(),
                )

                PlayerCoverCard(
                    coverUrl = state.coverUrl,
                    placeholderResId = state.placeholderResId,
                    gestureEnabled = motionState.coverGestureEnabled,
                    isPlaying = state.isPlaying && isPlayerOpen,
                    onCoverLoaded = {
                        if (!disableCoverAnimations) {
                            coroutineScope.launch {
                                trackSwitchScale.snapTo(0.88f)
                                trackSwitchScale.animateTo(
                                    targetValue = 1f,
                                    animationSpec = spring(
                                        dampingRatio = 0.58f,
                                        stiffness = 340f,
                                    )
                                )
                            }
                        }
                    },
                    onNext = { onAction(PlayerAction.Next) },
                    onPrevious = { onAction(PlayerAction.SkipPrevious) },
                    onDoubleTap = likeBurst?.let { burst ->
                        { position ->
                            burst.likeFromDoubleTap(position, state.isLiked) {
                                onAction(PlayerAction.Like)
                            }
                        }
                    }
                )
            }
        }
    }
}

/** Coroa em volta da capa. Só acompanha a música com o player aberto. */
@Composable
private fun EclipseProgress(
    state: PlayerUiState,
    playbackProgress: StateFlow<Long>,
    slideOffset: () -> Float,
    modifier: Modifier = Modifier,
) {
    val isOpen by remember(slideOffset) { derivedStateOf { slideOffset() > 0.5f } }
    var positionMs by remember { mutableLongStateOf(playbackProgress.value) }
    LaunchedEffect(isOpen, playbackProgress) {
        if (isOpen) playbackProgress.collect { positionMs = it }
    }
    val durationMs = state.durationMs
    EclipseCorona(
        progress = { if (durationMs > 0L) positionMs.toFloat() / durationMs else 0f },
        palette = PlayerColors.Palette,
        modifier = modifier,
    )
}
