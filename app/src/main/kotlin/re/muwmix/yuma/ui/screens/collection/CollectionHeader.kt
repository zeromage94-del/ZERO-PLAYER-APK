/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.collection

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.ZeroQualityBadge
import re.muwmix.yuma.ui.component.rememberLargeCoverRequest
import re.muwmix.yuma.ui.theme.ZeroPalette
import re.muwmix.yuma.ui.theme.ZeroRadius
import re.muwmix.yuma.ui.utils.resize

internal val CollectionCoverSize = 208.dp
private val WideWidth = 600.dp
private val WideActionsMaxWidth = 420.dp
private val ActionSize = 48.dp
internal const val LARGE_FONT_SCALE = 1.3f
private const val COLLAPSED_DESCRIPTION_LINES = 2

/** Quem fez o álbum ou é dono da playlist. Sem [onClick] é só texto. */
@Immutable
internal class CollectionAuthor(
    val name: String,
    val onClick: (() -> Unit)? = null,
)

/**
 * Cabeçalho de álbum, playlist, curtidas, mais tocadas e cache: capa, nome, autoria, uma linha de dados e
 * as três ações de sempre, na mesma ordem. Ação nula não aparece; o resto da tela fica no menu da barra.
 */
@Composable
internal fun ZeroCollectionHeader(
    title: String,
    metadata: String,
    covers: List<String>,
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int = R.drawable.queue_music,
    authors: List<CollectionAuthor> = emptyList(),
    quality: AudioQuality? = null,
    description: String? = null,
    onPlay: (() -> Unit)? = null,
    onShuffle: (() -> Unit)? = null,
    download: CollectionDownload? = null,
    onDownload: () -> Unit = {},
    notice: (@Composable () -> Unit)? = null,
) {
    val top = WindowInsets.systemBars.asPaddingValues().calculateTopPadding() + AppBarHeight
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = top, bottom = 8.dp)) {
        val isWide = maxWidth >= WideWidth
        val texts: @Composable () -> Unit = {
            CollectionTexts(title, metadata, authors, quality, description, isWide)
        }
        val actions: @Composable () -> Unit = {
            CollectionActions(onPlay, onShuffle, download, onDownload)
        }
        if (isWide) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            ) {
                CollectionCover(covers, iconRes)
                Column(Modifier.weight(1f)) {
                    texts()
                    Column(Modifier.widthIn(max = WideActionsMaxWidth).padding(top = 16.dp)) {
                        actions()
                        notice?.invoke()
                    }
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                CollectionCover(covers, iconRes)
                Spacer(Modifier.height(16.dp))
                texts()
                Spacer(Modifier.height(16.dp))
                actions()
                notice?.invoke()
            }
        }
    }
}

/** Uma capa, um mosaico quando há quatro, ou o ícone do tipo quando não há nenhuma. */
@Composable
private fun CollectionCover(
    covers: List<String>,
    @DrawableRes iconRes: Int,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(CollectionCoverSize)
            .shadow(16.dp, RoundedCornerShape(ZeroRadius.Large))
            .clip(RoundedCornerShape(ZeroRadius.Large))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        when {
            covers.isEmpty() ->
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(64.dp),
                )

            covers.size < 4 -> CoverImage(covers.first(), 544, Modifier.fillMaxSize())

            else ->
                Column(Modifier.fillMaxSize()) {
                    covers.take(4).chunked(2).forEach { pair ->
                        Row(Modifier.weight(1f)) {
                            pair.forEach { CoverImage(it, 272, Modifier.weight(1f).fillMaxHeight()) }
                        }
                    }
                }
        }
    }
}

