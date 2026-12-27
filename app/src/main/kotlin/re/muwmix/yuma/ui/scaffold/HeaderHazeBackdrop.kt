/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.scaffold

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.drawWithCache
import re.muwmix.yuma.ui.theme.YdsInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.constants.BlurNavBarKey
import re.muwmix.yuma.constants.BlurRadiusKey
import re.muwmix.yuma.constants.DisableBlurKey
import re.muwmix.yuma.constants.PureBlackKey
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.utils.rememberPreference

/** Deixa o contraste de um ícone branco sobre capa branca (ou preto sobre preta) acima de 4,5:1. */
private const val StatusBarScrimAlpha = 0.62f

/** Cheio até o fim da barra de status e sumindo até o fim do elemento, que começa no topo da tela. */
internal fun Modifier.statusBarScrim(
    color: Color,
    statusBarHeight: Dp,
): Modifier =
    drawWithCache {
        val statusBarEnd = (statusBarHeight.toPx() / size.height).coerceIn(0f, 0.9f)
        val scrim =
            Brush.verticalGradient(
                0f to color.copy(alpha = StatusBarScrimAlpha),
                statusBarEnd to color.copy(alpha = StatusBarScrimAlpha * 0.85f),
                1f to color.copy(alpha = 0f),
            )
        onDrawBehind { drawRect(scrim) }
    }

@Composable
fun HeaderHazeBackdrop(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    hasCollapsibleHeader: Boolean = false,
    hazeState: HazeState?,
    pureBlack: Boolean? = null,
    blurRadius: Float? = null,
    height: Dp? = null,
    alwaysShowFallback: Boolean = false,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    statusBarScrim: Boolean = hasCollapsibleHeader,
    blurAllowed: Boolean? = null,
) {
    val animationsDisabled = LocalAnimationsDisabled.current
    // Cada preferência só é observada quando quem chama não passou o valor.
    val effectivePureBlack = pureBlack ?: rememberPreference(PureBlackKey, false).value
    val effectiveBlurRadius = blurRadius ?: rememberPreference(BlurRadiusKey, SettingsDimensions.BlurRadiusDefault).value
    val isBlurAllowed = blurAllowed
        ?: (rememberPreference(BlurNavBarKey, true).value && !rememberPreference(DisableBlurKey, false).value)

    val isBlurActive = isBlurAllowed &&
        !animationsDisabled &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        hazeState != null

    val statusBarTop = with(LocalDensity.current) { YdsInsets.stableSystemBars.getTop(this).toDp() }
    val effectiveHeight = (height ?: (AppBarHeight + statusBarTop)) + SettingsDimensions.HeaderFadeFeather

    val effectiveSurfaceColor = if (effectivePureBlack) Color.Black else surfaceColor
    val hazeStyle = if (isBlurActive) {
        remember(effectiveSurfaceColor, effectiveBlurRadius) {
            val fixedTintAlpha = if (effectivePureBlack) {
                SettingsDimensions.HazePureBlackTintAlpha
            } else {
                SettingsDimensions.HazeDefaultTintAlpha
            }
            val tintEffect = HazeColorEffect.tint(effectiveSurfaceColor.copy(alpha = fixedTintAlpha))
            HazeBlurStyle {
                blurEnabled(true)
                backgroundColor(effectiveSurfaceColor)
                colorEffects(listOf(tintEffect))
                fallbackColorEffect(tintEffect)
                blurRadius(effectiveBlurRadius.dp)
                noiseFactor(SettingsDimensions.HazeNoiseFactor)
                mask(
                    Brush.verticalGradient(
                        0.0f to Color.Black,
                        0.65f to Color.Black.copy(alpha = 0.8f),
                        1.0f to Color.Transparent,
                    ),
                )
            }
        }
    } else {
        null
    }

    val hiddenHazeStyle = remember(hazeStyle) { hazeStyle?.then { alpha(0f) } }

    // Alpha do fundo a partir do progresso do scroll; lido em graphicsLayer (sem recompor por frame).
    val alphaFor: (Float) -> Float = { p ->
        if (hasCollapsibleHeader) smoothstep(0.70f, 0.95f, p) else p
    }
    // O modifier fica sempre montado, para o primeiro pixel de scroll não pagar a criação dele. Com o fundo
    // invisível o estilo tem alpha 0, e o Haze não prepara nem executa o blur.
    // derivedStateOf recompõe só ao cruzar o limiar, não a cada pixel de scroll.
    val blurVisible by remember(hasCollapsibleHeader, progress) {
        derivedStateOf { alphaFor(progress()) > BLUR_VISIBLE_ALPHA }
    }
    val blurGradient =
        remember(effectiveSurfaceColor) {
            Brush.verticalGradient(
                listOf(
                    effectiveSurfaceColor.copy(alpha = 0.75f),
                    effectiveSurfaceColor.copy(alpha = 0.50f),
                    effectiveSurfaceColor.copy(alpha = 0.20f),
                    Color.Transparent,
                ),
            )
        }
    val fallbackGradient =
        remember(effectiveSurfaceColor, effectiveHeight) {
            // Sem desfoque só a cor separa o título da lista: cheia até o fim dele, e some depois.
            val titleEnd = (effectiveHeight - SettingsDimensions.HeaderFadeFeather) / effectiveHeight
            Brush.verticalGradient(
                0f to effectiveSurfaceColor.copy(alpha = 0.97f),
                titleEnd * 0.85f to effectiveSurfaceColor.copy(alpha = 0.95f),
                titleEnd to effectiveSurfaceColor.copy(alpha = 0.8f),
                1f to effectiveSurfaceColor.copy(alpha = 0f),
            )
        }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(effectiveHeight)
            .then(
                if (statusBarScrim) {
                    // A capa vai até o topo da tela: sem isto, relógio e ícones somem numa capa da mesma cor.
                    // Preto ou branco, e não a cor da tela: num álbum ela vem da capa e pode ser um cinza médio.
                    val scrimColor = if (effectiveSurfaceColor.luminance() > 0.5f) Color.White else Color.Black
                    Modifier.statusBarScrim(scrimColor, statusBarTop)
                } else {
                    Modifier
                },
            )
            .then(
                if (isBlurActive && hazeStyle != null && hiddenHazeStyle != null) {
                    Modifier
                        .graphicsLayer { alpha = alphaFor(progress()) }
                        .hazeBlur(
                            input = HazeInput.Sources(hazeState),
                            style = if (blurVisible) hazeStyle else hiddenHazeStyle,
                            performanceMode = HazePerformanceMode.Fixed(SettingsDimensions.HazeQualityFraction),
                        )
                        .background(blurGradient)
                } else {
                    Modifier
                        .graphicsLayer {
                            val p = progress()
                            alpha = if (hasCollapsibleHeader) {
                                smoothstep(0.70f, 0.95f, p)
                            } else {
                                if (alwaysShowFallback) 1f else p
                            }
                        }
                        .background(fallbackGradient)
                },
            ),
    )
}

private const val BLUR_VISIBLE_ALPHA = 0.01f

internal fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
