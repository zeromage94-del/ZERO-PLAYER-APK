/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.collection

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.ui.component.IconButton as LongClickIconButton
import re.muwmix.yuma.ui.component.YumaTopBarTitle
import re.muwmix.yuma.ui.screens.library.LibrarySearchField

/** Busca aberta na barra. Voltar e o X chamam [onClose]. */
@Immutable
internal class CollectionSearch(
    val query: String,
    val onQueryChange: (String) -> Unit,
    val onClose: () -> Unit,
)

/** Músicas escolhidas. [actions] são os botões próprios da tela, antes de "escolher todas" e do menu. */
@Immutable
internal class CollectionSelection(
    val count: Int,
    val isAllSelected: Boolean,
    val onClose: () -> Unit,
    val onToggleAll: () -> Unit,
    val onMenu: () -> Unit,
    val actions: @Composable RowScope.() -> Unit = {},
)

/**
 * Barra de uma coleção: transparente sobre a capa, cheia e com o nome quando o cabeçalho sai da tela.
 * A busca e a seleção tomam o lugar dela.
 */
@Composable
internal fun ZeroCollectionTopBar(
    title: String,
    scrollProgress: () -> Float,
    onBack: () -> Unit,
    onBackToMain: () -> Unit,
    modifier: Modifier = Modifier,
    search: CollectionSearch? = null,
    selection: CollectionSelection? = null,
    buttonModifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val base = MaterialTheme.colorScheme.surface
    val isTitleVisible by remember(scrollProgress) { derivedStateOf { scrollProgress() >= 1f } }
    val isCovered = search != null || selection != null
    Box(
        modifier
            .fillMaxWidth()
            .drawBehind { drawRect(base, alpha = if (isCovered) 1f else scrollProgress()) }
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal))
            .statusBarsPadding(),
    ) {
        when {
            selection != null -> SelectionBar(selection)

            search != null ->
                LibrarySearchField(
                    text = search.query,
                    hint = stringResource(R.string.search),
                    onTextChange = search.onQueryChange,
                    onClose = search.onClose,
                )

            else ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.height(AppBarHeight).padding(horizontal = 4.dp),
                ) {
                    LongClickIconButton(onClick = onBack, onLongClick = onBackToMain, modifier = buttonModifier) {
                        Icon(painterResource(R.drawable.arrow_back), contentDescription = stringResource(R.string.back_button_desc))
                    }
                    Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        YumaTopBarTitle(visible = isTitleVisible, text = title)
                    }
                    actions()
                }
        }
    }
}

@Composable
private fun SelectionBar(selection: CollectionSelection) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(AppBarHeight).padding(horizontal = 4.dp),
    ) {
        CollectionBarButton(R.drawable.close, R.string.close, selection.onClose)
        Text(
            text = pluralStringResource(R.plurals.n_selected, selection.count, selection.count),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        selection.actions(this)
        CollectionBarButton(
            iconRes = if (selection.isAllSelected) R.drawable.deselect else R.drawable.select_all,
            labelRes = if (selection.isAllSelected) R.string.clear_selection else R.string.select,
            onClick = selection.onToggleAll,
        )
        CollectionBarButton(R.drawable.more_vert, R.string.more_options, selection.onMenu, isEnabled = selection.count > 0)
    }
}

@Composable
internal fun CollectionBarButton(
    @DrawableRes iconRes: Int,
    @StringRes labelRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
) {
    IconButton(onClick = onClick, enabled = isEnabled, modifier = modifier) {
        Icon(painterResource(iconRes), contentDescription = stringResource(labelRes))
    }
}

/** Curtir a coleção. Dourado quando já está curtida. */
@Composable
internal fun CollectionLikeButton(
    isLiked: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(if (isLiked) R.drawable.favorite else R.drawable.favorite_border),
            contentDescription = stringResource(if (isLiked) R.string.action_remove_like else R.string.action_like),
            tint = if (isLiked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    }
}
