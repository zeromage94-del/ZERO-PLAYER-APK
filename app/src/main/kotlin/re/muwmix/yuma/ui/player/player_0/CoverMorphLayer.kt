/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.ui.player.player_0.full.FullPlayerCoverHorizontalPadding
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.ZeroRadius

internal val LocalCoverMorphState = staticCompositionLocalOf<CoverMorphState?> { null }

@Immutable
internal data class MorphEndpointsPx(
    val miniLeftPx: Float,
    val miniTopInsetPx: Float,
    val miniSizePx: Float,
    val immersiveRect: Rect,
    val cardLeftPx: Float,
    val cardDefaultTopPx: Float,
    val cardWidthPx: Float,
) {
    fun miniRect(collapsedY: Float): Rect {
        val top = collapsedY + miniTopInsetPx
        return Rect(
            left = miniLeftPx,
            top = top,
            right = miniLeftPx + miniSizePx,
            bottom = top + miniSizePx,
        )
    }

    fun cardRect(cardTopPxOverride: Float, scale: Float): Rect {
        val top = if (cardTopPxOverride > 0f) cardTopPxOverride else cardDefaultTopPx
        val scaledW = cardWidthPx * scale
        val left = cardLeftPx + cardWidthPx * (1f - scale) / 2f
        return Rect(
            left = left,
            top = top,
            right = left + scaledW,
            bottom = top + scaledW,
        )
    }
}

@Stable
internal class CoverMorphState(
    val expansionFraction: () -> Float,
    val isImmersive: () -> Boolean,
    val vinylRotation: Animatable<Float, AnimationVector1D>,
    val collapsedYProvider: () -> Float,
    endpoints: MorphEndpointsPx,
) {
    val vinylRotationDeg: () -> Float = { vinylRotation.value }

    var endpoints by mutableStateOf(endpoints)
    var cardTopPx by mutableFloatStateOf(0f)
        private set
    var cardMeasuredRect by mutableStateOf<Rect?>(null)
        private set
    var fullCardScale by mutableFloatStateOf(1f)
        private set

    fun updateFullCardScale(scale: Float) {
        if (fullCardScale != scale) {
            fullCardScale = scale
        }
    }

    fun updateCardTopPx(topPx: Float) {
        if (topPx > 0f && cardTopPx != topPx) {
            cardTopPx = topPx
        }
    }

    fun updateCardRect(rect: Rect) {
        if (rect.width > 0f && rect.height > 0f && cardMeasuredRect != rect) {
            cardMeasuredRect = rect
            if (rect.top > 0f) cardTopPx = rect.top
        }
    }

    fun miniRect(): Rect = endpoints.miniRect(collapsedYProvider())

    fun targetRect(): Rect {
        return if (isImmersive()) {
            endpoints.immersiveRect
        } else {
            val measured = cardMeasuredRect
            if (measured != null && measured.width > 0f) {
                val scaledW = measured.width * fullCardScale
                val scaledH = measured.height * fullCardScale
                val left = measured.left + measured.width * (1f - fullCardScale) / 2f
                Rect(
                    left = left,
                    top = measured.top,
                    right = left + scaledW,
                    bottom = measured.top + scaledH,
                )
            } else {
                endpoints.cardRect(cardTopPxOverride = cardTopPx, scale = fullCardScale)
            }
        }
    }

    fun hasValidAnchors(): Boolean = true

    fun isMorphActive(): Boolean {
        val p = expansionFraction()
        return p in 0.001f..0.999f && hasValidAnchors()
    }
}

