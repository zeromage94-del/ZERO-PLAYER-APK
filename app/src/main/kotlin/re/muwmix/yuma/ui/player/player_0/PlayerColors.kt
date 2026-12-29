package re.muwmix.yuma.ui.player.player_0

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import re.muwmix.yuma.ui.theme.LocalZeroPalette
import re.muwmix.yuma.ui.theme.ZeroPalette

/** O player é sempre escuro, também no modo claro: as cores dele vêm da paleta escura do tema. */
internal object PlayerColors {
    val Palette: ZeroPalette @Composable @ReadOnlyComposable get() = LocalZeroPalette.current
    val Base: Color @Composable @ReadOnlyComposable get() = Palette.base
    val Text: Color @Composable @ReadOnlyComposable get() = Palette.text
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = Palette.text2
    val OnText: Color @Composable @ReadOnlyComposable get() = Palette.base

    /** O destaque do tema; se ele for escuro demais para este fundo (tema claro), o destaque da paleta. */
    val accent: Color
        @Composable get() = MaterialTheme.colorScheme.primary.takeIf { it.luminance() > MIN_ACCENT_LUMINANCE } ?: Palette.gold

    private const val MIN_ACCENT_LUMINANCE = 0.3f
}
