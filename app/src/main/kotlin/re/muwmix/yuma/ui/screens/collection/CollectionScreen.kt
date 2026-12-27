/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.collection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.ui.component.DraggableScrollbar
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.component.rememberArtworkBackground
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.scaffold.rememberHeaderScrollProgress
import re.muwmix.yuma.ui.theme.ZeroRadius

/** Até onde a cor da capa desce além dela: some antes da linha de dados, que fica sobre o fundo do app. */
private val TintBelowCover = 72.dp
private const val SKELETON_ROWS = 8

/**
 * Tela de uma coleção: a cor da capa só no topo, a lista e a barra por cima. Com [isHeaderShown] a lista
 * começa atrás da barra, e o primeiro item tem de ser o [ZeroCollectionHeader] ou o [CollectionSkeleton].
 */
@Composable
internal fun ZeroCollectionScreen(
    title: String,
    cover: String?,
    listState: LazyListState,
    isHeaderShown: Boolean,
    topBar: @Composable (scrollProgress: () -> Float) -> Unit,
    modifier: Modifier = Modifier,
    itemsBeforeTracks: Int = 0,
    collapseDistance: Dp = CollectionCoverSize + 40.dp,
    hasScrollbar: Boolean = true,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scrollProgress =
        rememberHeaderScrollProgress(
            lazyListState = listState,
            hasCollapsibleHeader = isHeaderShown,
            collapseDistance = collapseDistance,
        )
    val insets = LocalPlayerAwareWindowInsets.current
    val listInsets = if (isHeaderShown) insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) else insets
    ShowHeaderWhenItReturns(isHeaderShown, listState)

    val body: @Composable BoxScope.() -> Unit = {
        LazyColumn(
            state = listState,
            contentPadding = listInsets.union(WindowInsets.ime).asPaddingValues(),
            modifier = Modifier.fillMaxSize(),
            content = content,
        )
        if (hasScrollbar) {
            DraggableScrollbar(
                scrollState = listState,
                headerItems = itemsBeforeTracks,
                modifier = Modifier
                    .padding(insets.union(WindowInsets.ime).asPaddingValues())
                    .align(Alignment.CenterEnd),
            )
        }
        topBar(scrollProgress)
        overlay()
    }
    val root = modifier
        .fillMaxSize()
        .semantics { paneTitle = title }
        .coverTint(cover.takeIf { isHeaderShown }, listState)
    if (onRefresh == null) {
        Box(root, content = body)
    } else {
        ExpressivePullToRefreshBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = root, content = body)
    }
}

/** A lista fica presa no item visível: ao fechar a busca o cabeçalho voltaria acima dele, fora da tela. */
@Composable
private fun ShowHeaderWhenItReturns(
    isHeaderShown: Boolean,
    listState: LazyListState,
) {
    var wasShown by remember { mutableStateOf(isHeaderShown) }
    if (wasShown != isHeaderShown) {
        SideEffect {
            wasShown = isHeaderShown
            if (isHeaderShown) listState.requestScrollToItem(0)
        }
    }
}

/** Fundo do app com a cor da capa descendo do topo; acompanha a rolagem sem recompor nada. */
@Composable
private fun Modifier.coverTint(
    cover: String?,
    listState: LazyListState,
): Modifier {
    val base = MaterialTheme.colorScheme.surface
    val tint = rememberArtworkBackground(cover).animatedColor
    val height = WindowInsets.systemBars.asPaddingValues().calculateTopPadding() + AppBarHeight + CollectionCoverSize + TintBelowCover
    return drawBehind {
        drawRect(base)
        val scrolled = listState.firstVisibleItemScrollOffset.toFloat()
        val end = height.toPx() - scrolled
        if (cover != null && listState.firstVisibleItemIndex == 0 && end > 0f) {
            drawRect(
                brush = Brush.verticalGradient(listOf(tint.value, base), startY = -scrolled, endY = end),
                size = Size(size.width, end),
            )
        }
    }
}

/** Cabeçalho e linhas enquanto a lista carrega, no mesmo tamanho dos de verdade. */
@Composable
internal fun CollectionSkeleton(modifier: Modifier = Modifier) {
    val top = WindowInsets.systemBars.asPaddingValues().calculateTopPadding() + AppBarHeight
    val block = MaterialTheme.colorScheme.onSurface
    val label = stringResource(R.string.loading)
    ShimmerHost(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = label }
            .padding(top = top, start = 16.dp, end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.size(CollectionCoverSize).background(block, RoundedCornerShape(ZeroRadius.Large)))
        Spacer(Modifier.height(20.dp))
        Spacer(Modifier.size(width = 200.dp, height = 24.dp).background(block, RoundedCornerShape(ZeroRadius.Small)))
        Spacer(Modifier.height(16.dp))
        Spacer(Modifier.size(width = 140.dp, height = 16.dp).background(block, RoundedCornerShape(ZeroRadius.Small)))
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f).height(48.dp).background(block, CircleShape))
            Spacer(Modifier.weight(1.15f).height(48.dp).background(block, CircleShape))
            Spacer(Modifier.size(48.dp).background(block, CircleShape))
        }
        Spacer(Modifier.height(8.dp))
        repeat(SKELETON_ROWS) { ListItemPlaceHolder(Modifier.offset(x = (-8).dp)) }
    }
}