@Composable
internal fun rememberCoverMorphState(
    isPlaying: Boolean,
    isReady: Boolean,
    isImmersive: () -> Boolean,
    expansionFraction: () -> Float,
    collapsedYProvider: () -> Float,
    collapsedHorizontalInsetPx: Float,
    screenWidthPx: Float,
    screenHeightPx: Float,
    statusBarTopPx: Float,
): CoverMorphState {
    val density = LocalDensity.current
    val endpoints = remember(
        screenWidthPx,
        screenHeightPx,
        collapsedHorizontalInsetPx,
        statusBarTopPx,
        density,
    ) {
        val safeW = screenWidthPx.coerceAtLeast(1f)
        val miniSizePx = with(density) { 40.dp.toPx() }
        val miniLeftPx = collapsedHorizontalInsetPx + with(density) { 16.dp.toPx() }
        val miniTopInsetPx = with(density) { 12.dp.toPx() }
        val cardHorizontalPaddingPx = with(density) { FullPlayerCoverHorizontalPadding.toPx() }
        val cardWidthPx = (safeW - cardHorizontalPaddingPx * 2f).coerceAtLeast(1f)
        // Alinha o fallback ao layout real do FullPlayer (statusBar + toolbar ~56dp + centralização vertical)
        // para eliminar salto no hand-off mesmo antes do primeiro onGloballyPositioned.
        val toolbarHeightPx = with(density) { 56.dp.toPx() }
        val estimatedControlsHeightPx = with(density) { 280.dp.toPx() }
        val availableCoverH = (screenHeightPx - statusBarTopPx - toolbarHeightPx - estimatedControlsHeightPx).coerceAtLeast(cardWidthPx)
        val cardDefaultTopPx = statusBarTopPx + toolbarHeightPx + ((availableCoverH - cardWidthPx) / 2f).coerceAtLeast(0f)
        MorphEndpointsPx(
            miniLeftPx = miniLeftPx,
            miniTopInsetPx = miniTopInsetPx,
            miniSizePx = miniSizePx,
            immersiveRect = Rect(0f, 0f, safeW, safeW / 0.75f),
            cardLeftPx = cardHorizontalPaddingPx,
            cardDefaultTopPx = cardDefaultTopPx,
            cardWidthPx = cardWidthPx,
        )
    }
    val vinylRotation = remember { Animatable(0f) }
    val morphState = remember(
        expansionFraction,
        isImmersive,
        vinylRotation,
        collapsedYProvider,
    ) {
        CoverMorphState(
            expansionFraction = expansionFraction,
            isImmersive = isImmersive,
            vinylRotation = vinylRotation,
            collapsedYProvider = collapsedYProvider,
            endpoints = endpoints,
        )
    }
    morphState.endpoints = endpoints

    val animationsDisabled = LocalAnimationsDisabled.current
    val isMiniSpinning by remember(isPlaying, isReady, animationsDisabled) {
        derivedStateOf {
            !animationsDisabled && isPlaying && isReady && expansionFraction() <= 0.01f
        }
    }

    LaunchedEffect(isMiniSpinning, animationsDisabled) {
        if (animationsDisabled) {
            if (vinylRotation.value != 0f) vinylRotation.snapTo(0f)
            return@LaunchedEffect
        }
        if (isMiniSpinning) {
            // Gira a ~20 fps em vez de a cada quadro da tela (120 Hz): no giro lento (24°/s) cada passo
            // é de 1,2°, imperceptível no disco pequeno, e o app redesenha bem menos enquanto toca.
            var lastFrameNanos = withFrameNanos { it }
            while (true) {
                delay(MiniSpinFrameMs)
                val now = withFrameNanos { it }
                val elapsedSec = (now - lastFrameNanos) / 1_000_000_000f
                lastFrameNanos = now
                vinylRotation.snapTo((vinylRotation.value + elapsedSec * MiniSpinDegreesPerSecond) % 360f)
            }
        }
    }

    return morphState
}

private fun sideEdgeFade(p: Float): Float = when {
    p <= 0f -> 0f
    p < 0.28f -> (p / 0.28f).coerceIn(0f, 1f)
    p <= 0.55f -> 1f
    p < 0.90f -> (1f - (p - 0.55f) / 0.35f).coerceIn(0f, 1f)
    else -> 0f
}

/**
 * Forma imutável com raio elíptico compensado pela escala do `graphicsLayer`:
 * como a identidade/igualdade muda a cada variação de raio, o outline sempre invalida
 * corretamente na GPU (sem mutação in-place na mesma instância de [Shape]).
 */
private data class MorphRoundedRectShape(
    val radiusXPx: Float,
    val radiusYPx: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val rx = radiusXPx.coerceIn(0f, size.width / 2f)
        val ry = radiusYPx.coerceIn(0f, size.height / 2f)
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(rx, ry),
            ),
        )
    }
}

