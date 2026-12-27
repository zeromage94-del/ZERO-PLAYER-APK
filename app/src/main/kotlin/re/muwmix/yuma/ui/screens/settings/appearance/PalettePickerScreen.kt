/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CustomThemeColorKey
import re.muwmix.yuma.constants.DefaultCustomThemeColor
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroTheme
import re.muwmix.yuma.ui.component.IconButton
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.theme.ThemePreviews
import re.muwmix.yuma.ui.theme.TestThemeWrapper
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.rememberPreference
import androidx.navigation.compose.rememberNavController

// Оставляем только базовые сочные акценты для фолбэка приложения
val TargetAccentColors = listOf(
    Color(0xFFED5564), // Дефолтный красный Yuma
    Color(0xFF4A90D9), // Синий
    Color(0xFF1DB954), // Зелёный
    Color(0xFF9B59B6), // Пурпурный
    Color(0xFFE67E22), // Оранжевый
    Color(0xFF1ABC9C), // Бирюзовый
    Color(0xFF708090), // Слейт
    Color(0xFFFF69B4)  // Розовый
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PalettePickerScreen(navController: NavController) {
    val (customThemeColor, onCustomThemeColorChange) = rememberPreference(
        CustomThemeColorKey,
        defaultValue = DefaultCustomThemeColor
    )

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.color_palette)) },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.palette_picker_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )

            ZeroPaletteOption(
                selected = customThemeColor == ZeroTheme.PREFERENCE_VALUE,
                onClick = { onCustomThemeColorChange(ZeroTheme.PREFERENCE_VALUE) },
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TargetAccentColors.chunked(4).forEach { rowColors ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        rowColors.forEach { color ->
                            val hexString = String.format("#%06X", 0xFFFFFF and color.toArgb())
                            val isSelected = customThemeColor == hexString || (customThemeColor == "default" && hexString == "#ED5564")

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        onCustomThemeColorChange(hexString)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(
                                        painter = painterResource(R.drawable.check),
                                        contentDescription = null,
                                        tint = if (color.red * 0.2126 + color.green * 0.7152 + color.blue * 0.0722 > 0.5) Color.Black else Color.White,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Paleta ZERO (preto + grafite + dourado): a identidade padrão do app. */
@Composable
private fun ZeroPaletteOption(selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(ZeroPalette.Dark.surface2)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) ZeroPalette.Dark.gold else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(20.dp),
            )
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(ZeroPalette.Dark.goldStrong, ZeroPalette.Dark.gold, ZeroPalette.Light.gold)))
                .border(3.dp, ZeroPalette.Dark.base, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    painter = painterResource(R.drawable.check),
                    contentDescription = null,
                    tint = ZeroPalette.Dark.base,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.zero_palette_title),
                style = MaterialTheme.typography.titleMedium,
                color = ZeroPalette.Dark.text,
            )
            Text(
                text = stringResource(R.string.zero_palette_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = ZeroPalette.Dark.text2,
            )
        }
    }
}

@ThemePreviews
@Composable
private fun PalettePickerScreenPreview() {
    TestThemeWrapper {
        PalettePickerScreen(navController = rememberNavController())
    }
}