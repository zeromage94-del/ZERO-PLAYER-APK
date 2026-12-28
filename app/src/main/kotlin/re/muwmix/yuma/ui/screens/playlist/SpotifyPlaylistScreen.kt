/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.PlaylistDownloadFormatKey
import re.muwmix.yuma.download.KeptPlaylist
import re.muwmix.yuma.download.KeptPlaylists
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadPhase
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.shortBadgeLabel
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playlistcopy.PlaylistCopySource
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.SpotifyPlaylistViewModel
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.spotifyAwareQueue
import re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations
import re.muwmix.yuma.spotify.toPlaceholderId
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.ZeroStateAction
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.CollectionMenuAction
import re.muwmix.yuma.ui.menu.PlaylistCopyDialog
import re.muwmix.yuma.ui.menu.SpotifyPlaylistMenu
import re.muwmix.yuma.ui.menu.SpotifyTrackMenu
import re.muwmix.yuma.ui.navigation.containerTransformCover
import re.muwmix.yuma.ui.screens.collection.CollectionBarButton
import re.muwmix.yuma.ui.screens.collection.CollectionSearch
import re.muwmix.yuma.ui.screens.collection.CollectionSkeleton
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.playlist.download.DownloadFormatSheet
import re.muwmix.yuma.ui.screens.playlist.download.DownloadFormatTarget
import re.muwmix.yuma.ui.screens.playlist.download.pendingYoutubeIds
import re.muwmix.yuma.ui.screens.playlist.spotify.PlaylistTrackSkeletonRow
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistHeader
import re.muwmix.yuma.ui.screens.playlist.spotify.spotifyPlaylistTrackRows
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.utils.resize
import re.muwmix.yuma.utils.rememberCanDownloadFlac
import re.muwmix.yuma.utils.rememberPreference

