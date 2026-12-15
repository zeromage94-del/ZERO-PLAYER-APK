/*
 * YumaPlayer (2026) | Original work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalHazeApi::class)

package moe.rukamori.archivetune.ui.scaffold.accountmenu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.settings.SettingsDimensions

@Composable
internal fun TopBarAccountDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    blurRadius: Float = SettingsDimensions.BlurRadiusDefault,
    blurNavBar: Boolean = true,
    pureBlack: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val surfaceColor = if (pureBlack) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = if (pureBlack) Color.White else MaterialTheme.colorScheme.onSurface
    val menuTitle = stringResource(R.string.more_options)

    // DropdownMenu renders inside a separate Android Popup Window; sampling a main-window
    // HazeState GraphicsLayer across windows is unsupported in HWUI/Haze and can corrupt
    // RenderNode trees on Android 16/17. Use a crisp translucent container instead.
    val popupBackground = if (pureBlack) Color.Black.copy(alpha = 0.96f) else surfaceColor.copy(alpha = 0.96f)
    val popupBorderColor =
        if (blurNavBar && hazeState != null) {
            contentColor.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = null,
        shape = shape,
        modifier = modifier
            .widthIn(min = 230.dp, max = 290.dp)
            .shadow(SettingsDimensions.BottomSheetShadowElevation, shape)
            .clip(shape)
            .background(popupBackground)
            .border(
                width = SettingsDimensions.GlassBorderThickness,
                color = popupBorderColor,
                shape = shape,
            )
            .semantics { paneTitle = menuTitle },
        content = content,
    )
}
