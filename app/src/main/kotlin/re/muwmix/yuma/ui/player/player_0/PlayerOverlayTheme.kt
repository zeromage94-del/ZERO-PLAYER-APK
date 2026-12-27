package re.muwmix.yuma.ui.player.player_0

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.component.YumaPopupSheet
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.ZeroTheme
import re.muwmix.yuma.ui.theme.darkYumaColorScheme

/** Fila, letras e menus do player são sempre escuros; o destaque continua sendo o do tema escolhido. */
@Composable
internal fun PlayerOverlayTheme(content: @Composable () -> Unit) {
    val accent = PlayerColors.accent
    val colors = remember(accent) { playerOverlayColors(accent) }
    val yumaColors = remember(colors) { darkYumaColorScheme(colors) }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalContentColor provides PlayerColors.Text,
            LocalYumaColors provides yumaColors,
            content = content,
        )
    }
}

private fun playerOverlayColors(accent: Color): ColorScheme {
    if (accent == PlayerColors.Palette.gold) return ZeroTheme.DarkColors
    val tint = accent.copy(alpha = 0.18f).compositeOver(PlayerColors.Palette.surface3)
    return ZeroTheme.DarkColors.copy(
        primary = accent,
        onPrimary = PlayerColors.OnText,
        primaryContainer = tint,
        onPrimaryContainer = accent,
        secondaryContainer = tint,
        onSecondaryContainer = accent,
    )
}

/** Folha dos menus do player: grafite, e não a cor da capa, para o texto ter sempre o mesmo contraste. */
@Composable
internal fun PlayerMenuSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    PlayerOverlayTheme {
        YumaPopupSheet(
            visible = visible,
            onDismiss = onDismiss,
            modifier = modifier,
            containerColor = PlayerColors.Palette.surface3,
            contentColor = PlayerColors.Text,
            bottomInsets = WindowInsets.navigationBars,
            onDismissFinished = onDismissFinished,
            content = content,
        )
    }
}

/** Título de uma folha do player. */
@Composable
internal fun PlayerMenuTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = PlayerColors.Text,
        modifier = modifier
            .padding(start = 4.dp, bottom = 16.dp)
            .semantics { heading() },
    )
}
