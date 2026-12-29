/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.composed
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import re.muwmix.yuma.LocalBlurDisabled
import re.muwmix.yuma.constants.BlurNavBarKey
import re.muwmix.yuma.ui.player.player_0.scoped.isMiniPlayerBlurAllowed
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.skin.cornerOutline
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.corner
import re.muwmix.yuma.ui.theme.hasCutCorners
import re.muwmix.yuma.utils.rememberPreference

@Composable
internal fun rememberMiniHazeStyle(blurRadius: Float): HazeBlurStyle {
    val container = MaterialTheme.colorScheme.surfaceContainer
    return remember(container, blurRadius) {
        val tintEffect = HazeColorEffect.tint(container.copy(alpha = SettingsDimensions.DockTintAlpha))
        HazeBlurStyle {
            backgroundColor(container)
            colorEffects(listOf(tintEffect))
            fallbackColorEffect(tintEffect)
            blurRadius(blurRadius.dp)
            noiseFactor(SettingsDimensions.HazeNoiseFactor)
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
internal fun Modifier.playerSheetBackdrop(
    hazeState: HazeState?,
    hazeStyle: HazeBlurStyle,
    playerColor: Color,
    blurNavBar: Boolean? = null,
    expansionFractionProvider: () -> Float = { 0f },
    inMotionProvider: () -> Boolean = { false },
): Modifier = this.composed {
    val effectiveBlurNavBar = blurNavBar ?: rememberPreference(BlurNavBarKey, defaultValue = true).value
    val disableBlur = LocalBlurDisabled.current

    // A cor da capa só entra quando o player abre: parado, o mini-player é grafite como a barra.
    val restColor = MaterialTheme.colorScheme.surfaceContainer
    val currentPlayerColor by rememberUpdatedState(playerColor)
    val currentFraction by rememberUpdatedState(expansionFractionProvider)
    val opaqueBackdrop = Modifier.drawBehind {
        val covered = (currentFraction() / RestColorFadeFraction).coerceIn(0f, 1f)
        drawRect(lerp(restColor, currentPlayerColor, covered))
    }

    if (hazeState != null && effectiveBlurNavBar && !disableBlur) {
        val currentInMotion by rememberUpdatedState(inMotionProvider)
        val isBlurEnabled by remember {
            derivedStateOf { isMiniPlayerBlurAllowed(currentFraction(), currentInMotion()) }
        }
        if (isBlurEnabled) {
            Modifier.hazeBlur(
                input = HazeInput.Sources(hazeState),
                style = hazeStyle,
                performanceMode = HazePerformanceMode.Fixed(SettingsDimensions.HazeQualityFraction),
            )
        } else {
            opaqueBackdrop
        }
    } else {
        opaqueBackdrop
    }
}

private const val RestColorFadeFraction = 0.3f

internal fun Modifier.playerSheetGlassBorder(
    expansionFractionProvider: () -> Float,
    density: Density,
    skin: ZeroSkin?,
    outline: Color,
): Modifier = this.drawWithCache {
    val strokeWidthPx = SettingsDimensions.GlassBorderThickness.toPx()
    val halfStroke = strokeWidthPx / 2f
    // Sem bloco cheio no Eclipse, é o contorno que mostra onde o mini-player começa e termina.
    val borderBrush = if (skin == ZeroSkin.ECLIPSE) {
        SolidColor(outline)
    } else {
        Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = SettingsDimensions.GlassBorderTopAlpha),
            1.0f to Color.Black.copy(alpha = SettingsDimensions.GlassBorderBottomAlpha)
        )
    }

    onDrawWithContent {
        val fraction = expansionFractionProvider()
        drawContent()

        if (fraction < SettingsDimensions.FullyExpandedThreshold) {
            val borderFade = (1f - (fraction / SettingsDimensions.ExpansionThresholdFraction)).coerceIn(0f, 1f)
            if (borderFade > 0f) {
                val radiusPx = with(density) {
                    androidx.compose.ui.unit.lerp(skin.corner(ZeroRadius.Large), 0.dp, fraction.coerceIn(0f, 1f)).toPx()
                }
                translate(halfStroke, halfStroke) {
                    drawOutline(
                        outline = cornerOutline(
                            size = Size(size.width - strokeWidthPx, size.height - strokeWidthPx),
                            radiusX = radiusPx,
                            radiusY = radiusPx,
                            isCut = skin.hasCutCorners,
                        ),
                        brush = borderBrush,
                        alpha = borderFade,
                        style = Stroke(width = strokeWidthPx)
                    )
                }
            }
        }
    }
}

@Composable
internal fun rememberPlayerSheetPillShape(
    density: Density,
    expansionFraction: Animatable<Float, *>,
    skin: ZeroSkin?,
): Shape = remember(density, skin) {
    object : Shape {
        override fun createOutline(
            size: Size,
            layoutDirection: LayoutDirection,
            density: Density
        ): Outline {
            if (size.width <= 0f || size.height <= 0f) return Outline.Rectangle(Rect.Zero)
            val fraction = expansionFraction.value
            if (fraction >= 0.99f) return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
            val radiusPx = with(density) {
                androidx.compose.ui.unit.lerp(skin.corner(ZeroRadius.Large), 0.dp, fraction.coerceIn(0f, 1f)).toPx()
            }
            return cornerOutline(size, radiusX = radiusPx, radiusY = radiusPx, isCut = skin.hasCutCorners)
        }
    }
}
