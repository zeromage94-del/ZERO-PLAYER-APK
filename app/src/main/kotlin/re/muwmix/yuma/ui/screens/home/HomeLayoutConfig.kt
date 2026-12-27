package re.muwmix.yuma.ui.screens.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

object HomeLayoutConfig {
    // Cada cartão já tem 4 dp de folga em volta: o resultado na tela é margem de 16 dp e 12 dp entre capas.
    val shelfSpacing: Dp = 4.dp
    val shelfHorizontalPadding: Dp = 12.dp

    fun cardWidth(availableWidth: Dp): Dp {
        val usableWidth = availableWidth - (shelfHorizontalPadding * 2)
        return (usableWidth / 2.6f).coerceIn(124.dp, 160.dp)
    }

    fun shortcutColumns(availableWidth: Dp): Int = when {
        availableWidth >= 840.dp -> 4
        availableWidth >= 600.dp -> 3
        else -> 2
    }

    fun artistSize(availableWidth: Dp): Dp =
        (cardWidth(availableWidth) * 0.90f).coerceIn(122.dp, 146.dp)

    fun quickPicksHeroHeight(availableWidth: Dp): Dp = when {
        availableWidth >= 840.dp -> 370.dp
        availableWidth >= 600.dp -> 345.dp
        else -> 310.dp
    }

    fun heroCarouselHeight(availableWidth: Dp): Dp = when {
        availableWidth >= 840.dp -> 500.dp
        availableWidth >= 600.dp -> 450.dp
        else -> 560.dp
    }
}
