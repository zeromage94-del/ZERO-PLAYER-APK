/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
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
import kotlin.math.roundToInt
import re.muwmix.yuma.ui.component.copyInMemory
import re.muwmix.yuma.ui.player.player_0.full.FullPlayerCoverHorizontalPadding
import re.muwmix.yuma.ui.skin.cornerOutline
import re.muwmix.yuma.ui.state.PlayerUiState
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.corner
import re.muwmix.yuma.ui.theme.hasCutCorners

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
    val collapsedYProvider: () -> Float,
    endpoints: MorphEndpointsPx,
) {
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
        val miniSizePx = with(density) { MiniPlayerCoverSize.toPx() }
        val miniLeftPx = collapsedHorizontalInsetPx + with(density) { MiniPlayerCoverInset.toPx() }
        val miniTopInsetPx = with(density) { MiniPlayerCoverInset.toPx() }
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
    val morphState = remember(
        expansionFraction,
        isImmersive,
        collapsedYProvider,
    ) {
        CoverMorphState(
            expansionFraction = expansionFraction,
            isImmersive = isImmersive,
            collapsedYProvider = collapsedYProvider,
            endpoints = endpoints,
        )
    }
    morphState.endpoints = endpoints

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
    val isCut: Boolean,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline = cornerOutline(size, radiusXPx, radiusYPx, isCut)
}

private class MorphShapeCache(
    private val isCut: Boolean,
) {
    private var lastRx = Float.NaN
    private var lastRy = Float.NaN
    private var cached: MorphRoundedRectShape = MorphRoundedRectShape(0f, 0f, isCut)

    fun getOrCreate(rx: Float, ry: Float): MorphRoundedRectShape {
        if (rx != lastRx || ry != lastRy) {
            lastRx = rx
            lastRy = ry
            cached = MorphRoundedRectShape(rx, ry, isCut)
        }
        return cached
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
    val skin = LocalZeroSkin.current
    val isRoundCover = skin == ZeroSkin.ECLIPSE
    val miniCornerRadiusPx = with(density) { if (isRoundCover) MiniPlayerCoverSize.toPx() / 2f else skin.corner(ZeroRadius.Small).toPx() }
    val cardCornerRadiusPx = with(density) { skin.corner(if (skin.hasCutCorners) ZeroRadius.Sheet else ZeroRadius.Large).toPx() }
    val midImmersiveRadiusPx = remember(density) { with(density) { 28.dp.toPx() } }

    val cleanUrl = state.coverUrl.trim().takeIf(String::isNotBlank)
    // Só dispara decodificação em resolução de player quando o gesto/transição realmente começa:
    // colapsado, evita decodificar capas 1080×1080 (~4,5 MB GPU) a cada troca de música.
    val shouldLoadCover by remember(morphState) {
        derivedStateOf { morphState.expansionFraction() > 0.001f }
    }
    val request = remember(cleanUrl, shouldLoadCover) {
        if (!shouldLoadCover || cleanUrl == null) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(cleanUrl)
                .memoryCacheKey(cleanUrl)
                .diskCacheKey(cleanUrl)
                .placeholderMemoryCacheKey(copyInMemory(context, cleanUrl))
                .playerCoverSize(context)
                .build()
        }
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
    val cachedShapeHolder = remember(skin) { MorphShapeCache(isCut = skin.hasCutCorners) }

    // Medição estável no tamanho final da capa mesmo inativa (alpha=0 e draw curto-circuitado):
    // evita salto 0×0 -> endW×endH e reconstrução de drawWithCache no 1º frame do arraste.
    Box(
        modifier = modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val end = morphState.targetRect()
                val endW = end.width.roundToInt().coerceAtLeast(1)
                val endH = end.height.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(endW, endH))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(0, 0)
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

                    val cardRadiusPx = if (isRoundCover) end.width / 2f else cardCornerRadiusPx
                    val midTargetRadius = if (immersive) midImmersiveRadiusPx else cardRadiusPx
                    val targetRadius = if (immersive) 0f else cardRadiusPx
                    val midRadius = lerp(miniCornerRadiusPx, midTargetRadius, p)
                    val settleT = ((p - 0.85f) / 0.15f).coerceIn(0f, 1f)
                    val visualRadius = lerp(midRadius, targetRadius, settleT)
                    // Quantiza em 1 px inteiro no espaço local e reaproveita a instância quando inalterada.
                    val localRx = (visualRadius / sx).roundToInt().toFloat()
                    val localRy = (visualRadius / sy).roundToInt().toFloat()
                    shape = cachedShapeHolder.getOrCreate(localRx, localRy)
                    clip = true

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
