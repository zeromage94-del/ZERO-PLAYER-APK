/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.constants.CONTENT_TYPE_HEADER
import re.muwmix.yuma.constants.CONTENT_TYPE_LIST
import re.muwmix.yuma.constants.CONTENT_TYPE_SONG
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.innertube.models.BrowseEndpoint
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.WatchEndpoint
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.pages.ArtistSection
import re.muwmix.yuma.innertube.pages.ArtistSectionLayout
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.YouTubeQueue
import re.muwmix.yuma.ui.component.MenuState
import re.muwmix.yuma.ui.component.SwipeToSongBox
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.haptics.YumaHaptics
import re.muwmix.yuma.ui.screens.home.HomeLayoutConfig
import re.muwmix.yuma.ui.screens.home.HomeSectionHeader
import re.muwmix.yuma.ui.screens.home.YouTubeGridItemWrapper
import re.muwmix.yuma.ui.screens.playlist.download.DownloadAllButton
import re.muwmix.yuma.ui.screens.playlist.download.artistTopSongsDownloadJobId
import timber.log.Timber

/** Largura dos cartões, a mesma das prateleiras do Início. */
@Composable
internal fun artistShelfCardWidth(): Dp =
    with(LocalDensity.current) { HomeLayoutConfig.cardWidth(LocalWindowInfo.current.containerSize.width.toDp()) }

internal fun LazyListScope.artistOnlineSections(
    artistId: String,
    uiState: ArtistUiState,
    cardWidth: Dp,
    isSwipeEnabled: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    menuState: MenuState,
    haptics: YumaHaptics,
    coroutineScope: CoroutineScope,
) {
    val artistPage = uiState.artistPage ?: return

    fun openMenu(item: YTItem) = showYTItemMenu(menuState, item, navController, coroutineScope)

    findArtistLatestRelease(artistPage)?.let { album ->
        item(key = ARTIST_KEY_LATEST_RELEASE, contentType = ARTIST_KEY_LATEST_RELEASE) {
            ArtistLatestReleaseCard(
                album = album,
                onOpen = { navController.navigate("album/${album.id}") },
                onPlay = { playerConnection.playQueue(YouTubeQueue(WatchEndpoint(playlistId = album.playlistId))) },
                onMenu = {
                    haptics.longPress()
                    openMenu(album)
                },
            )
        }
    }

    artistPage.sections.fastForEach { section ->
        if (section.items.isEmpty()) return@fastForEach
        val sectionKey = "${section.title}_${section.items.first().id}_${section.moreEndpoint?.browseId.orEmpty()}"
        val isSongList = section.layout == ArtistSectionLayout.LIST && section.items.all { it is SongItem }
        item(key = "youtube_section_header_$sectionKey", contentType = CONTENT_TYPE_HEADER) {
            ArtistSectionHeader(
                section = section,
                artistId = artistId,
                artistName = artistPage.artist.title,
                onOpenAll = section.moreEndpoint?.let { endpoint -> { openArtistItems(navController, artistId, section.title, endpoint) } },
            )
        }

        if (isSongList) {
            itemsIndexed(
                items = section.items.filterIsInstance<SongItem>().distinctBy { it.id },
                key = { index, song -> "youtube_song_${song.id}_$index" },
                contentType = { _, _ -> CONTENT_TYPE_SONG },
            ) { _, song ->
                ArtistOnlineSongRow(
                    song = song,
                    isSwipeEnabled = isSwipeEnabled,
                    isActive = song.isActive(mediaMetadata),
                    isPlaying = isPlaying,
                    onClick = {
                        if (song.id == mediaMetadata?.id) {
                            playerConnection.player.togglePlayPause()
                        } else {
                            onYTItemClick(song, navController, playerConnection)
                        }
                    },
                    onLongClick = {
                        haptics.longPress()
                        openMenu(song)
                    },
                    onMenuClick = { openMenu(song) },
                    modifier = Modifier.animateItem(),
                )
            }
        } else {
            item(key = "youtube_section_grid_$sectionKey", contentType = CONTENT_TYPE_LIST) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = HomeLayoutConfig.shelfHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(HomeLayoutConfig.shelfSpacing),
                ) {
                    items(
                        items = section.items.distinctBy { it.id },
                        key = { "youtube_${it.contentKey}" },
                        contentType = { it.contentType },
                    ) { item ->
                        YouTubeGridItemWrapper(
                            item = item,
                            mediaMetadata = { mediaMetadata },
                            isPlaying = { isPlaying },
                            navController = navController,
                            playerConnection = playerConnection,
                            menuState = menuState,
                            scope = coroutineScope,
                            cardWidth = cardWidth,
                            artistSize = cardWidth * 0.9f,
                        )
                    }
                }
            }
        }
    }
}

