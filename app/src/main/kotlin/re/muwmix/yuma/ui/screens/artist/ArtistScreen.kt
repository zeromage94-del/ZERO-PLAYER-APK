/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.constants.CONTENT_TYPE_HEADER
import re.muwmix.yuma.constants.SwipeToSongKey
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.album.AlbumErrorContent
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionDownload
import re.muwmix.yuma.ui.screens.collection.CollectionHeaderWithDownload
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.collection.rememberCollectionDownload
import re.muwmix.yuma.ui.screens.collection.toCollectionTrack
import re.muwmix.yuma.ui.screens.playlist.download.DownloadAllPanel
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.artistSongsDownloadJobId
import re.muwmix.yuma.ui.screens.playlist.download.artistTopSongsDownloadJobId
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun ArtistScreen(
    navController: NavController,
    viewModel: ArtistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val coroutineScope = rememberCoroutineScope()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    val libraryArtist by viewModel.libraryArtist.collectAsStateWithLifecycle()
    val librarySongs by viewModel.librarySongs.collectAsStateWithLifecycle()
    val libraryAlbums by viewModel.libraryAlbums.collectAsStateWithLifecycle()
    val blockState by viewModel.blockState.collectAsStateWithLifecycle()
    val isSwipeEnabled by rememberPreference(SwipeToSongKey, defaultValue = false)
    var isLibraryChosen by rememberSaveable { mutableStateOf(false) }

    val isPageMissing = viewModel.artistPage == null
    val uiState =
        rememberArtistUiState(
            loadedArtistPage = viewModel.artistPage,
            libraryArtist = libraryArtist,
            loadedLibrarySongs = librarySongs,
            loadedLibraryAlbums = libraryAlbums,
            blockState = blockState,
            showsLibrary =
                showsArtistLibrary(
                    isLocal = libraryArtist?.artist?.isLocal == true,
                    hasSongs = librarySongs.isNotEmpty(),
                    isChosen = isLibraryChosen,
                    isPageFailed = isPageMissing && viewModel.loadFailed,
                ),
        )
    val actions = rememberArtistActions(uiState, playerConnection)
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    ArtistEffects(viewModel, snackbarHostState)
    LaunchedEffect(Unit) { PlaylistDownloadCoordinator.ensureLoaded(context) }

    val fallbackCover = remember(viewModel.artistId) { containerTransformCover("artist-${viewModel.artistId}") }
    val photo =
        uiState.artistPage?.artist?.thumbnail
            ?: libraryArtist?.artist?.thumbnailUrl
            ?: fallbackCover
            // Artista de arquivos do aparelho não tem foto: entra a capa de um disco dele.
            ?: (libraryAlbums.firstNotNullOfOrNull { it.album.thumbnailUrl } ?: librarySongs.firstNotNullOfOrNull { it.song.thumbnailUrl })
                .takeIf { uiState.isLocal }
    val hasContent = !isPageMissing || uiState.showsLibrary
    val isFailed = !hasContent && viewModel.loadFailed
    val aboutText = uiState.artistPage?.description?.takeIf { it.isNotBlank() }
    val shelfCardWidth = artistShelfCardWidth()
    val downloadFailed = stringResource(R.string.download_all_failed)

    fun openMenu() {
        menuState.show {
            ArtistPageMenu(
                uiState = uiState,
                onRadio = actions.onRadio,
                onAbout =
                    aboutText?.let {
                        { coroutineScope.launch { listState.animateScrollToItem(listState.layoutInfo.totalItemsCount - 1) } }
                    },
                onAction = viewModel::onAction,
                onDismiss = menuState::dismiss,
            )
        }
    }

    ZeroCollectionScreen(
        title = uiState.name.orEmpty(),
        cover = null,
        listState = listState,
        isHeaderShown = !isFailed,
        collapseDistance = artistPhotoHeight() - AppBarHeight,
        hasScrollbar = false,
        topBar = { scrollProgress ->
            val buttonModifier = if (isFailed) Modifier else Modifier.photoButton(scrollProgress)
            ZeroCollectionTopBar(
                title = uiState.name.orEmpty(),
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
                buttonModifier = buttonModifier,
                actions = {
                    if (hasContent) {
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, ::openMenu, buttonModifier)
                    }
                },
            )
        },
        overlay = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                    .align(Alignment.BottomCenter),
            )
        },
    ) {
        if (isFailed) {
            item(key = ARTIST_KEY_ERROR) {
                AlbumErrorContent(isNotFound = false, topPadding = 16.dp, onRetry = viewModel::fetchArtistsFromYTM)
            }
            return@ZeroCollectionScreen
        }
        if (!hasContent) {
            item(key = ARTIST_KEY_LOADING) { ArtistSkeleton(name = uiState.name, photoUrl = photo) }
            return@ZeroCollectionScreen
        }

        item(key = ARTIST_KEY_HEADER, contentType = CONTENT_TYPE_HEADER) {
            ArtistHeaderWithDownload(
                artistId = viewModel.artistId,
                uiState = uiState,
                photoUrl = photo,
                actions = actions,
                onDownload = {
                    downloadLauncher.open(
                        scope = coroutineScope,
                        jobId = artistSongsDownloadJobId(viewModel.artistId),
                        name = uiState.name.orEmpty(),
                        loadSeeds = {
                            if (uiState.showsLibrary) {
                                uiState.librarySongs.map { DownloadTrackSeed.of(it) }
                            } else {
                                viewModel.allSongs().map { DownloadTrackSeed.of(it) }
                            }
                        },
                        onLoadFailed = { Toast.makeText(context, downloadFailed, Toast.LENGTH_SHORT).show() },
                    )
                },
                onShowLibraryChange = { showsLibrary ->
                    isLibraryChosen = showsLibrary
                    if (!showsLibrary && isPageMissing) viewModel.fetchArtistsFromYTM()
                },
            )
        }

        if (uiState.showsLibrary) {
            artistLibrarySections(
                artistId = viewModel.artistId,
                uiState = uiState,
                cardWidth = shelfCardWidth,
                navController = navController,
                playerConnection = playerConnection,
                mediaMetadata = mediaMetadata,
                isPlaying = isPlaying,
                menuState = menuState,
                haptics = haptics,
                coroutineScope = coroutineScope,
            )
        } else {
            artistOnlineSections(
                artistId = viewModel.artistId,
                uiState = uiState,
                cardWidth = shelfCardWidth,
                isSwipeEnabled = isSwipeEnabled,
                navController = navController,
                playerConnection = playerConnection,
                mediaMetadata = mediaMetadata,
                isPlaying = isPlaying,
                menuState = menuState,
                haptics = haptics,
                coroutineScope = coroutineScope,
            )
        }

        // Sempre o último item: "Sobre", no menu, rola até o fim da lista.
        if (aboutText != null) {
            item(key = ARTIST_KEY_ABOUT, contentType = ARTIST_KEY_ABOUT) {
                ArtistAboutSection(description = aboutText, artistName = uiState.name)
            }
        }
    }

    PlaylistDownloadLauncherDialogs(downloadLauncher)
}

