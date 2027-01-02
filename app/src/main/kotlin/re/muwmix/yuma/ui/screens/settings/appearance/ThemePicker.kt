package re.muwmix.yuma.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.skin.SkinPreview
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.ZeroSkin
import re.muwmix.yuma.ui.theme.shape

/** Temas do app, cada um mostrado com o próprio fundo e a própria barra de tempo. */
@Composable
internal fun ThemePicker(
    selected: ZeroSkin?,
    onSelect: (skin: ZeroSkin, from: Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLargeFont = LocalDensity.current.fontScale > 1.3f
    Column(modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ThemeCard(
            skin = ZeroSkin.ZERO,
            isSelected = selected == ZeroSkin.ZERO,
            onClick = { onSelect(ZeroSkin.ZERO, it) },
            modifier = Modifier.fillMaxWidth(),
        )
        val otherSkins = ZeroSkin.entries.filter { it != ZeroSkin.ZERO }
        if (isLargeFont) {
            otherSkins.forEach { skin ->
                ThemeCard(
                    skin = skin,
                    isSelected = selected == skin,
                    onClick = { onSelect(skin, it) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            otherSkins.chunked(2).forEach { row ->
                // Mesma altura para o par, mesmo quando só uma das descrições quebra linha.
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { skin ->
                        ThemeCard(
                            skin = skin,
                            isSelected = selected == skin,
                            onClick = { onSelect(skin, it) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.themes_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ThemeCard(
    skin: ZeroSkin,
    isSelected: Boolean,
    onClick: (center: Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = skin.palette
    val place = remember { CenterInRoot() }
    val shape = skin.shape(ZeroRadius.Large)
    Column(
        modifier
            .trackCenter(place)
            .clip(shape)
            .background(palette.surface2)
            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.gold else palette.line, shape)
            .selectable(selected = isSelected, role = Role.RadioButton) { onClick(place.value) },
    ) {
        SkinPreview(skin = skin, modifier = Modifier.fillMaxWidth().height(112.dp), isAnimated = isSelected)
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(skin.title),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isSelected) {
                    Icon(
                        painter = painterResource(R.drawable.check),
                        contentDescription = null,
                        tint = palette.gold,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = stringResource(skin.description),
                style = MaterialTheme.typography.bodySmall,
                color = palette.text2,
            )
            if (skin.isDarkOnly) {
                Text(
                    text = stringResource(R.string.dark_theme_only_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.text2.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Centro de um item na tela, lido só no toque: mudar de lugar não recompõe nada. */
internal class CenterInRoot(
    var value: Offset = Offset.Zero,
)

internal fun Modifier.trackCenter(place: CenterInRoot): Modifier = onGloballyPositioned { place.value = it.boundsInRoot().center }

@get:StringRes
private val ZeroSkin.title: Int
    get() =
        when (this) {
            ZeroSkin.ZERO -> R.string.zero_palette_title
            ZeroSkin.CONSTELLATION -> R.string.theme_constellation
            ZeroSkin.OVERCLOCK -> R.string.theme_overclock
            ZeroSkin.RECEIVER -> R.string.theme_receiver
            ZeroSkin.ECLIPSE -> R.string.theme_eclipse
        }

@get:StringRes
private val ZeroSkin.description: Int
    get() =
        when (this) {
            ZeroSkin.ZERO -> R.string.zero_palette_subtitle
            ZeroSkin.CONSTELLATION -> R.string.theme_constellation_desc
            ZeroSkin.OVERCLOCK -> R.string.theme_overclock_desc
            ZeroSkin.RECEIVER -> R.string.theme_receiver_desc
            ZeroSkin.ECLIPSE -> R.string.theme_eclipse_desc
        }
