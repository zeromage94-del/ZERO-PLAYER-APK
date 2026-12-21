/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.R
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifySimpleArtist
import re.muwmix.yuma.ui.component.YumaHeroHeaderContainer
import re.muwmix.yuma.ui.settings.SettingsAnimations
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.LocalYumaColors
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.theme.yumaGlassCard
import re.muwmix.yuma.ui.utils.HeaderDownloadProgressIndicator
import re.muwmix.yuma.ui.utils.HeaderDownloadState
import re.muwmix.yuma.ui.utils.resize
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun SpotifyAlbumHeader(
    album: SpotifyAlbum,
    tracksCount: Int,
    systemBarsTopPadding: Dp,
    headerProgress: () -> Float,
    disableBlur: Boolean = false,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: (() -> Unit)? = null,
    downloadState: HeaderDownloadState = HeaderDownloadState.None,
    onArtistClick: ((SpotifySimpleArtist) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val thumbnailUrl = remember(album) { SpotifyMapper.getAlbumThumbnail(album)?.resize(544, 544) }
    val artists = remember(album.artists) { album.artists.joinToString { it.name } }
    val shuffleLabel = stringResource(R.string.shuffle)
    val downloadLabel = stringResource(R.string.action_download)

    YumaHeroHeaderContainer(
        systemBarsTopPadding = systemBarsTopPadding,
        headerProgress = headerProgress,
        thumbnailUrl = thumbnailUrl,
        disableBlur = disableBlur,
        modifier = modifier,
    ) {
        Text(
            text = album.name,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        if (artists.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            // Cada artista abre a própria página, como no cabeçalho dos álbuns do YouTube Music.
            Row(
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            ) {
                album.artists.forEachIndexed { index, artist ->
                    Text(
                        text = if (index < album.artists.lastIndex) "${artist.name}, " else artist.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier =
                            if (onArtistClick != null) {
                                Modifier.clickable(role = Role.Button) { onArtistClick(artist) }
                            } else {
                                Modifier
                            },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val total = if (album.totalTracks > 0) album.totalTracks else tracksCount
            MetadataChip(icon = R.drawable.music_note, text = pluralStringResource(R.plurals.n_song, total, total))
            album.releaseDate?.takeIf(String::isNotBlank)?.let { date ->
                MetadataChip(icon = R.drawable.calendar_today, text = albumDateLabel(date))
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(48.dp)
                            .yumaClickable(
                                pressedScale = SettingsAnimations.PressScale,
                                enabled = tracksCount > 0,
                                onClick = onPlayAll,
                            )
                            .background(
                                color =
                                    if (tracksCount > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                                    },
                                shape = CircleShape,
                            )
                            .clip(CircleShape)
                            .semantics(mergeDescendants = true) { role = Role.Button },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.play),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(SettingsDimensions.RowIconInnerSize),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.play),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .size(48.dp)
                            .yumaClickable(
                                pressedScale = SettingsAnimations.PressScale,
                                enabled = tracksCount > 0,
                                onClick = onShuffle,
                            )
                            .yumaGlassCard(
                                shape = CircleShape,
                                backgroundColor = LocalYumaColors.current.glassBackground,
                            )
                            .clip(CircleShape)
                            .semantics(mergeDescendants = true) {
                                contentDescription = shuffleLabel
                                role = Role.Button
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.shuffle),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(SettingsDimensions.RowIconInnerSize),
                    )
                }

                if (onDownload != null) {
                    Box(
                        modifier =
                            Modifier
                                .size(48.dp)
                                .yumaClickable(
                                    pressedScale = SettingsAnimations.PressScale,
                                    enabled = tracksCount > 0,
                                    onClick = onDownload,
                                )
                                .yumaGlassCard(
                                    shape = CircleShape,
                                    backgroundColor = LocalYumaColors.current.glassBackground,
                                )
                                .clip(CircleShape)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = downloadLabel
                                    role = Role.Button
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        when (downloadState) {
                            HeaderDownloadState.Completed ->
                                Icon(
                                    painter = painterResource(R.drawable.offline),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(SettingsDimensions.RowIconInnerSize),
                                )
                            is HeaderDownloadState.Partial -> HeaderDownloadProgressIndicator(progress = downloadState.progress)
                            HeaderDownloadState.None ->
                                Icon(
                                    painter = painterResource(R.drawable.download),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(SettingsDimensions.RowIconInnerSize),
                                )
                        }
                    }
                }
        }
    }
}

/** `2001-07-30T00:00:00Z` as the reader writes dates; anything else (just the year) stays as it came. */
internal fun albumDateLabel(
    releaseDate: String,
    locale: Locale = Locale.getDefault(),
): String =
    runCatching {
        LocalDate
            .parse(releaseDate.take(10))
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }.getOrDefault(releaseDate)