@Composable
fun SpotifyPlaylistScreen(
    navController: NavController,
    viewModel: SpotifyPlaylistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val playerConnection = LocalPlayerConnection.current
    val database = playerConnection?.service?.database
    val syncUtils = playerConnection?.service?.syncUtils
    val likedKeys by remember(database) {
        database?.likedSpotifyTrackKeys()?.map { it.toSet() } ?: kotlinx.coroutines.flow.flowOf(emptySet())
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val scope = rememberCoroutineScope()
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val isPlaying by playerConnection?.isPlaying?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(false) }
    val mediaMetadata by playerConnection?.mediaMetadata?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf<MediaMetadata?>(null) }
    val playlist = state.playlist
    val tracks = state.tracks
    val lazyListState = rememberLazyListState()
    val downloadUtil = LocalDownloadUtil.current
    val canDownloadFlac = re.muwmix.yuma.utils.rememberCanDownloadFlac()
    val (savedFormatName, setSavedFormatName) = rememberPreference(
        PlaylistDownloadFormatKey,
        defaultValue = if (canDownloadFlac) PlaylistDownloadFormat.FLAC.name else PlaylistDownloadFormat.YOUTUBE.name,
    )
    val savedFormat = remember(savedFormatName, canDownloadFlac) {
        re.muwmix.yuma.download.PlaylistDownloadFormatOptions.fromSavedName(savedFormatName, canDownloadFlac)
    }
    var showDownloadFormatDialog by rememberSaveable { mutableStateOf(false) }

    // Restaura jobs salvos em disco ao reabrir o app para o painel continuar acompanhando o WorkManager.
    LaunchedEffect(Unit) {
        PlaylistDownloadCoordinator.ensureLoaded(context)
    }

    // O pedido vive no coordenador (fora da tela): sair da playlist não cancela mais a identificação.
    val playlistIdKey = playlist?.id
    val downloadJob by remember(playlistIdKey) {
        if (playlistIdKey == null) kotlinx.coroutines.flow.flowOf(null)
        else PlaylistDownloadCoordinator.jobs.map { it[playlistIdKey] }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    val downloadProgress: String? =
        downloadJob?.takeIf { it.phase == PlaylistDownloadPhase.IDENTIFYING }
            ?.let { "${it.processed}/${it.total}" }

    // Depois de tudo na fila, só o painel sabe se ainda baixa ou se já terminou.
    var panelStatus by remember(playlistIdKey, downloadJob?.startedAtMs) {
        mutableStateOf<re.muwmix.yuma.download.PlaylistOfflineStatus?>(null)
    }
    val offlineStatus = remember(downloadJob?.phase, panelStatus) {
        when (downloadJob?.phase) {
            PlaylistDownloadPhase.IDENTIFYING -> re.muwmix.yuma.download.PlaylistOfflineStatus.PROCESSING
            PlaylistDownloadPhase.QUEUED -> panelStatus ?: re.muwmix.yuma.download.PlaylistOfflineStatus.DOWNLOADING
            PlaylistDownloadPhase.CANCELLED -> re.muwmix.yuma.download.PlaylistOfflineStatus.CANCELLED
            PlaylistDownloadPhase.FAILED -> re.muwmix.yuma.download.PlaylistOfflineStatus.FAILED
            null -> re.muwmix.yuma.download.PlaylistOfflineStatus.NOT_DOWNLOADED
        }
    }

    LaunchedEffect(downloadJob?.phase, downloadJob?.startedAtMs) {
        val job = downloadJob ?: return@LaunchedEffect
        if (job.phase != PlaylistDownloadPhase.QUEUED || !PlaylistDownloadCoordinator.claimAnnouncement(job)) return@LaunchedEffect
        val queued = job.trackedIds.size - job.alreadyQueued
        if (queued == 0 && job.notFound == 0) return@LaunchedEffect
        val message = buildString {
            append(
                if (job.notFound == 0) {
                    resources.getString(R.string.download_playlist_queued, queued)
                } else {
                    resources.getString(R.string.download_playlist_queued_partial, queued, job.notFound)
                },
            )
            if (job.alreadyDownloaded > 0) {
                append(" ")
                append(resources.getString(R.string.download_playlist_already, job.alreadyDownloaded))
            }
        }
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
    }
    val downloadPlaylist: () -> Unit = {
        if (database != null && playlist != null && tracks.isNotEmpty() && downloadProgress == null) {
            showDownloadFormatDialog = true
        }
    }
    val ytCompletedIds by downloadUtil.completedDownloadIds.collectAsStateWithLifecycle()
    val dbDownloadedIds by remember(database) {
        database?.downloadedSongs()?.map { list -> list.mapTo(hashSetOf()) { it.song.id } }
            ?: kotlinx.coroutines.flow.flowOf(emptySet<String>())
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val offlineDelta =
        remember(tracks, ytCompletedIds, dbDownloadedIds, offlineStatus) {
            val activeDownload =
                offlineStatus == re.muwmix.yuma.download.PlaylistOfflineStatus.DOWNLOADING ||
                    offlineStatus == re.muwmix.yuma.download.PlaylistOfflineStatus.PROCESSING ||
                    offlineStatus == re.muwmix.yuma.download.PlaylistOfflineStatus.QUEUED
            if (activeDownload || tracks.isEmpty()) {
                null
            } else {
                val allOfflineIds = ytCompletedIds + dbDownloadedIds
                val aliasGroups =
                    tracks.map { track ->
                        val placeholder = "spotify:${track.id}"
                        listOf(
                            placeholder,
                            track.id,
                            re.muwmix.yuma.spotify.SpotifyPlaceholders.streamIdFor(placeholder),
                        )
                    }
                re.muwmix.yuma.download.PlaylistDeltaCalculator.computeWithAliases(
                    trackIdGroups = aliasGroups,
                    downloadedIds = allOfflineIds,
                )
            }
        }
    val newTracksToSyncCount = offlineDelta?.takeIf { it.hasNewTracksToSync }?.missingCount ?: 0

    // Manter baixada: o que falta agora passa pela escolha de formato; depois só entra o que for novo na playlist.
    val keptPlaylists by KeptPlaylists.playlists.collectAsStateWithLifecycle()
    val keptPlaylist = playlistIdKey?.let { keptPlaylists[it] }
    var keepAfterChoice by rememberSaveable { mutableStateOf(false) }
    val keepPlaylist: (PlaylistDownloadFormat) -> Unit = { format ->
        playlist?.let { current ->
            val kept = KeptPlaylist(current.id, current.name, format, tracks.mapTo(LinkedHashSet()) { it.id })
            scope.launch { KeptPlaylists.keep(context, kept) }
        }
    }
    LaunchedEffect(Unit) { KeptPlaylists.load(context) }
    LaunchedEffect(keptPlaylist, tracks) {
        if (keptPlaylist != null && KeptPlaylists.newTracks(tracks, keptPlaylist.known).isNotEmpty()) KeptPlaylists.updateNow(context)
    }
    val thumbnailUrl =
        remember(playlist) {
            playlist?.let { SpotifyMapper.getPlaylistThumbnail(it)?.resize(544, 544) }
        }

    var isSearching by rememberSaveable { mutableStateOf(false) }
    var showCopyDialog by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }

    val filteredTracks =
        remember(tracks, query.text) {
            val searchQuery = query.text.trim()
            if (searchQuery.isEmpty()) {
                tracks
            } else {
                tracks.filter { track ->
                    track.name.contains(searchQuery, ignoreCase = true) ||
                        track.artists.any { artist -> artist.name.contains(searchQuery, ignoreCase = true) } ||
                        track.album?.name?.contains(searchQuery, ignoreCase = true) == true
                }
            }
        }

    fun closeSearch() {
        isSearching = false
        query = TextFieldValue()
    }

    fun playPlaylist(
        startIndex: Int = 0,
        shuffled: Boolean = false,
    ) {
        val currentPlaylist = playlist ?: return
        val queueTracks = if (shuffled) tracks.shuffled() else tracks
        if (queueTracks.isEmpty()) return
        val startId = queueTracks[startIndex.coerceIn(queueTracks.indices)].toPlaceholderId() ?: return
        val items = queueTracks.mapNotNull { it.toPlaceholderMetadata() }
        val queueStart = items.indexOfFirst { it.id == startId }.takeIf { it >= 0 } ?: return

        val requestToken = playerConnection?.beginPlayQueueRequest() ?: return
        playerConnection.playQueueIfCurrent(
            spotifyAwareQueue(
                title = currentPlaylist.name,
                items = items,
                startIndex = queueStart,
            ),
            generation = requestToken,
        )
    }

    fun openMenu(current: SpotifyPlaylist) {
        menuState.show {
            val kept = keptPlaylists[current.id]
            SpotifyPlaylistMenu(
                playlist = current,
                navController = navController,
                onOpen = null,
                onDismiss = menuState::dismiss,
                extraActions =
                    buildList {
                        if (tracks.isNotEmpty() && database != null) {
                            add(
                                CollectionMenuAction(
                                    label = stringResource(R.string.keep_playlist_downloaded),
                                    iconRes = R.drawable.offline,
                                    detail =
                                        if (kept == null) {
                                            stringResource(R.string.keep_playlist_downloaded_desc)
                                        } else {
                                            stringResource(R.string.keep_playlist_downloaded_on, kept.format.shortBadgeLabel())
                                        },
                                    isChecked = kept != null,
                                ) {
                                    when {
                                        kept != null -> scope.launch { KeptPlaylists.forget(context, current.id) }
                                        offlineDelta == null || offlineDelta.missingCount == 0 ->
                                            keepPlaylist(downloadJob?.format ?: savedFormat)
                                        else -> {
                                            menuState.dismiss()
                                            keepAfterChoice = true
                                            showDownloadFormatDialog = true
                                        }
                                    }
                                },
                            )
                        }
                        add(
                            CollectionMenuAction(stringResource(R.string.copy_to_playlist), R.drawable.playlist_add) {
                                menuState.dismiss()
                                showCopyDialog = true
                            },
                        )
                        add(
                            CollectionMenuAction(stringResource(R.string.refresh), R.drawable.sync) {
                                menuState.dismiss()
                                viewModel.reload()
                            },
                        )
                    },
            )
        }
    }

    val isHeaderShown = !isSearching && (playlist != null || state.isLoading)
    ZeroCollectionScreen(
        title = playlist?.name ?: stringResource(R.string.library_entry_playlist),
        cover = thumbnailUrl ?: containerTransformCover("playlist-${viewModel.playlistId}"),
        listState = lazyListState,
        isHeaderShown = isHeaderShown,
        itemsBeforeTracks = if (isHeaderShown) 1 else 0,
        isRefreshing = state.isLoading && tracks.isNotEmpty(),
        onRefresh = viewModel::reload,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = playlist?.name.orEmpty(),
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
                    if (playlist != null) {
                        CollectionBarButton(R.drawable.ic_search, R.string.search, onClick = { isSearching = true })
                        CollectionBarButton(R.drawable.more_vert, R.string.more_options, onClick = { openMenu(playlist) })
                    }
                },
            )
        },
    ) {
        if (isHeaderShown) {
            item(key = "header") {
                if (playlist == null) {
                    CollectionSkeleton()
                } else {
                    SpotifyPlaylistHeader(
                        playlist = playlist,
                        tracks = tracks,
                        thumbnailUrl = thumbnailUrl,
                        missingById = offlineDelta?.missingCount,
                        newTracksCount = newTracksToSyncCount,
                        onPlay = { playPlaylist() },
                        onShuffle = { playPlaylist(shuffled = true) },
                        onDownload = downloadPlaylist,
                        onResumeDownload = database?.takeIf { tracks.isNotEmpty() }?.let { db ->
                            { format: PlaylistDownloadFormat ->
                                PlaylistDownloadCoordinator.start(
                                    context = context,
                                    database = db,
                                    playlistId = playlist.id,
                                    tracks = tracks,
                                    alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                                    format = format,
                                    pendingYoutubeIds = downloadUtil.pendingYoutubeIds(),
                                    playlistTitle = playlist.name,
                                )
                            }
                        },
                        onSnapshotChange = { snapshot -> snapshot?.let { panelStatus = it.status } },
                    )
                }
            }
            if (playlist != null && state.isLoading && tracks.isEmpty()) {
                items(count = 8, key = { idx -> "skeleton_$idx" }) {
                    PlaylistTrackSkeletonRow()
                }
            }
        }

        if (state.errorMessage != null) {
            item(key = "error") {
                ZeroStatePanel(
                    title = stringResource(R.string.state_error_title),
                    iconRes = R.drawable.error,
                    message = stringResource(R.string.state_error_hint),
                    kind = ZeroStateKind.Error,
                    action = ZeroStateAction(stringResource(R.string.retry), onClick = viewModel::reload),
                )
            }
        }

        if (!state.isLoading && state.errorMessage == null && filteredTracks.isEmpty()) {
            item(key = "empty") {
                ZeroStatePanel(
                    iconRes = if (query.text.isBlank()) R.drawable.queue_music else R.drawable.search_off,
                    title =
                        stringResource(
                            if (query.text.isBlank()) {
                                R.string.spotify_no_tracks
                            } else {
                                R.string.no_results_found
                            },
                        ),
                )
            }
        }

        spotifyPlaylistTrackRows(
            filteredTracks = filteredTracks,
            mediaMetadata = mediaMetadata,
            isPlaying = isPlaying,
            likedKeys = likedKeys,
            onToggleLike = if (database != null && syncUtils != null) {
                { track ->
                    scope.launch(Dispatchers.IO) {
                        SpotifyLibraryMutations.toggleTrackLike(track, database, syncUtils)
                    }
                }
            } else null,
            onTrackLongClick = { track ->
                haptics.longPress()
                menuState.show {
                    SpotifyTrackMenu(
                        track = track,
                        navController = navController,
                        onPlay = {
                            val startIndex =
                                tracks
                                    .indexOfFirst { item -> item.id == track.id }
                                    .takeIf { itemIndex -> itemIndex >= 0 }
                                    ?: 0
                            playPlaylist(startIndex = startIndex)
                        },
                        onDismiss = menuState::dismiss,
                    )
                }
            },
            onTrackClick = { track, index, trackIsActive ->
                if (trackIsActive) {
                    playerConnection?.player?.togglePlayPause()
                } else {
                    val startIndex =
                        tracks
                            .indexOfFirst { item -> item.id == track.id }
                            .takeIf { itemIndex -> itemIndex >= 0 }
                            ?: index
                    playPlaylist(startIndex = startIndex)
                }
            },
        )
    }

    if (showDownloadFormatDialog) {
        playlist?.let { currentPlaylist ->
            DownloadFormatSheet(
                name = currentPlaylist.name,
                trackCount = tracks.distinctBy { it.id }.size,
                totalSeconds =
                    PlaylistDownloadProgressCalculator.totalSeconds(
                        tracks.distinctBy { it.id }.map { it.durationMs / 1000 },
                    ),
                target = DownloadFormatTarget.Playlist,
                canDownloadFlac = canDownloadFlac,
                initialFormat = savedFormat,
                onDismiss = {
                    showDownloadFormatDialog = false
                    keepAfterChoice = false
                },
                onConfirm = { chosenFormat ->
                    showDownloadFormatDialog = false
                    setSavedFormatName(chosenFormat.name)
                    if (keepAfterChoice) keepPlaylist(chosenFormat)
                    keepAfterChoice = false
                    val db = database
                    if (db != null) {
                        PlaylistDownloadCoordinator.start(
                            context = context,
                            database = db,
                            playlistId = currentPlaylist.id,
                            tracks = tracks,
                            alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                            format = chosenFormat,
                            pendingYoutubeIds = downloadUtil.pendingYoutubeIds(),
                            playlistTitle = currentPlaylist.name,
                        )
                    }
                },
            )
        }
    }

    if (showCopyDialog) {
        playlist?.let { currentPlaylist ->
            PlaylistCopyDialog(
                source =
                    PlaylistCopySource.Spotify(
                        playlistId = currentPlaylist.id,
                        name = currentPlaylist.name,
                        thumbnailUrl = SpotifyMapper.getPlaylistThumbnail(currentPlaylist),
                    ),
                onDismiss = { showCopyDialog = false },
            )
        }
    }
}