/** O cabeçalho e os dois pedidos de download que esta página abre: todas as músicas e só as principais. */
@Composable
private fun ArtistHeaderWithDownload(
    artistId: String,
    uiState: ArtistUiState,
    photoUrl: String?,
    actions: ArtistActions,
    onDownload: () -> Unit,
    onShowLibraryChange: (Boolean) -> Unit,
) {
    val shownSongs = if (uiState.showsLibrary) uiState.librarySongs.map { it.id } else uiState.topSongs.map { it.id }
    val tracks =
        remember(uiState.showsLibrary, uiState.librarySongs, uiState.topSongs) {
            if (uiState.showsLibrary) {
                uiState.librarySongs.map { it.toCollectionTrack() }
            } else {
                uiState.topSongs.map { it.toCollectionTrack() }
            }
        }
    Column {
        CollectionHeaderWithDownload(
            jobId = artistSongsDownloadJobId(artistId),
            tracks = tracks,
            downloadOf = { queue, files ->
                val shown = rememberCollectionDownload(shownSongs, queue, files)
                if (shown is CollectionDownload.Done && !uiState.showsAllSongs) CollectionDownload.Available else shown
            },
            onResume = null,
        ) { download, quality ->
            ArtistHeader(
                uiState = uiState,
                photoUrl = photoUrl,
                actions = actions,
                quality = quality.takeIf { uiState.showsAllSongs },
                download = download.takeIf { shownSongs.isNotEmpty() },
                onDownload = onDownload,
                onShowLibraryChange = onShowLibraryChange,
            )
        }
        DownloadAllPanel(artistTopSongsDownloadJobId(artistId))
    }
}
