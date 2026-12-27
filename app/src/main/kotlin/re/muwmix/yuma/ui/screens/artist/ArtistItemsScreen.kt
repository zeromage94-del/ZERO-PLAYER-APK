/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.CONTENT_TYPE_HEADER
import re.muwmix.yuma.constants.SwipeToSongKey
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.PlaylistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.YTItem
import re.muwmix.yuma.innertube.pages.ArtistItemsPageLayout
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.YouTubeGridItem
import re.muwmix.yuma.ui.component.shimmer.GridItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ListItemPlaceHolder
import re.muwmix.yuma.ui.component.shimmer.ShimmerHost
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.navigation.containerTransformSource
import re.muwmix.yuma.ui.screens.album.AlbumErrorContent
import re.muwmix.yuma.ui.screens.collection.CollectionDownload
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.CollectionSkeleton
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.mosaicCovers
import re.muwmix.yuma.ui.screens.collection.rememberCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.artistSongsDownloadJobId
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.joinByBullet
import re.muwmix.yuma.utils.rememberPreference

/** "Ver tudo" de uma seção do YouTube Music: lista com cabeçalho quando são músicas, grade no resto. */
@Composable
fun ArtistItemsScreen(
    navController: NavController,
    viewModel: ArtistItemsViewModel = hiltViewModel(),
) {
    val title by viewModel.title.collectAsStateWithLifecycle()
    val itemsPage by viewModel.itemsPage.collectAsStateWithLifecycle()
    val itemsLayout by viewModel.itemsLayout.collectAsStateWithLifecycle()
    val loadFailed by viewModel.loadFailed.collectAsStateWithLifecycle()

    val page = itemsPage
    val items = remember(page) { page?.items.orEmpty().distinctBy { it.id } }
    val songs = remember(items) { items.filterIsInstance<SongItem>() }
    when {
        page != null && itemsLayout != ArtistItemsPageLayout.LIST || page != null && songs.size != items.size ->
            ArtistItemsGrid(title, items, hasMore = page.continuation != null, viewModel::loadMore, navController)

        page != null ->
            ArtistItemsSongs(title, songs, hasMore = page.continuation != null, viewModel, navController)

        else ->
            ArtistItemsPending(title, isFailed = loadFailed, viewModel::retry, navController)
    }
}

/** Carregando, ou o erro com "Tentar de novo". */
@Composable
private fun ArtistItemsPending(
    title: String,
    isFailed: Boolean,
    onRetry: () -> Unit,
    navController: NavController,
) {
    ZeroCollectionScreen(
        title = title,
        cover = null,
        listState = rememberLazyListState(),
        isHeaderShown = !isFailed,
        hasScrollbar = false,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = title,
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
            )
        },
    ) {
        item(key = "pending") {
            if (isFailed) {
                AlbumErrorContent(isNotFound = false, topPadding = 16.dp, onRetry = onRetry)
            } else {
                CollectionSkeleton()
            }
        }
    }
}

@Composable
private fun ArtistItemsSongs(
    title: String,
    songs: List<SongItem>,
    hasMore: Boolean,
    viewModel: ArtistItemsViewModel,
    navController: NavController,
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val coroutineScope = rememberCoroutineScope()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val isSwipeEnabled by rememberPreference(SwipeToSongKey, defaultValue = false)
    val lazyListState = rememberLazyListState()
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    LaunchedEffect(Unit) { PlaylistDownloadCoordinator.ensureLoaded(context) }
    LoadMoreEffect(songs.size, viewModel::loadMore) { lazyListState.layoutInfo.visibleItemsInfo.any { it.key == LOADING_KEY } }

    fun play(ordered: List<SongItem>, startIndex: Int = 0) =
        playerConnection.playQueue(ListQueue(title = title, items = ordered.map { it.toMediaItem() }, startIndex = startIndex))

    ZeroCollectionScreen(
        title = title,
        cover = songs.firstOrNull()?.thumbnail,
        listState = lazyListState,
        isHeaderShown = true,
        itemsBeforeTracks = 1,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = title,
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
            )
        },
    ) {
        item(key = "header", contentType = CONTENT_TYPE_HEADER) {
            ArtistItemsHeader(
                title = title,
                songs = songs,
                hasMore = hasMore,
                jobId = artistSongsDownloadJobId(viewModel.artistId),
                onPlay = { play(songs) },
                onShuffle = { play(songs.shuffled()) },
                onDownload = {
                    downloadLauncher.open(
                        scope = coroutineScope,
                        jobId = artistSongsDownloadJobId(viewModel.artistId),
                        name = title,
                        loadSeeds = { viewModel.allSongs().map { DownloadTrackSeed.of(it) } },
                    )
                },
            )
        }
        itemsIndexed(
            items = songs,
            key = { _, song -> "artist_items_${song.contentKey}" },
            contentType = { _, song -> song.contentType },
        ) { index, song ->
            val openMenu = { showYTItemMenu(menuState, song, navController, coroutineScope) }
            ArtistOnlineSongRow(
                song = song,
                isSwipeEnabled = isSwipeEnabled,
                isActive = song.isActive(mediaMetadata),
                isPlaying = isPlaying,
                onClick = {
                    if (song.id == mediaMetadata?.id) playerConnection.player.togglePlayPause() else play(songs, index)
                },
                onLongClick = {
                    haptics.longPress()
                    openMenu()
                },
                onMenuClick = openMenu,
            )
        }
        if (hasMore) {
            item(key = LOADING_KEY) {
                ShimmerHost { repeat(3) { ListItemPlaceHolder() } }
            }
        }
    }

    PlaylistDownloadLauncherDialogs(downloadLauncher)
}

