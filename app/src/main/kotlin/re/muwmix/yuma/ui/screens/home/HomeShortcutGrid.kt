/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.db.entities.LocalItem
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.ui.navigation.containerTransformSource
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.boldIf
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.theme.zeroShape

/** Quantos atalhos abrem o Início; o resto de "Continuar ouvindo" segue na fileira de baixo. */
internal const val HomeShortcutCount = 8

private val ShortcutHeight = 56.dp
private val ShortcutArtistCoverSize = 44.dp
private val ShortcutGap = 8.dp

/** Atalhos em 2 colunas (3 a partir de 600 dp, 4 a partir de 840 dp). */
@Composable
internal fun <T> HomeShortcutGrid(
    items: List<T>,
    modifier: Modifier = Modifier,
    itemContent: @Composable (T) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = HomeLayoutConfig.shortcutColumns(maxWidth)
        Column(
            verticalArrangement = Arrangement.spacedBy(ShortcutGap),
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            items.chunked(columns).forEach { rowItems ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ShortcutGap),
                    modifier = Modifier.height(IntrinsicSize.Min),
                ) {
                    rowItems.forEach { item ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            propagateMinConstraints = true,
                        ) { itemContent(item) }
                    }
                    repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun HomeShortcutCell(
    title: String,
    imageUrl: String?,
    isArtist: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    transformKey: String? = null,
    isActive: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val density = LocalDensity.current
    val shape = zeroShape(ZeroRadius.Medium)
    val coverSize = if (isArtist) ShortcutArtistCoverSize else ShortcutHeight
    val imageRequest = remember(imageUrl, coverSize) {
        val sizePx = with(density) { coverSize.roundToPx() }
        ImageRequest.Builder(context)
            .data(imageUrl)
            .size(sizePx, sizePx)
            .allowHardware(true)
            .build()
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = ShortcutHeight)
            .containerTransformSource(key = transformKey, cornerRadius = ZeroRadius.Medium, coverUrl = imageUrl)
            .yumaClickable(onLongClick = onLongClick, onClick = onClick)
            .semantics { selected = isActive }
            .clip(shape)
            .background(colors.surfaceContainer),
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .padding((ShortcutHeight - coverSize) / 2)
                .size(coverSize)
                .clip(if (isArtist) CircleShape else RectangleShape),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.boldIf(isActive),
            color = if (isActive) colors.primary else colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        )
    }
}

/** "Continuar ouvindo" como atalhos; o que está tocando aparece em dourado. */
@Composable
internal fun HomeLocalShortcuts(
    items: List<LocalItem>,
    mediaContext: HomeFeedMediaContext,
    modifier: Modifier = Modifier,
) {
    val current = mediaContext.mediaMetadata()
    val playingFrom by mediaContext.playerConnection.queueTitle.collectAsStateWithLifecycle()
    HomeShortcutGrid(items = items, modifier = modifier) { item ->
        HomeShortcutCell(
            title = item.title,
            imageUrl = item.thumbnailUrl,
            isArtist = item is Artist,
            isActive =
                when (item) {
                    is Song -> item.id == current?.id
                    is Album -> item.id == current?.album?.id
                    is Playlist -> item.title == playingFrom
                    is Artist -> false
                },
            transformKey =
                when (item) {
                    is Album -> "album-${item.id}"
                    is Artist -> "artist-${item.id}"
                    is Song, is Playlist -> null
                },
            onClick = { openLocalItem(item, mediaContext) },
            onLongClick = { showLocalItemMenu(item, mediaContext) },
        )
    }
}
