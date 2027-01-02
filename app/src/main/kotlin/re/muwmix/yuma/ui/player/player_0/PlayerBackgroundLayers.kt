/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.abs
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.component.LikeBurstState
import re.muwmix.yuma.ui.player.ambient.AmbientBackdrop
import re.muwmix.yuma.ui.player.ambient.FollowPicture
import re.muwmix.yuma.ui.player.ambient.rememberAmbientColors
import re.muwmix.yuma.ui.player.player_0.buttons.PlayerAction
import re.muwmix.yuma.ui.skin.PlayerSkinLayer
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroSkin

@Composable
fun PlayerBackgroundLayers(
    state: PlayerUiState,
    modifier: Modifier = Modifier,
    gradientColor: Color = Color(state.gradientColor),
    expansionFractionProvider: () -> Float = { 1f },
    lyricsFractionProvider: () -> Float = { if (state.isLyricsVisible) 1f else 0f },
    queueFractionProvider: () -> Float = { 0f },
    onColorsExtracted: (vibrant: Int, darkMuted: Int, gradient: Int) -> Unit = { _, _, _ -> },
    likeBurst: LikeBurstState? = null,
    onAction: (PlayerAction) -> Unit = {},
) {
    val currentState by rememberUpdatedState(state)
    val animationsDisabled = LocalAnimationsDisabled.current
    val skin = LocalZeroSkin.current
    // O Eclipse é preto puro: desenhar as cores da capa por baixo dele só gastaria bateria.
    val showsCoverColors = skin != ZeroSkin.ECLIPSE
    val isLiveBackgroundEnabled = state.isLiveBackgroundEnabled && showsCoverColors
    val currentExpansionProvider by rememberUpdatedState(expansionFractionProvider)
    val currentLyricsProvider by rememberUpdatedState(lyricsFractionProvider)
    val currentQueueProvider by rememberUpdatedState(queueFractionProvider)

    val blurOverlayAlpha by animateFloatAsState(
        targetValue = if (state.isBlurBackgroundEnabled) 1f else 0f,
        animationSpec = tween(500),
        label = "BlurOverlayTransition"
    )

    val isOverlayVisible by remember {
        derivedStateOf {
            currentState.isLyricsVisible || currentLyricsProvider() > 0.5f
        }
    }

    val isLayerOnScreen by remember {
        derivedStateOf { currentExpansionProvider() > 0.005f }
    }

    val needsBlur by remember {
        derivedStateOf {
            (currentState.isBlurBackgroundEnabled || blurOverlayAlpha > 0.005f) && isLayerOnScreen
        }
    }

    val immersiveTransitionAlpha by animateFloatAsState(
        targetValue = if (state.isImmersiveEnabled && !isOverlayVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "ImmersiveThemeTransition"
    )

    val carousel = LocalSongCarousel.current
    val currentCoverUrl by rememberUpdatedState(state.coverUrl)
    val targetUrl by remember(carousel) {
        derivedStateOf {
            val closestSlot = carousel?.slots?.minByOrNull { abs(carousel.offsetOf(it)) }
            closestSlot?.artworkUri?.trim()?.takeIf(String::isNotBlank)
                ?: currentCoverUrl.trim().takeIf(String::isNotBlank)
        }
    }
    val nextTargetUrl by remember(carousel) {
        derivedStateOf {
            carousel?.slots
                ?.firstOrNull { it.step == carousel.step + 1 }
                ?.artworkUri
                ?.trim()
                ?.takeIf(String::isNotBlank)
        }
    }

    key(state.trackUrl) {
        PlayerPaletteExtractor(
            targetUrl = targetUrl,
            trackUrl = state.trackUrl,
            nextUrl = nextTargetUrl,
            onColorsExtracted = onColorsExtracted
        )
    }

    val animatedBgColor by animateColorAsState(
        targetValue = gradientColor,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "VibrantGradientColor"
    )

    val glowTransition = animateFloatAsState(
        targetValue = if (state.isAlbumCoverGlowEnabled) 1f else 0f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "GlowInvertedBackgroundTransition"
    )

    val isGlowVisible by remember { derivedStateOf { glowTransition.value > 0.01f } }

    val shouldRenderHeavyBackground by remember {
        derivedStateOf { currentExpansionProvider() > 0.05f }
    }

    val ambientColors = rememberAmbientColors()
    if (shouldRenderHeavyBackground) {
        FollowPicture(colors = ambientColors, url = targetUrl.takeIf { isLiveBackgroundEnabled })
    }

    var backgroundRootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF080808))
            .onGloballyPositioned { backgroundRootCoordinates = it }
    ) {
        if (!isLiveBackgroundEnabled && showsCoverColors) {
            PlayerGradientBackdrop(
                carousel = carousel,
                animatedBgColor = animatedBgColor,
                glowTransition = glowTransition.value
            )
        }

        val isSheetSettled by remember {
            derivedStateOf { currentExpansionProvider() >= 0.99f }
        }

        if (isLiveBackgroundEnabled && shouldRenderHeavyBackground) {
            AmbientBackdrop(
                colors = ambientColors,
                modifier = Modifier.fillMaxSize(),
                // Só anima com o player totalmente aberto e tocando; congela durante o arrasto para manter 120 Hz.
                running = isLayerOnScreen && isSheetSettled && state.isPlaying && !animationsDisabled,
            )
            if (isGlowVisible) {
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val glowScrim = Brush.verticalGradient(
                                0.0f to Color(0xFF080808).copy(alpha = 0.85f),
                                0.45f to Color(0xFF080808).copy(alpha = 0.65f),
                                0.85f to Color.Transparent,
                                startY = 0f,
                                endY = size.height,
                            )
                            onDrawBehind {
                                drawRect(brush = glowScrim, alpha = glowTransition.value)
                            }
                        }
                )
            }
        }

        if (!shouldRenderHeavyBackground) {
            return@Box
        }

        if (showsCoverColors) {
            PlayerBlurBackdrop(
                carousel = carousel,
                targetUrl = targetUrl,
                needsBlur = needsBlur,
                blurOverlayAlpha = blurOverlayAlpha
            )
        }

        val base = PlayerColors.Base

        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val veil = Brush.verticalGradient(
                        0.0f to base.copy(alpha = 0.35f),
                        0.30f to base.copy(alpha = 0.55f),
                        0.58f to base.copy(alpha = 0.80f),
                        1.0f to base.copy(alpha = 0.96f),
                        startY = 0f,
                        endY = size.height,
                    )
                    onDrawBehind { drawRect(brush = veil) }
                },
        )
        PlayerSkinLayer(skin = skin, palette = PlayerColors.Palette, isPlaying = state.isPlaying, trackKey = state.trackUrl)

        // Read while drawing: the queue changes it on every frame.
        val queueArtworkFade = remember {
            { (1f - (currentQueueProvider() - 0.45f) / (0.85f - 0.45f)).coerceIn(0f, 1f) }
        }

        if (carousel != null && carousel.slots.isNotEmpty()) {
            PlayerImmersiveCoverCarousel(
                carousel = carousel,
                state = state,
                immersiveTransitionAlpha = immersiveTransitionAlpha,
                queueArtworkFade = queueArtworkFade,
                lyricsFractionProvider = lyricsFractionProvider,
                queueFractionProvider = queueFractionProvider,
                backgroundRootCoordinates = backgroundRootCoordinates,
                modifier = Modifier.align(Alignment.TopCenter),
                likeBurst = likeBurst,
                onAction = onAction
            )
        } else {
            val painter = rememberPlayerClearPainter(targetUrl)
            if (painter != null) {
                Image(
                    painter = painter,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.75f)
                        .align(Alignment.TopCenter)
                        .artworkBottomFade { immersiveTransitionAlpha * queueArtworkFade() },
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter
                )
            }
        }
    }
}
