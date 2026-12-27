/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.isActive
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.YumaDropdownMenu
import re.muwmix.yuma.ui.component.YumaDropdownMenuItem
import re.muwmix.yuma.ui.navigation.containerTransformSource
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.yumaClickable

private val RowMinHeight = 64.dp
private val RowCoverSize = 48.dp
private val CellMinSize = 108.dp
private val WideWidth = 600.dp
private const val HIDDEN_ALPHA = 0.5f
private const val LARGE_FONT_SCALE = 1.3f

/** Com a letra do sistema aumentada o texto ganha uma segunda linha em vez de ser cortado. */
@Composable
private fun isLargeFont(): Boolean = LocalDensity.current.fontScale > LARGE_FONT_SCALE

/** Medidas de uma página da Biblioteca, que mudam com a largura e entre lista e grade. */
@Immutable
internal data class LibraryLayout(
    val margin: Dp,
    val isWide: Boolean,
    val isGridView: Boolean,
)

/** Lista ou grade da Biblioteca. Os cabeçalhos entram com [wideItem] e cuidam da própria margem. */
@Composable
internal fun LibraryGrid(
    isGridView: Boolean,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    content: LazyGridScope.(LibraryLayout) -> Unit,
) {
    val insets = LocalPlayerAwareWindowInsets.current
    BoxWithConstraints(modifier.fillMaxSize().windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal))) {
        val isWide = maxWidth >= WideWidth
        val layout = LibraryLayout(margin = if (isWide) 24.dp else 16.dp, isWide = isWide, isGridView = isGridView)
        val bottom = insets.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
        // Letra maior pede coluna mais larga, senão o nome não cabe embaixo da capa.
        val cellSize = CellMinSize * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
        LazyVerticalGrid(
            state = state,
            columns = if (isGridView) GridCells.Adaptive(cellSize) else GridCells.Fixed(if (isWide) 2 else 1),
            contentPadding =
                PaddingValues(
                    start = if (isGridView) layout.margin else 0.dp,
                    end = if (isGridView) layout.margin else 0.dp,
                    bottom = bottom + 16.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(if (isGridView) 12.dp else 0.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            content(layout)
        }
    }
}

/** Item que ocupa a largura toda da tela, também na grade, que tem margem própria. */
internal fun LazyGridScope.wideItem(
    key: String,
    layout: LibraryLayout,
    content: @Composable () -> Unit,
) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = key) {
        Box(Modifier.outset(if (layout.isGridView) layout.margin else 0.dp)) { content() }
    }
}

private fun Modifier.outset(extra: Dp): Modifier =
    if (extra == 0.dp) {
        this
    } else {
        layout { measurable, constraints ->
            val side = extra.roundToPx()
            val width = constraints.maxWidth + side * 2
            val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
        }
    }