internal fun SpotifyTrack.isResolvedAs(mediaMetadata: MediaMetadata?): Boolean {
    if (mediaMetadata == null) return false

    mediaMetadata.spotifyTrackId?.let { spotifyTrackId ->
        return id.isNotBlank() && spotifyTrackId == id
    }

    val titleMatches = name.equals(mediaMetadata.title, ignoreCase = true)
    val durationMatches =
        durationMs <= 0 ||
            mediaMetadata.duration <= 0 ||
            abs(durationMs.toLong() - mediaMetadata.duration * 1000L) <= 1_000L
    val albumMatches =
        album?.let { spotifyAlbum ->
            val currentAlbum = mediaMetadata.album ?: return false
            spotifyAlbum.id.isNotBlank() && spotifyAlbum.id == currentAlbum.id ||
                spotifyAlbum.name.equals(currentAlbum.title, ignoreCase = true)
        } ?: true
    val artistMatches =
        artists.isEmpty() ||
            mediaMetadata.artists.isEmpty() ||
            artists.any { spotifyArtist ->
                mediaMetadata.artists.any { artist ->
                    spotifyArtist.name.equals(artist.name, ignoreCase = true)
                }
            }
    val thumbnailMatches =
        SpotifyMapper.getTrackThumbnail(this)?.let { thumbnail ->
            thumbnail == mediaMetadata.thumbnailUrl
        } ?: true

    return titleMatches && durationMatches && albumMatches && artistMatches && thumbnailMatches
}

