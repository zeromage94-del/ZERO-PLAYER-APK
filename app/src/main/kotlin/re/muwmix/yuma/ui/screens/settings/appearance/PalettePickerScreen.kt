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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CustomThemeColorKey
import re.muwmix.yuma.constants.DefaultCustomThemeColor
import re.muwmix.yuma.constants.DefaultDynamicTheme
import re.muwmix.yuma.constants.DynamicThemeKey
import re.muwmix.yuma.ui.component.IconButton
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.skin.LocalThemeReveal
import re.muwmix.yuma.ui.theme.ThemePreviews
import re.muwmix.yuma.ui.theme.TestThemeWrapper
import re.muwmix.yuma.ui.theme.ZeroSkin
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
    val (dynamicTheme, onDynamicThemeChange) = rememberPreference(
        DynamicThemeKey,
        defaultValue = DefaultDynamicTheme,
    )
    val themeReveal = LocalThemeReveal.current
    val isStill = LocalAnimationsDisabled.current
    val select: (String, Offset) -> Unit = { value, from ->
        val apply = {
            onCustomThemeColorChange(value)
            if (dynamicTheme) onDynamicThemeChange(false)
        }
        val isSame = !dynamicTheme && value == customThemeColor
        if (themeReveal == null || isStill || isSame) apply() else themeReveal.change(from, apply)
    }

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.themes_and_colors)) },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
        ) {
            ThemePicker(
                selected = if (dynamicTheme) null else ZeroSkin.fromPreference(customThemeColor),
                onSelect = { skin, from -> select(skin.preferenceValue, from) },
                modifier = Modifier.padding(top = 16.dp),
            )

            Text(
                text = stringResource(R.string.palette_picker_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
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
                            val isSelected = !dynamicTheme && (customThemeColor == hexString || (customThemeColor == "default" && hexString == "#ED5564"))

                            val place = remember { CenterInRoot() }
                            Box(
                                modifier = Modifier
                                    .trackCenter(place)
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .clickable(role = Role.Button) {
                                        select(hexString, place.value)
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

@ThemePreviews
@Composable
private fun PalettePickerScreenPreview() {
    TestThemeWrapper {
        PalettePickerScreen(navController = rememberNavController())
    }
}