/** Capa quadrada (ou redonda, para artista). Sem imagem mostra o ícone do tipo. */
@Composable
private fun LibraryCover(
    imageUrl: String?,
    @DrawableRes iconRes: Int,
    isRound: Boolean,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
) {
    val shape = if (isRound) CircleShape else RoundedCornerShape(cornerRadius)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (imageUrl.isNullOrBlank()) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Linha da Biblioteca: capa, nome, texto de apoio e uma ação à direita. Em dourado, o que está tocando. */
@Composable
internal fun LibraryRow(
    title: String,
    subtitle: String,
    margin: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    @DrawableRes iconRes: Int = R.drawable.queue_music,
    isRound: Boolean = false,
    isActive: Boolean = false,
    isDimmed: Boolean = false,
    transformKey: String? = null,
    subtitleMaxLines: Int = 1,
    onMenuClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val hasAction = onMenuClick != null || trailing != null
    val minLines = if (isLargeFont()) 2 else 1
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = RowMinHeight)
            .containerTransformSource(key = transformKey, cornerRadius = ZeroRadius.Small, coverUrl = imageUrl)
            // Com a alça de arrastar na linha, segurar é começar a arrastar: o menu fica só no botão.
            .yumaClickable(onLongClick = onMenuClick.takeIf { trailing == null }, onClick = onClick)
            .semantics { selected = isActive }
            .graphicsLayer { alpha = if (isDimmed) HIDDEN_ALPHA else 1f }
            // O botão tem folga própria em volta do ícone: com 8 dp ele fica na mesma linha do botão das músicas.
            .padding(start = margin, end = if (hasAction) margin - 8.dp else margin, top = 8.dp, bottom = 8.dp),
    ) {
        LibraryCover(imageUrl, iconRes, isRound, ZeroRadius.Small, Modifier.size(RowCoverSize))
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) colors.primary else colors.onSurface,
                maxLines = minLines,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = maxOf(subtitleMaxLines, minLines),
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke()
        if (onMenuClick != null) {
            IconButton(onClick = onMenuClick, modifier = Modifier.size(48.dp)) {
                Icon(
                    painter = painterResource(R.drawable.more_vert),
                    contentDescription = stringResource(R.string.more_options),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

/** O mesmo item na grade: capa grande com nome e texto de apoio embaixo. O menu abre ao segurar. */
@Composable
internal fun LibraryCell(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    @DrawableRes iconRes: Int = R.drawable.queue_music,
    isRound: Boolean = false,
    isActive: Boolean = false,
    isDimmed: Boolean = false,
    transformKey: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .containerTransformSource(key = transformKey, cornerRadius = ZeroRadius.Medium, coverUrl = imageUrl)
            .yumaClickable(onLongClick = onMenuClick, onClick = onClick)
            .semantics { selected = isActive }
            .graphicsLayer { alpha = if (isDimmed) HIDDEN_ALPHA else 1f }
            .padding(bottom = 16.dp),
    ) {
        LibraryCover(
            imageUrl = imageUrl,
            iconRes = iconRes,
            isRound = isRound,
            cornerRadius = ZeroRadius.Medium,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = if (isActive) colors.primary else colors.onSurface,
            textAlign = if (isRound) TextAlign.Center else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = if (isRound) TextAlign.Center else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Atalho fixo do topo: ícone, nome e quantas músicas há dentro. */
@Immutable
internal data class LibraryShortcut(
    val title: String,
    val detail: String,
    @param:DrawableRes val iconRes: Int,
    val transformKey: String? = null,
    val onClick: () -> Unit,
)

/** Os quatro atalhos em duas colunas; em uma linha só quando há largura, um por linha com letra grande. */
@Composable
internal fun LibraryShortcuts(
    shortcuts: List<LibraryShortcut>,
    layout: LibraryLayout,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val columns =
        when {
            layout.isWide -> if (isLargeFont()) 2 else 4
            isLargeFont() -> 1
            else -> 2
        }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.padding(horizontal = layout.margin),
    ) {
        shortcuts.chunked(columns).forEach { rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.height(IntrinsicSize.Min),
            ) {
                rowItems.forEach { shortcut ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = RowMinHeight)
                            .containerTransformSource(key = shortcut.transformKey, cornerRadius = ZeroRadius.Medium)
                            .yumaClickable(onClick = shortcut.onClick)
                            .clip(RoundedCornerShape(ZeroRadius.Medium))
                            .background(colors.surfaceContainer)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            painter = painterResource(shortcut.iconRes),
                            contentDescription = null,
                            tint = colors.onSurface,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(
                                text = shortcut.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = shortcut.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Título de seção dentro de uma página. */
@Composable
internal fun LibrarySectionTitle(
    title: String,
    margin: Dp,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = margin, end = margin - 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** Opção do menu de ordenação. */
@Immutable
internal data class LibrarySortOption(
    val label: String,
    val isSelected: Boolean,
    val onSelect: () -> Unit,
)

/** Ordem atual à esquerda (abre o menu) e as ações da lista à direita, todas com 48 dp de toque. */
@Composable
internal fun LibraryControls(
    sortLabel: String,
    options: List<LibrarySortOption>,
    margin: Dp,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit,
) {
    var isMenuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = margin, end = margin - 12.dp),
    ) {
        Box(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .yumaClickable { isMenuOpen = true },
            ) {
                Text(
                    text = sortLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                    maxLines = if (isLargeFont()) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    painter = painterResource(R.drawable.expand_more),
                    contentDescription = stringResource(R.string.sort_by),
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(20.dp),
                )
            }
            YumaDropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                options.forEach { option ->
                    YumaDropdownMenuItem(
                        text = option.label,
                        selected = option.isSelected,
                        onClick = {
                            option.onSelect()
                            isMenuOpen = false
                        },
                    )
                }
            }
        }
        actions()
    }
}

/** Botão de ícone das ações da lista. Ligado fica em dourado. */
@Composable
internal fun LibraryToolButton(
    @DrawableRes iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isOn: Boolean = false,
) {
    IconButton(onClick = onClick, modifier = modifier.size(48.dp)) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            tint = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun LibrarySortDirectionButton(isDescending: Boolean, onChange: (Boolean) -> Unit) {
    LibraryToolButton(
        iconRes = if (isDescending) R.drawable.arrow_downward else R.drawable.arrow_upward,
        label = stringResource(if (isDescending) R.string.sort_descending else R.string.sort_ascending),
        onClick = { onChange(!isDescending) },
    )
}

/** Mostra o ícone do modo para onde o toque leva. */
@Composable
internal fun LibraryViewModeButton(isGridView: Boolean, onChange: (Boolean) -> Unit) {
    LibraryToolButton(
        iconRes = if (isGridView) R.drawable.list else R.drawable.grid_view,
        label = stringResource(if (isGridView) R.string.list_view else R.string.grid_view),
        onClick = { onChange(!isGridView) },
    )
}

/** Vazio de uma página: ícone, título e uma frase dizendo o que fazer. */
@Composable
internal fun LibraryEmpty(
    @DrawableRes iconRes: Int,
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(bottom = 8.dp)
                .size(40.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (detail != null) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Vazio que distingue "nada bate com a busca" de "ainda não há nada aqui". */
internal fun LazyGridScope.emptyItem(
    layout: LibraryLayout,
    query: String,
    @DrawableRes iconRes: Int,
    @StringRes titleRes: Int,
    @StringRes detailRes: Int,
) {
    wideItem("library_empty", layout) {
        if (query.isBlank()) {
            LibraryEmpty(iconRes, stringResource(titleRes), stringResource(detailRes))
        } else {
            LibraryEmpty(R.drawable.search_off, stringResource(R.string.library_search_empty, query.trim()), null)
        }
    }
}