@Composable
private fun ArtistItemsHeader(
    title: String,
    songs: List<SongItem>,
    hasMore: Boolean,
    jobId: String,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onDownload: () -> Unit,
) {
    val songIds = remember(songs) { songs.map { it.id } }
    val tracks = remember(songs) { songs.map { it.toCollectionTrack() } }
    CollectionHeaderWithDownload(
        jobId = jobId,
        tracks = tracks,
        downloadOf = { queue, files ->
            val shown = rememberCollectionDownload(songIds, queue, files)
            if (shown is CollectionDownload.Done && hasMore) CollectionDownload.Available else shown
        },
        onResume = null,
    ) { download, quality ->
        val count = pluralStringResource(R.plurals.n_song, songs.size, songs.size)
        ZeroCollectionHeader(
            title = title,
            // Com páginas por carregar, a conta e a soma seriam menores que as de verdade.
            metadata = if (hasMore) "" else joinByBullet(count, collectionDuration(songs.sumOf { it.duration ?: 0 })),
            covers = remember(songs) { mosaicCovers(songs.map { it.thumbnail }) },
            iconRes = R.drawable.artist,
            quality = quality.takeIf { !hasMore },
            onPlay = onPlay.takeIf { songs.isNotEmpty() },
            onShuffle = onShuffle.takeIf { songs.isNotEmpty() },
            download = download.takeIf { songs.isNotEmpty() },
            onDownload = onDownload,
        )
    }
}

@Composable
private fun ArtistItemsGrid(
    title: String,
    items: List<YTItem>,
    hasMore: Boolean,
    onLoadMore: () -> Unit,
    navController: NavController,
) {
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val coroutineScope = rememberCoroutineScope()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val lazyGridState = rememberLazyGridState()
    LoadMoreEffect(items.size, onLoadMore) { lazyGridState.layoutInfo.visibleItemsInfo.any { it.key == LOADING_KEY } }

    ArtistGrid(title = title, detail = null, state = lazyGridState, navController = navController) {
        items(
            items = items,
            key = { "artist_items_${it.contentKey}" },
            contentType = { it.contentType },
        ) { item ->
            YouTubeGridItem(
                item = item,
                isActive = item.isActive(mediaMetadata),
                isPlaying = isPlaying,
                fillMaxWidth = true,
                coroutineScope = coroutineScope,
                modifier =
                    Modifier
                        .containerTransformSource(
                            key =
                                when (item) {
                                    is AlbumItem -> "album-${item.id}"
                                    is ArtistItem -> "artist-${item.id}"
                                    is PlaylistItem -> "playlist-${item.id}"
                                    else -> null
                                },
                            coverUrl = item.thumbnail,
                        ).yumaClickable(
                            pressedScale = 0.96f,
                            onLongClick = {
                                haptics.longPress()
                                showYTItemMenu(menuState, item, navController, coroutineScope)
                            },
                            onClick = { onYTItemClick(item, navController, playerConnection) },
                        ).animateItem(),
            )
        }

        if (hasMore) {
            item(key = LOADING_KEY) {
                ShimmerHost(Modifier.animateItem()) { GridItemPlaceHolder(fillMaxWidth = true) }
            }
        }
    }
}

/** Pede a próxima página quando o marcador de carregando aparece, e de novo se ele continuar à vista depois dela. */
@Composable
private fun LoadMoreEffect(
    itemCount: Int,
    onLoadMore: () -> Unit,
    isMarkerVisible: () -> Boolean,
) {
    LaunchedEffect(itemCount) {
        snapshotFlow(isMarkerVisible).collect { isVisible -> if (isVisible) onLoadMore() }
    }
}

private const val LOADING_KEY = "loading"
