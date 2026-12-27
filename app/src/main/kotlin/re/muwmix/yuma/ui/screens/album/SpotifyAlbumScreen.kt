/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package re.muwmix.yuma.ui.screens.album

import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.coerceAtLeast
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SwipeToSongKey
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.spotify.SpotifyAlbumUiState
import re.muwmix.yuma.spotify.SpotifyAlbumViewModel
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.SpotifyPageTargets
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.spotifyAwareQueue
import re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations
import re.muwmix.yuma.spotify.toPlaceholderId
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.SwipeToSongBox
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.SpotifyAlbumMenu
import re.muwmix.yuma.ui.menu.SpotifyTrackMenu
import re.muwmix.yuma.ui.menu.enqueueSpotifyTrack
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionSearch
import re.muwmix.yuma.ui.screens.collection.CollectionSkeleton
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.playlist.download.pendingYoutubeIds
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.ui.screens.playlist.download.spotifyAlbumDownloadJobId
import re.muwmix.yuma.ui.screens.playlist.isResolvedAs
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.isTrackLiked
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun SpotifyAlbumScreen(
    navController: NavController,
    viewModel: SpotifyAlbumViewModel = hiltViewModel(),
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val database = playerConnection.service.database
    val syncUtils = playerConnection.service.syncUtils
    val likedKeys by remember(database) {
        database.likedSpotifyTrackKeys().map { it.toSet() }
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val swipeEnabled by rememberPreference(SwipeToSongKey, defaultValue = false)
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val downloadUtil = re.muwmix.yuma.ui.main.LocalDownloadUtil.current
    val albumDownloadLauncher = re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher()
    re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs(albumDownloadLauncher)
    val lazyListState = rememberLazyListState()
    val successState = uiState as? SpotifyAlbumUiState.Success
    val albumJobId: String? =
        successState?.album?.id?.takeIf(String::isNotBlank)?.let {
            re.muwmix.yuma.ui.screens.playlist.download.spotifyAlbumDownloadJobId(it)
        }
    val albumDownloadJob by remember(albumJobId) {
        if (albumJobId == null) kotlinx.coroutines.flow.flowOf(null)
        else re.muwmix.yuma.download.PlaylistDownloadCoordinator.jobs.map { it[albumJobId] }
    }.collectAsStateWithLifecycle(initialValue = null)
    var isSearching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    fun closeSearch() {
        isSearching = false
        query = TextFieldValue()
    }
    val albumTracks = successState?.tracks.orEmpty()
    val visibleTracks =
        remember(albumTracks, query.text) {
            val searchQuery = query.text.trim()
            if (searchQuery.isEmpty()) {
                albumTracks
            } else {
                albumTracks.filter { track ->
                    track.name.contains(searchQuery, ignoreCase = true) ||
                        track.artists.any { it.name.contains(searchQuery, ignoreCase = true) }
                }
            }
        }

    // Mesmo selo de download dos álbuns do YouTube Music: baixado, em andamento ou nada.
    val ytCompletedIds by downloadUtil.completedDownloadIds.collectAsStateWithLifecycle()
    val dbDownloadedIds by remember(database) {
        database.downloadedSongs().map { list -> list.mapTo(hashSetOf()) { it.song.id } }
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val headerDownloadState =
        remember(albumTracks, ytCompletedIds, dbDownloadedIds, albumDownloadJob) {
            spotifyTracksDownloadState(albumTracks, ytCompletedIds + dbDownloadedIds, downloadActive = albumDownloadJob != null)
        }

    // Mesma fila das playlists do Spotify: cada faixa é resolvida na hora de tocar, sem esperar a primeira.
    fun playTracks(tracks: List<SpotifyTrack>, startIndex: Int = 0, shuffled: Boolean = false) {
        val album = successState?.album ?: return
        val queueTracks = if (shuffled) tracks.shuffled() else tracks
        if (queueTracks.isEmpty()) return
        val startId = queueTracks[startIndex.coerceIn(queueTracks.indices)].toPlaceholderId() ?: return
        val items = queueTracks.mapNotNull { it.toPlaceholderMetadata() }
        val queueStart = items.indexOfFirst { it.id == startId }.takeIf { it >= 0 } ?: return
        val requestToken = playerConnection.beginPlayQueueRequest()
        playerConnection.playQueueIfCurrent(
            spotifyAwareQueue(title = album.name, items = items, startIndex = queueStart),
            generation = requestToken,
        )
    }

    fun openArtist(artist: re.muwmix.yuma.spotify.models.SpotifySimpleArtist) {
        coroutineScope.launch {
            val ytId =
                SpotifyPageTargets.artistId(
                    songId = "",
                    artistId = artist.id.orEmpty(),
                    artistName = artist.name,
                    database = database,
                )
            if (ytId != null) {
                navController.navigate("artist/$ytId")
            } else {
                Toast.makeText(context, R.string.page_not_found_on_youtube, Toast.LENGTH_SHORT).show()
            }
        }
    }

    ZeroCollectionScreen(
        title = successState?.album?.name ?: stringResource(R.string.library_entry_album),
        cover = successState?.album?.let(SpotifyMapper::getAlbumThumbnail) ?: containerTransformCover("album-${viewModel.albumId}"),
        listState = lazyListState,
        isHeaderShown = !isSearching && uiState !is SpotifyAlbumUiState.Error,
        itemsBeforeTracks = if (isSearching) 0 else 1,
        isRefreshing = isRefreshing,
        onRefresh = viewModel::loadAlbum,
        topBar = { scrollProgress ->
            val album = successState?.album
            ZeroCollectionTopBar(
                title = album?.name.orEmpty(),
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
                search =
                    if (isSearching) {
                        CollectionSearch(query.text, onQueryChange = { query = TextFieldValue(it) }, onClose = ::closeSearch)
                    } else {
                        null
                    },
                actions = {
                    if (album != null) {
                        CollectionBarButton(R.drawable.ic_search, R.string.search, onClick = { isSearching = true })
                        CollectionBarButton(
                            iconRes = R.drawable.more_vert,
                            labelRes = R.string.more_options,
                            onClick = {
                                menuState.show {
                                    SpotifyAlbumMenu(
                                        album = album,
                                        navController = navController,
                                        onOpen = null,
                                        onDismiss = menuState::dismiss,
                                    )
                                }
                            },
                        )
                    }
                },
            )
        },
    ) {
        when (val state = uiState) {
            SpotifyAlbumUiState.Loading -> item(key = "loading") { CollectionSkeleton() }

            is SpotifyAlbumUiState.Error ->
                item(key = "error") {
                    ZeroStatePanel(
                        title = stringResource(state.messageResId),
                        iconRes = R.drawable.error,
                        message = stringResource(R.string.state_error_hint),
                        kind = ZeroStateKind.Error,
                        action = ZeroStateAction(stringResource(R.string.retry), onClick = viewModel::loadAlbum),
                    )
                }

            is SpotifyAlbumUiState.Success -> {
                if (!isSearching) {
                    item(key = "album_header") {
                        SpotifyAlbumHeader(
                            album = state.album,
                            tracks = state.tracks,
                            downloadState = headerDownloadState,
                            jobId = re.muwmix.yuma.ui.screens.playlist.download.spotifyAlbumDownloadJobId(state.album.id),
                            onPlay = { playTracks(state.tracks, startIndex = 0, shuffled = false) },
                            onShuffle = { playTracks(state.tracks, startIndex = 0, shuffled = true) },
                            onDownload = {
                                albumDownloadLauncher.open(
                                    scope = coroutineScope,
                                    jobId = re.muwmix.yuma.ui.screens.playlist.download.spotifyAlbumDownloadJobId(state.album.id),
                                    name = state.album.name,
                                    loadSeeds = { state.tracks.map(re.muwmix.yuma.download.DownloadTrackSeed::of) },
                                )
                            },
                            onResumeDownload = { format ->
                                re.muwmix.yuma.download.PlaylistDownloadCoordinator.startSeeds(
                                    context = context,
                                    database = database,
                                    playlistId = re.muwmix.yuma.ui.screens.playlist.download.spotifyAlbumDownloadJobId(state.album.id),
                                    seeds = state.tracks.map(re.muwmix.yuma.download.DownloadTrackSeed::of),
                                    alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                                    format = format,
                                    pendingYoutubeIds = downloadUtil.pendingYoutubeIds(),
                                    playlistTitle = state.album.name,
                                )
                            },
                            onArtistClick = ::openArtist,
                        )
                    }
                }
                itemsIndexed(
                    items = visibleTracks,
                    key = { index, track -> "spotify_album_track_${track.id}_$index" },
                    contentType = { _, _ -> "spotify_album_track" },
                ) { visibleIndex, track ->
                    // Na busca, tocar segue a ordem do álbum a partir da faixa escolhida.
                    val index = if (isSearching) state.tracks.indexOf(track).coerceAtLeast(0) else visibleIndex
                    val isActive = remember(track, mediaMetadata) { track.isResolvedAs(mediaMetadata) }
                    val isLiked = remember(track, likedKeys) { likedKeys.isTrackLiked(track) }
                    val openTrackMenu = {
                        haptics.longPress()
                        menuState.show {
                            SpotifyTrackMenu(
                                track = track,
                                navController = navController,
                                onPlay = {
                                    playTracks(state.tracks, startIndex = index, shuffled = false)
                                },
                                onDismiss = menuState::dismiss,
                            )
                        }
                    }
                    @Composable
                    fun trackItem() {
                        YumaTrackRow(
                            title = track.name,
                            subtitle = track.artists.joinToString { it.name },
                            thumbnailUrl = SpotifyMapper.getTrackThumbnailMedium(track),
                            durationMs = track.durationMs.toLong(),
                            isExplicit = track.explicit,
                            onClick = {
                                if (isActive) {
                                    playerConnection.player.togglePlayPause()
                                } else {
                                    playTracks(state.tracks, startIndex = index, shuffled = false)
                                }
                            },
                            onLongClick = openTrackMenu,
                            onMenuClick = openTrackMenu,
                            isLiked = isLiked,
                            onToggleLike = {
                                coroutineScope.launch(Dispatchers.IO) {
                                    SpotifyLibraryMutations.toggleTrackLike(track, database, syncUtils)
                                }
                            },
                            albumIndex = track.trackNumber ?: (index + 1),
                            isActive = isActive,
                            isPlaying = isPlaying,
                            showSongIconPlaceholder = true,
                        )
                    }
                    if (swipeEnabled) {
                        SwipeToSongBox(
                            onPlayNext = {
                                enqueueSpotifyTrack(coroutineScope, track, database, playerConnection, playNext = true)
                            },
                            onAddToQueue = {
                                enqueueSpotifyTrack(coroutineScope, track, database, playerConnection, playNext = false)
                            },
                        ) {
                            trackItem()
                        }
                    } else {
                        trackItem()
                    }
                }
            }
        }
    }
}

/**
 * Selo de download de uma lista de faixas do Spotify: conta como baixada a faixa com qualquer um dos IDs
 * pelos quais ela pode estar offline (placeholder `spotify:<id>`, o ID cru ou o par do YouTube já achado).
 */
internal fun spotifyTracksDownloadState(
    tracks: List<SpotifyTrack>,
    offlineIds: Set<String>,
    downloadActive: Boolean,
): re.muwmix.yuma.ui.utils.HeaderDownloadState {
    if (tracks.isEmpty()) return re.muwmix.yuma.ui.utils.HeaderDownloadState.None
    val downloaded =
        tracks.count { track ->
            val placeholder = track.toPlaceholderId() ?: return@count track.id in offlineIds
            placeholder in offlineIds ||
                track.id in offlineIds ||
                re.muwmix.yuma.spotify.SpotifyPlaceholders.streamIdFor(placeholder) in offlineIds
        }
    return when {
        downloaded == tracks.size -> re.muwmix.yuma.ui.utils.HeaderDownloadState.Completed
        downloaded > 0 || downloadActive ->
            re.muwmix.yuma.ui.utils.HeaderDownloadState.Partial(downloaded.toFloat() / tracks.size)
        else -> re.muwmix.yuma.ui.utils.HeaderDownloadState.None
    }
}
