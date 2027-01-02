package re.muwmix.yuma.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.NavigationTabIconSize
import re.muwmix.yuma.constants.NavigationTabLabelLineHeight
import re.muwmix.yuma.constants.NavigationTabLabelTopPadding
import re.muwmix.yuma.ui.theme.LocalZeroSkin
import re.muwmix.yuma.ui.theme.ZeroMotion
import re.muwmix.yuma.ui.theme.ZeroSkin

/** Marca do tema atrás das abas. Só reforça: a aba aberta continua marcada pela cor e pelo ícone cheio. */
@Composable
internal fun NavigationSkinDecor(
    tabCount: Int,
    selectedIndex: Int,
    showLabels: Boolean,
    modifier: Modifier = Modifier,
) {
    val skin = LocalZeroSkin.current
    if (tabCount == 0) return

    val colors = MaterialTheme.colorScheme
    val isStill = LocalAnimationsDisabled.current
    val target = selectedIndex.coerceAtLeast(0).toFloat()
    val position by animateFloatAsState(
        targetValue = target,
        animationSpec = if (isStill) snap() else ZeroMotion.glide(),
        label = "NavigationSkinPosition",
    )
    // Chega depois da outra: entre as duas a luz se estica no caminho e encolhe ao parar.
    val trail by animateFloatAsState(
        targetValue = target,
        animationSpec = if (isStill) snap() else spring(dampingRatio = 1f, stiffness = 170f),
        label = "NavigationSkinTrail",
    )
    val hasSelection = selectedIndex >= 0
    Spacer(
        modifier.fillMaxSize().drawBehind {
            val tab = size.width / tabCount
            when (skin) {
                ZeroSkin.CONSTELLATION -> {
                    val labelHeight = if (showLabels) (NavigationTabLabelTopPadding.toPx() + NavigationTabLabelLineHeight.toPx()) else 0f
                    val iconCenter = (size.height - labelHeight) / 2f
                    drawWire(tab, tabCount, iconCenter, colors.outline)
                    if (hasSelection) drawStarlight(Offset(tab * (position + 0.5f), iconCenter), colors.primary)
                }
                ZeroSkin.OVERCLOCK -> if (hasSelection) drawPlate(left = tab * position, width = tab, color = colors.primary)
                ZeroSkin.RECEIVER -> {
                    drawDial(colors.outline)
                    if (hasSelection) drawLamp(center = tab * (position + 0.5f), color = colors.primary)
                }
                ZeroSkin.ECLIPSE -> if (hasSelection) drawStarlight(Offset(tab * (position + 0.5f), size.height / 2f), colors.primary)
                ZeroSkin.ZERO, null -> if (hasSelection) drawFilament(tab * (position + 0.5f), tab * (trail + 0.5f), colors.primary)
            }
        },
    )
}

/** Fio que liga as abas, interrompido em volta de cada ícone. */
private fun DrawScope.drawWire(
    tab: Float,
    count: Int,
    y: Float,
    color: Color,
) {
    val gap = NavigationTabIconSize.toPx() / 2f + 7.dp.toPx()
    for (index in 0 until count - 1) {
        val from = Offset(tab * (index + 0.5f) + gap, y)
        val to = Offset(tab * (index + 1.5f) - gap, y)
        if (to.x <= from.x) return
        drawLine(color, from, to, 1.dp.toPx(), StrokeCap.Round, alpha = 0.7f)
        drawCircle(color, 1.8.dp.toPx(), from)
        drawCircle(color, 1.8.dp.toPx(), to)
    }
}

/** Fio de luz na borda de cima da aba aberta, com um brilho curto por baixo. */
private fun DrawScope.drawFilament(
    lead: Float,
    trail: Float,
    color: Color,
) {
    val half = 9.dp.toPx()
    val left = minOf(lead, trail) - half
    val right = maxOf(lead, trail) + half
    val radius = 24.dp.toPx()
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = 0.22f), Color.Transparent), Offset(lead, 0f), radius),
        radius = radius,
        center = Offset(lead, 0f),
    )
    drawLine(color, Offset(left, 1.dp.toPx()), Offset(right, 1.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
}

/** Escala do sintonizador na borda de cima, por onde a lâmpada corre. */
private fun DrawScope.drawDial(color: Color) {
    val step = 9.dp.toPx()
    val margin = 22.dp.toPx()
    var x = margin
    var index = 0
    while (x < size.width - margin) {
        val length = (if (index % 5 == 0) 5.dp else 3.dp).toPx()
        drawLine(color, Offset(x, 0f), Offset(x, length), 1.dp.toPx(), alpha = 0.55f)
        x += step
        index++
    }
}

private fun DrawScope.drawStarlight(
    center: Offset,
    color: Color,
) {
    val radius = 26.dp.toPx()
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = 0.3f), Color.Transparent), center, radius),
        radius = radius,
        center = center,
    )
}

private fun DrawScope.drawPlate(
    left: Float,
    width: Float,
    color: Color,
) {
    val lean = 14.dp.toPx()
    val path =
        Path().apply {
            moveTo(left + lean, 0f)
            lineTo(left + width, 0f)
            lineTo(left + width - lean, size.height)
            lineTo(left, size.height)
            close()
        }
    drawPath(path, color)
}

private fun DrawScope.drawLamp(
    center: Float,
    color: Color,
) {
    val width = 28.dp.toPx()
    val radius = 22.dp.toPx()
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = 0.45f), Color.Transparent), Offset(center, 0f), radius),
        radius = radius,
        center = Offset(center, 0f),
    )
    drawRect(color, Offset(center - width / 2f, 0f), Size(width, 3.dp.toPx()))
}
