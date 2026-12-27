/*
 * YumaPlayer (2026) | Original work by MuwMix / GPL-3.0 License
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.ui.navigation.containerTransformSource
import re.muwmix.yuma.ui.screens.collection.CollectionDescription
import re.muwmix.yuma.ui.screens.home.HomeSectionHeader
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.utils.resize
import re.muwmix.yuma.utils.joinByBullet

private const val ABOUT_COLLAPSED_LINES = 5

/** Último lançamento em destaque: tocar no cartão abre o álbum, o botão toca. */
@Composable
internal fun ArtistLatestReleaseCard(
    album: AlbumItem,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(ZeroRadius.Medium)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .containerTransformSource(key = "album-${album.id}", cornerRadius = ZeroRadius.Medium, coverUrl = album.thumbnail)
            .yumaClickable(onLongClick = onMenu, onClick = onOpen)
            .clip(shape)
            .background(colors.surfaceContainer)
            .padding(12.dp),
    ) {
        AsyncImage(
            model = album.thumbnail.resize(272, 272),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(ZeroRadius.Small))
                .background(colors.surfaceContainerHigh),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = joinByBullet(stringResource(R.string.new_releases), album.year?.toString()),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = album.title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FilledIconButton(
            onClick = onPlay,
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.surfaceContainerHighest,
                    contentColor = colors.onSurface,
                ),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(painterResource(R.drawable.play), contentDescription = stringResource(R.string.play), modifier = Modifier.size(22.dp))
        }
    }
}

/** Biografia no fim da página, começando recolhida. */
@Composable
internal fun ArtistAboutSection(
    description: String,
    artistName: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(top = 8.dp, bottom = 16.dp)) {
        HomeSectionHeader(title = joinWords(stringResource(R.string.about), artistName))
        CollectionDescription(
            description = description,
            align = TextAlign.Start,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            collapsedLines = ABOUT_COLLAPSED_LINES,
        )
    }
}

private fun joinWords(vararg words: String?): String = words.filterNot { it.isNullOrBlank() }.joinToString(" ")
