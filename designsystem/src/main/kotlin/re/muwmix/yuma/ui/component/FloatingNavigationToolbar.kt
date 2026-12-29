@file:OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)

package re.muwmix.yuma.ui.component

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import re.muwmix.yuma.constants.NavigationBarCornerRadius
import re.muwmix.yuma.constants.NavigationBarHeight
import re.muwmix.yuma.constants.NavigationBarHideMinScale
import re.muwmix.yuma.constants.NavigationBarHideOffsetY
import re.muwmix.yuma.constants.NavigationBarInnerPaddingHorizontal
import re.muwmix.yuma.constants.NavigationBarVisibilityDurationMs
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.glassStroke
import re.muwmix.yuma.ui.theme.zeroShape

internal object NavBarColors {
    val container @Composable get() = MaterialTheme.colorScheme.surfaceContainer
    val iconActive @Composable get() = MaterialTheme.colorScheme.primary

    /** Sobre a chapa vermelha do Overclock o ícone usa a cor de texto dela. */
    val iconSelected @Composable get() =
        if (LocalZeroSkin.current == ZeroSkin.OVERCLOCK) MaterialTheme.colorScheme.onPrimary else iconActive
    val iconInactive @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun FloatingNavigationToolbar(
    items: List<Screens>,
    modifier: Modifier = Modifier,
    capsuleShape: Shape = zeroShape(NavigationBarCornerRadius),
    hazeState: HazeState? = null,
    blurRadius: Float = SettingsDimensions.BlurRadiusDefault,
    showBorder: Boolean = true,
    blurEnabled: Boolean = true,
    blurNavBar: Boolean = true,
    visibilityFactor: Float = 1f,
    /** How much of the bar another sheet covers. Read while drawing: it follows that sheet frame by frame. */
    coveredFraction: () -> Float = { 0f },
    isSelected: (Screens) -> Boolean,
    onItemClick: (Screens, Boolean) -> Unit,
    onSearchItemDoubleClick: (() -> Unit)? = null,
    /** Aba com trabalho em andamento: ganha um ponto e [activityDescription] para o leitor de tela. */
    activeWorkScreen: Screens? = null,
    activityDescription: String = "",
) {
    val containerColor = NavBarColors.container

    val hazeStyle = remember(containerColor, blurRadius, blurEnabled) {
        val tintEffect = HazeColorEffect.tint(containerColor.copy(alpha = SettingsDimensions.DockTintAlpha))
        HazeBlurStyle {
            blurEnabled(blurEnabled)
            backgroundColor(containerColor)
            colorEffects(listOf(tintEffect))
            fallbackColorEffect(tintEffect)
            blurRadius(blurRadius.dp)
            noiseFactor(SettingsDimensions.HazeNoiseFactor)
        }
    }

    val animatedVisibilityFactor by animateFloatAsState(
        targetValue = visibilityFactor.coerceIn(0f, 1f),
        animationSpec = tween(
            durationMillis = NavigationBarVisibilityDurationMs,
            easing = EaseOut,
        ),
        label = "FloatingToolbarVisibility",
    )

    val currentCoveredFraction by rememberUpdatedState(coveredFraction)
    val isCovered by remember { derivedStateOf { currentCoveredFraction() >= 0.99f } }
    // Lido direto aqui, o valor animado refaria a barra a cada quadro enquanto a lista rola.
    val isScrolledAway by remember { derivedStateOf { animatedVisibilityFactor <= 0.01f } }

    if (isScrolledAway || isCovered) return

    val gestureState = rememberNavigationBarGestureState(
        items = items,
        isSelected = isSelected,
        onItemClick = onItemClick,
    )

    val selectedIndex = items.indexOfFirst { isSelected(it) }

    androidx.compose.runtime.LaunchedEffect(
        selectedIndex,
        gestureState.selectorState.rowWidthPx,
        gestureState.isDragging,
    ) {
        if (
            selectedIndex >= 0 &&
            !gestureState.isDragging &&
            gestureState.selectorState.tabWidthPx > 0f
        ) {
            gestureState.selectorState.syncToTab(selectedIndex)
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                val visibility = animatedVisibilityFactor * (1f - currentCoveredFraction().coerceIn(0f, 1f))
                val hideOffsetY = NavigationBarHideOffsetY.toPx() * (1f - visibility)
                translationY = hideOffsetY + gestureState.barTranslationYAnimatable.value
                translationX = gestureState.barTranslationXAnimatable.value

                val baseScale = lerp(NavigationBarHideMinScale, 1.0f, visibility)
                val scale = baseScale * gestureState.barScaleAnimatable.value
                scaleX = scale
                scaleY = scale
                alpha = visibility
            }
            .fillMaxWidth()
            .height(NavigationBarHeight)
            .navigationShapeShadow(capsuleShape)
            .clip(capsuleShape)
            .then(
                if (hazeState != null && blurNavBar && blurEnabled) {
                    Modifier.hazeBlur(
                        input = HazeInput.Sources(hazeState),
                        style = hazeStyle,
                        performanceMode = HazePerformanceMode.Fixed(SettingsDimensions.HazeQualityFraction),
                    )
                } else {
                    Modifier.background(containerColor)
                },
            )
            .then(
                if (showBorder) {
                    Modifier.glassStroke(
                        shape = capsuleShape,
                        strokeWidth = SettingsDimensions.GlassBorderThickness,
                        topAlpha = SettingsDimensions.GlassBorderTopAlpha,
                        bottomAlpha = SettingsDimensions.GlassBorderBottomAlpha,
                        topColor = Color.White,
                        bottomColor = Color.Black,
                    )
                } else {
                    Modifier
                },
            )
            // Sem bloco cheio no Eclipse, é o contorno que mostra onde a barra começa e termina.
            .then(
                if (LocalZeroSkin.current == ZeroSkin.ECLIPSE) {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, capsuleShape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = NavigationBarInnerPaddingHorizontal),
            contentAlignment = Alignment.CenterStart,
        ) {
            val showLabels = tabLabelsFit(items, maxWidth / items.size)
            NavigationSkinDecor(
                tabCount = items.size,
                selectedIndex = selectedIndex,
                showLabels = showLabels,
            )
            // A aba ativa se vê pela cor e pelo ícone cheio; a pílula só aparece ao arrastar de uma aba para outra.
            if (gestureState.isDragging) NavigationDragSelectorOverlay(gestureState.selectorState)

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationTabDragGestures(gestureState),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { screen ->
                    val selected = isSelected(screen)
                    NavigationTabItem(
                        screen = screen,
                        selected = selected,
                        showLabel = showLabels,
                        activityDescription = activityDescription.takeIf { screen == activeWorkScreen },
                        onClick = {
                            gestureState.selectorState.onTabTap(screen, selected)
                        },
                        onDoubleClick = remember(screen, onSearchItemDoubleClick) {
                            if (screen == Screens.Search) onSearchItemDoubleClick else null
                        },
                    )
                }
            }
        }
    }
}

/** Se um rótulo não cabe na largura da aba, todas ficam só com o ícone. */
@Composable
private fun tabLabelsFit(
    items: List<Screens>,
    tabWidth: Dp,
): Boolean {
    val measurer = rememberTextMeasurer()
    val labels = items.map { stringResource(it.titleId) }
    val style = LocalTextStyle.current.merge(NavigationTabLabelStyle)
    val density = LocalDensity.current
    return remember(labels, tabWidth, style, density) {
        val available = with(density) { (tabWidth - 4.dp).toPx() }
        labels.all { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= available }
    }
}
