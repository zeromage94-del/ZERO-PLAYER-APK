/*
 * YumaPlayer (2026) | Original work by MuwMix
 * https://github.com/MuwMx/YumaPlayer
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.player.player_0

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.player.player_0.full.FullPlayerCoverHorizontalPadding

/**
 * Custom single-pass Layout for the full-screen player.
 *
 * Slot order: toolbar (0), cover (1), controls (2), inlineLyrics (3).
 */
@Composable
fun PlayerLayout(
    modifier: Modifier = Modifier,
    toolbar: @Composable () -> Unit,
    cover: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    inlineLyrics: @Composable () -> Unit = {},
    isWide: Boolean = false,
    /** Em pé: os controles chegaram ao limite de altura e precisam rolar. */
    onControlsOverflow: (Boolean) -> Unit = {},
) {
    Layout(
        content = {
            toolbar()
            cover()
            controls()
            inlineLyrics()
        },
        modifier = modifier,
        measurePolicy = MeasurePolicy { measurables, constraints ->
            check(measurables.size == 4) {
                "PlayerLayout expects exactly 4 root children: toolbar, cover, controls, inlineLyrics"
            }

            val toolbarMeasurable      = measurables[0]
            val coverMeasurable        = measurables[1]
            val controlsMeasurable     = measurables[2]
            val inlineLyricsMeasurable = measurables[3]

            val maxW = constraints.maxWidth
            val maxH = constraints.maxHeight
            val maxControlsW = MaxControlsWidth.roundToPx()

            if (isWide) {
                val half = maxW / 2
                val columnW = minOf(half, maxControlsW)
                val toolbarPlaceable = toolbarMeasurable.measure(Constraints(maxWidth = columnW, maxHeight = maxH))
                val controlsPlaceable = controlsMeasurable.measure(
                    Constraints(maxWidth = columnW, maxHeight = (maxH - toolbarPlaceable.height).coerceAtLeast(0))
                )
                // A área da capa já desconta a margem dos dois lados: aqui ela entra só na largura.
                val coverMargin = FullPlayerCoverHorizontalPadding.roundToPx() * 2
                val coverSide = minOf(maxH - WideCoverVerticalMargin.roundToPx(), half - coverMargin).coerceAtLeast(0)
                val coverPlaceable = coverMeasurable.measure(Constraints.fixed(coverSide + coverMargin, coverSide))
                val controlsX = half + (half - columnW) / 2
                val freeH = (maxH - toolbarPlaceable.height - controlsPlaceable.height).coerceAtLeast(0)
                return@MeasurePolicy layout(maxW, maxH) {
                    coverPlaceable.placeRelative(x = (half - coverPlaceable.width) / 2, y = (maxH - coverSide) / 2)
                    toolbarPlaceable.placeRelative(x = controlsX, y = 0)
                    controlsPlaceable.placeRelative(x = controlsX, y = toolbarPlaceable.height + freeH / 2)
                }
            }

            // ── 1. Measure toolbar (allow widthIn inside child to work) ────────
            val toolbarPlaceable = toolbarMeasurable.measure(
                Constraints(
                    minWidth  = 0,
                    maxWidth  = maxW,
                    minHeight = 0,
                    maxHeight = maxH
                )
            )
            val toolbarH = toolbarPlaceable.height

            // ── 2. Measure controls (allow widthIn inside child to work) ───────
            val controlsMaxH = uprightControlsMaxHeight(maxH, toolbarH, MinCoverSide.roundToPx())
            val controlsPlaceable = controlsMeasurable.measure(
                Constraints(
                    minWidth  = 0,
                    maxWidth  = minOf(maxW, maxControlsW),
                    minHeight = 0,
                    maxHeight = controlsMaxH
                )
            )
            val controlsH = controlsPlaceable.height
            onControlsOverflow(controlsH >= controlsMaxH)

            // ── 3. Space left for the cover ───────────────────────────────────
            val availableCoverH = (maxH - toolbarH - controlsH).coerceAtLeast(0)

            // ── 4. Measure cover — square, constrained to available space ─────
            val coverSide = minOf(maxW, availableCoverH)
            val coverPlaceable = coverMeasurable.measure(
                Constraints.fixed(coverSide, coverSide)
            )
            val coverH = coverPlaceable.height

            // ── 5. Measure inline lyrics overlay without affecting cover/controls
            val inlineLyricsPlaceable = inlineLyricsMeasurable.measure(
                Constraints(
                    minWidth  = 0,
                    maxWidth  = minOf(maxW, maxControlsW),
                    minHeight = 0,
                    maxHeight = maxH
                )
            )

            // ── 6. Place (all components centered horizontally) ───────────────
            val toolbarX      = (maxW - toolbarPlaceable.width) / 2
            val coverX        = (maxW - coverPlaceable.width) / 2
            val coverY        = toolbarH + (availableCoverH - coverH) / 2
            val controlsX     = (maxW - controlsPlaceable.width) / 2
            val controlsY     = maxH - controlsH
            val inlineLyricsX = (maxW - inlineLyricsPlaceable.width) / 2
            val inlineLyricsBottomMargin = 4.dp.roundToPx()
            val inlineLyricsY = (controlsY - inlineLyricsPlaceable.height - inlineLyricsBottomMargin)
                .coerceAtLeast(coverY)

            layout(maxW, maxH) {
                coverPlaceable.placeRelative(x = coverX, y = coverY)
                inlineLyricsPlaceable.placeRelative(x = inlineLyricsX, y = inlineLyricsY)
                controlsPlaceable.placeRelative(x = controlsX, y = controlsY)
                toolbarPlaceable.placeRelative(x = toolbarX, y = 0)
            }
        }
    )
}

/**
 * Altura máxima dos controles com o celular em pé. Com letra muito grande ou na tela dividida eles tomavam a
 * tela inteira e a capa sumia: agora sobra [minCover] para ela, ou um quarto da tela quando ela é bem baixa.
 */
internal fun uprightControlsMaxHeight(
    maxHeight: Int,
    toolbarHeight: Int,
    minCover: Int,
): Int = (maxHeight - toolbarHeight - minOf(minCover, maxHeight / 4)).coerceAtLeast(0)

private val MinCoverSide = 120.dp

/** Em tablet os controles não se esticam pela tela inteira. */
private val MaxControlsWidth = 520.dp
private val WideCoverVerticalMargin = 32.dp
private val WideMinWidth = 560.dp
private val ShortMaxHeight = 480.dp
private val TallMinHeight = 700.dp

/** Tela deitada: capa de um lado e controles do outro. Conta a janela, então vale também na tela dividida. */
@Composable
internal fun isWidePlayer(): Boolean {
    val window = LocalWindowInfo.current.containerSize
    return window.width > window.height && with(LocalDensity.current) { window.width.toDp() } >= WideMinWidth
}

/** Celular deitado: sobra pouca altura para os controles. */
@Composable
internal fun isShortPlayer(): Boolean =
    with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < ShortMaxHeight

/** Altura que comporta uma peça a mais entre a capa e os controles, como o mostrador do Receiver. */
@Composable
internal fun isTallPlayer(): Boolean =
    with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } >= TallMinHeight