/** Título da seção com "Ver tudo"; nas principais músicas, também o botão de baixar só elas. */
@Composable
private fun ArtistSectionHeader(
    section: ArtistSection,
    artistId: String,
    artistName: String,
    onOpenAll: (() -> Unit)?,
) {
    val songs =
        remember(section) {
            if (section.layout == ArtistSectionLayout.LIST) section.items.filterIsInstance<SongItem>().distinctBy { it.id } else emptyList()
        }
    HomeSectionHeader(
        title = section.title,
        modifier = Modifier.padding(top = 8.dp),
        trailingContent =
            if (songs.isEmpty()) {
                null
            } else {
                {
                    DownloadAllButton(
                        jobId = artistTopSongsDownloadJobId(artistId),
                        name = "$artistName · ${section.title}",
                        shownIds = remember(songs) { songs.map { it.id } },
                        loadSeeds = { songs.map { DownloadTrackSeed.of(it) } },
                    )
                }
            },
        onClick = onOpenAll,
    )
}

@Composable
internal fun ArtistOnlineSongRow(
    song: SongItem,
    isSwipeEnabled: Boolean,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val row: @Composable (Modifier) -> Unit = { rowModifier ->
        YumaTrackRow(
            title = song.title,
            subtitle = song.artists.joinToString { it.name },
            thumbnailUrl = song.thumbnail,
            durationMs = (song.duration ?: 0) * 1000L,
            album = song.album?.name,
            isExplicit = song.explicit,
            onClick = onClick,
            onLongClick = onLongClick,
            onMenuClick = onMenuClick,
            isActive = isActive,
            isPlaying = isPlaying,
            modifier = rowModifier,
        )
    }
    if (isSwipeEnabled) {
        SwipeToSongBox(mediaItem = song.toMediaItem(), modifier = modifier) { row(Modifier) }
    } else {
        row(modifier)
    }
}

private fun openArtistItems(
    navController: NavController,
    artistId: String,
    sectionTitle: String,
    endpoint: BrowseEndpoint,
) {
    val safeRoute =
        "artist/${Uri.encode(artistId)}/items?browseId=${Uri.encode(endpoint.browseId)}" +
            if (endpoint.params.isNullOrBlank()) "" else "&params=<masked_len_${endpoint.params?.length}>"
    Timber.tag("ArtistItemsTrace").d(
        "HeaderClick: sectionTitle=\"%s\", browseId=%s, paramsPresent=%b, paramsLength=%d, safeRoute=%s",
        sectionTitle,
        endpoint.browseId,
        !endpoint.params.isNullOrEmpty(),
        endpoint.params?.length ?: 0,
        safeRoute,
    )
    navController.navigate(buildArtistItemsRoute(artistId, endpoint, sectionTitle))
}

fun buildArtistItemsRoute(
    artistId: String,
    endpoint: BrowseEndpoint,
    sectionTitle: String,
): String {
    val encodedArtistId = Uri.encode(artistId)
    val encodedBrowseId = Uri.encode(endpoint.browseId)
    val encodedParams =
        endpoint.params
            ?.takeIf { it.isNotBlank() }
            ?.let { Uri.encode(it) }

    return buildString {
        append("artist/")
        append(encodedArtistId)
        append("/items?browseId=")
        append(encodedBrowseId)
        if (encodedParams != null) {
            append("&params=")
            append(encodedParams)
        }
        if (sectionTitle.isNotBlank()) {
            append("&title=")
            append(Uri.encode(sectionTitle))
        }
    }
}