@Composable
internal fun CoverMorphLayer(
    state: PlayerUiState,
    morphState: CoverMorphState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val cardCornerRadiusPx = remember(density) { with(density) { ZeroRadius.Large.toPx() } }
    val midImmersiveRadiusPx = remember(density) { with(density) { 28.dp.toPx() } }

    val cleanUrl = state.coverUrl.trim().takeIf(String::isNotBlank)
    val request = remember(cleanUrl) {
        ImageRequest.Builder(context)
            .data(cleanUrl)
            .apply {
                if (cleanUrl != null) {
                    memoryCacheKey(cleanUrl)
                    diskCacheKey(cleanUrl)
                }
            }
            .playerCoverSize(context)
            .build()
    }
    val asyncPainter = rememberAsyncImagePainter(model = request)
    val painterState by asyncPainter.state.collectAsStateWithLifecycle()
    var currentPainter by remember { mutableStateOf<Painter?>(null) }
    var previousPainter by remember { mutableStateOf<Painter?>(null) }
    var lastLoadedUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cleanUrl) {
        if (cleanUrl == null) {
            currentPainter = null
            previousPainter = null
            lastLoadedUrl = null
        } else if (currentPainter != null && lastLoadedUrl != cleanUrl) {
            previousPainter = currentPainter
            currentPainter = null
        }
    }

    LaunchedEffect(painterState) {
        when (painterState) {
            is AsyncImagePainter.State.Success -> {
                currentPainter = (painterState as AsyncImagePainter.State.Success).painter
                previousPainter = null
                lastLoadedUrl = cleanUrl
            }
            is AsyncImagePainter.State.Error -> {
                currentPainter = null
                previousPainter = null
            }
            else -> {}
        }
    }

    val placeholder = painterResource(id = state.placeholderResId)
    val displayPainter = currentPainter ?: previousPainter ?: placeholder

    // Medição estável no tamanho final da capa (sem re-medir nem realocar RenderTarget Offscreen
    // a 120 Hz); toda a transformação (posição, escala, rotação e recorte) roda na fase de desenho.
    Box(
        modifier = modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                if (!morphState.isMorphActive()) {
                    val placeable = measurable.measure(Constraints.fixed(0, 0))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(0, 0)
                    }
                } else {
                    val end = morphState.targetRect()
                    val endW = end.width.roundToInt().coerceAtLeast(1)
                    val endH = end.height.roundToInt().coerceAtLeast(1)
                    val placeable = measurable.measure(Constraints.fixed(endW, endH))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(0, 0)
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (!morphState.isMorphActive()) {
                        alpha = 0f
                        compositingStrategy = CompositingStrategy.Auto
                        return@graphicsLayer
                    }
                    alpha = 1f
                    val p = morphState.expansionFraction().coerceIn(0f, 1f)
                    val immersive = morphState.isImmersive()
                    val start = morphState.miniRect()
                    val end = morphState.targetRect()
                    val baseW = size.width.coerceAtLeast(1f)
                    val baseH = size.height.coerceAtLeast(1f)

                    val cx = lerp(start.center.x, end.center.x, p)
                    val cy = lerp(start.center.y, end.center.y, p)
                    val w = lerp(start.width, end.width, p).coerceAtLeast(1f)
                    val h = lerp(start.height, end.height, p).coerceAtLeast(1f)

                    val sx = (w / baseW).coerceAtLeast(0.001f)
                    val sy = (h / baseH).coerceAtLeast(0.001f)
                    transformOrigin = TransformOrigin.Center
                    scaleX = sx
                    scaleY = sy
                    translationX = cx - baseW / 2f
                    translationY = cy - baseH / 2f

                    val startRadius = min(start.width, start.height) / 2f
                    val midTargetRadius = if (immersive) midImmersiveRadiusPx else cardCornerRadiusPx
                    val targetRadius = if (immersive) 0f else cardCornerRadiusPx
                    val midRadius = lerp(startRadius, midTargetRadius, p)
                    val settleT = ((p - 0.85f) / 0.15f).coerceIn(0f, 1f)
                    val visualRadius = lerp(midRadius, targetRadius, settleT)
                    // Quantiza em 0,5 px no espaço local para garantir invalidação limpa sem churn excessivo.
                    val localRx = ((visualRadius / sx) * 2f).roundToInt() / 2f
                    val localRy = ((visualRadius / sy) * 2f).roundToInt() / 2f
                    shape = MorphRoundedRectShape(localRx, localRy)
                    clip = true

                    val angle = morphState.vinylRotationDeg()
                    val norm = ((angle % 360f) + 540f) % 360f - 180f
                    val alignT = (p / 0.30f).coerceIn(0f, 1f)
                    val easedAlign = FastOutSlowInEasing.transform(alignT)
                    rotationZ = norm * (1f - easedAlign)

                    val sideFade = sideEdgeFade(p)
                    val bottomFade = if (immersive) ((p - 0.5f) / 0.45f).coerceIn(0f, 1f) else 0f
                    compositingStrategy = if (sideFade > 0.001f || bottomFade > 0.001f) {
                        CompositingStrategy.Offscreen
                    } else {
                        CompositingStrategy.Auto
                    }
                }
                .drawWithCache {
                    val sideMaskBrush = Brush.horizontalGradient(
                        0.0f to Color.Black,
                        0.20f to Color.Transparent,
                        0.80f to Color.Transparent,
                        1.0f to Color.Black,
                        startX = 0f,
                        endX = size.width,
                    )
                    val bottomMaskBrush = Brush.verticalGradient(
                        0.80f to Color.Transparent,
                        1.0f to Color.Black,
                        startY = 0f,
                        endY = size.height,
                    )
                    onDrawWithContent {
                        if (!morphState.isMorphActive()) return@onDrawWithContent
                        drawContent()

                        val p = morphState.expansionFraction().coerceIn(0f, 1f)
                        val sideFade = sideEdgeFade(p)
                        if (sideFade > 0.001f) {
                            drawRect(
                                brush = sideMaskBrush,
                                alpha = sideFade,
                                blendMode = BlendMode.DstOut,
                            )
                        }

                        val bottomFade = if (morphState.isImmersive()) {
                            ((p - 0.5f) / 0.45f).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        if (bottomFade > 0.001f) {
                            drawRect(
                                brush = bottomMaskBrush,
                                alpha = bottomFade,
                                blendMode = BlendMode.DstOut,
                            )
                        }
                    }
                }
        ) {
            Image(
                painter = displayPainter,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = if (state.isImmersiveEnabled) Alignment.TopCenter else Alignment.Center,
            )
        }
    }
}

private const val MiniSpinFrameMs = 50L
private const val MiniSpinDegreesPerSecond = 360f / 15f
