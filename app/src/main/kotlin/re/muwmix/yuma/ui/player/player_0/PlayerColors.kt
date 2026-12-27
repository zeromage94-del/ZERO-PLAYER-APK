package re.muwmix.yuma.ui.player.player_0

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import re.muwmix.yuma.ui.theme.ZeroPalette

/** O player é sempre escuro, também no tema claro: as cores dele vêm da paleta escura. */
internal object PlayerColors {
    val Palette = ZeroPalette.Dark
    val Base = Palette.base
    val Text = Palette.text
    val TextSecondary = Palette.text2
    val OnText = Palette.base

    /** O destaque do tema; se ele for escuro demais para este fundo (tema claro), o dourado da casa. */
    val accent: Color
        @Composable get() = MaterialTheme.colorScheme.primary.takeIf { it.luminance() > MIN_ACCENT_LUMINANCE } ?: Palette.gold

    private const val MIN_ACCENT_LUMINANCE = 0.3f
}