@Composable
private fun CoverImage(
    url: String,
    sizePx: Int,
    modifier: Modifier,
) {
    AsyncImage(
        model = rememberLargeCoverRequest(url.resize(sizePx, sizePx)),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

@Composable
private fun CollectionTexts(
    title: String,
    metadata: String,
    authors: List<CollectionAuthor>,
    quality: AudioQuality?,
    description: String?,
    isWide: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val align = if (isWide) TextAlign.Start else TextAlign.Center
    val arrangement = if (isWide) Arrangement.Start else Arrangement.Center
    Column(
        horizontalAlignment = if (isWide) Alignment.Start else Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
            textAlign = align,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        if (authors.isNotEmpty()) {
            FlowRow(horizontalArrangement = arrangement, maxLines = 2) {
                authors.forEachIndexed { index, author ->
                    val text = if (index < authors.lastIndex) "${author.name}, " else author.name
                    val click = author.onClick
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            if (click == null) {
                                Modifier.padding(vertical = 4.dp)
                            } else {
                                Modifier
                                    .clickable(role = Role.Button, onClick = click)
                                    .heightIn(min = ActionSize)
                            },
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(4.dp))
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, if (isWide) Alignment.Start else Alignment.CenterHorizontally),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (metadata.isNotEmpty()) {
                Text(
                    text = metadata,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = align,
                )
            }
            if (quality != null) {
                ZeroQualityBadge(
                    quality = quality,
                    palette = if (colors.surface.luminance() > 0.5f) ZeroPalette.Light else ZeroPalette.Dark,
                )
            }
        }
        if (!description.isNullOrBlank()) CollectionDescription(description, align)
    }
}

/** Só o começo do texto; tocar mostra o resto. */
@Composable
internal fun CollectionDescription(
    description: String,
    align: TextAlign,
    modifier: Modifier = Modifier,
    collapsedLines: Int = COLLAPSED_DESCRIPTION_LINES,
) {
    var isExpanded by rememberSaveable(description) { mutableStateOf(false) }
    Text(
        text = description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        maxLines = if (isExpanded) Int.MAX_VALUE else collapsedLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clickable { isExpanded = !isExpanded }
            .padding(vertical = 8.dp),
    )
}

/** Tocar, Aleatório e Baixar. Com letra grande, Tocar ganha uma linha só dele para nenhum nome ser cortado. */
@Composable
internal fun CollectionActions(
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    download: CollectionDownload?,
    onDownload: () -> Unit,
) {
    if (onPlay == null && onShuffle == null && download == null) return
    val isStacked = LocalDensity.current.fontScale > LARGE_FONT_SCALE && onPlay != null && onShuffle != null
    val play: @Composable (Modifier) -> Unit = { modifier ->
        if (onPlay != null) CollectionButton(R.string.play, R.drawable.play, onPlay, modifier, isPrimary = true)
    }
    if (isStacked) {
        play(Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (!isStacked) play(Modifier.weight(1f))
        if (onShuffle != null) {
            CollectionButton(R.string.shuffle, R.drawable.shuffle, onShuffle, Modifier.weight(1.15f), isPrimary = onPlay == null)
        }
        if (download != null) CollectionDownloadButton(download, onDownload)
    }
}

@Composable
private fun CollectionButton(
    @StringRes labelRes: Int,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier,
    isPrimary: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        shape = CircleShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (isPrimary) colors.primary else colors.surfaceContainerHighest,
                contentColor = if (isPrimary) colors.onPrimary else colors.onSurface,
            ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = ActionSize),
    ) {
        Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(20.dp))
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun CollectionDownloadButton(
    download: CollectionDownload,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val label =
        stringResource(
            when (download) {
                CollectionDownload.Available -> R.string.action_download
                is CollectionDownload.Running -> R.string.downloading
                is CollectionDownload.Done -> R.string.download_all_done
            },
        )
    val progress = (download as? CollectionDownload.Running)?.progress
    FilledIconButton(
        onClick = onClick,
        shape = CircleShape,
        colors =
            IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.surfaceContainerHighest,
                contentColor = colors.onSurface,
            ),
        modifier = Modifier
            .size(ActionSize)
            .semantics {
                contentDescription = label
                if (progress != null) stateDescription = "${(progress * 100).toInt()}%"
            },
    ) {
        if (download is CollectionDownload.Running) {
            CircularProgressIndicator(
                progress = { progress ?: 0f },
                color = colors.onSurface,
                trackColor = colors.outlineVariant,
                strokeWidth = 2.5.dp,
                gapSize = 0.dp,
                modifier = Modifier.size(36.dp),
            )
        }
        Icon(
            painter = painterResource(if (download is CollectionDownload.Done) R.drawable.offline else R.drawable.download),
            contentDescription = null,
            modifier = Modifier.size(if (download is CollectionDownload.Running) 16.dp else 22.dp),
        )
    }
}

/** "41 min" ou "4 h 22 min". Nulo quando a duração não é conhecida. */
@Composable
internal fun collectionDuration(seconds: Int): String? {
    val (hours, minutes) = hoursAndMinutes(seconds) ?: return null
    return if (hours > 0) {
        stringResource(R.string.widget_listening_time_hours_minutes, hours, minutes)
    } else {
        stringResource(R.string.widget_listening_time_minutes, minutes)
    }
}

internal fun hoursAndMinutes(seconds: Int): Pair<Int, Int>? {
    if (seconds <= 0) return null
    val minutes = ((seconds + 30) / 60).coerceAtLeast(1)
    return minutes / 60 to minutes % 60
}
