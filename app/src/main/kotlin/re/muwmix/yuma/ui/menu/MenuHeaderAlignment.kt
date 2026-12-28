package re.muwmix.yuma.ui.menu

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

private val RowSidePadding = 16.dp

/** Desconta a margem lateral da linha para a capa do cabeçalho ficar na mesma coluna dos botões do menu. */
internal fun Modifier.alignMenuHeader(): Modifier =
    layout { measurable, constraints ->
        val side = RowSidePadding.roundToPx()
        val width = constraints.maxWidth + side * 2
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
    }
