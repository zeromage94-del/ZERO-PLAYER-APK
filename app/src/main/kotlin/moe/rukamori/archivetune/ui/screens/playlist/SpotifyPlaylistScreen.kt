/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.playlist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.ui.main.LocalDownloadUtil
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AppBarHeight
import moe.rukamori.archivetune.constants.DisableBlurKey
import moe.rukamori.archivetune.constants.PlaylistDownloadFormatKey
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.download.PlaylistDownloadCoordinator
import moe.rukamori.archivetune.ui.screens.playlist.download.pendingYoutubeIds
import moe.rukamori.archivetune.download.PlaylistDownloadFormat
import moe.rukamori.archivetune.download.PlaylistDownloadPhase
import moe.rukamori.archivetune.download.PlaylistDownloadProgressCalculator
import moe.rukamori.archivetune.download.TrackDownloadSnapshot
import moe.rukamori.archivetune.download.TrackTransferState
import moe.rukamori.archivetune.extensions.togglePlayPause
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playlistcopy.PlaylistCopySource
import moe.rukamori.archivetune.spotify.SpotifyMapper
import moe.rukamori.archivetune.spotify.spotifyAwareQueue
import moe.rukamori.archivetune.spotify.sync.SpotifyLibraryMutations
import moe.rukamori.archivetune.spotify.toPlaceholderId
import moe.rukamori.archivetune.spotify.toPlaceholderMetadata
import moe.rukamori.archivetune.spotify.SpotifyPlaylistViewModel
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.ui.component.DraggableScrollbar
import moe.rukamori.archivetune.ui.component.ExpressivePullToRefreshBox
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.ImmersiveArtworkTokens
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.ProvideArtworkSurface
import moe.rukamori.archivetune.ui.component.YumaEmptyState
import moe.rukamori.archivetune.ui.component.YumaMood
import moe.rukamori.archivetune.ui.component.artworkBackground
import moe.rukamori.archivetune.ui.component.rememberArtworkBackground
import moe.rukamori.archivetune.ui.haptics.rememberYumaHaptics
import moe.rukamori.archivetune.ui.menu.SpotifyTrackMenu
import moe.rukamori.archivetune.ui.scaffold.HeaderHazeBackdrop
import moe.rukamori.archivetune.ui.scaffold.rememberHeaderScrollProgress
import moe.rukamori.archivetune.ui.menu.PlaylistCopyDialog
import moe.rukamori.archivetune.ui.screens.playlist.spotify.PlaylistDownloadFormatDialog
import moe.rukamori.archivetune.ui.screens.playlist.spotify.SpotifyPlaylistDownloadPanel
import moe.rukamori.archivetune.ui.screens.playlist.spotify.SpotifyPlaylistHeader
import moe.rukamori.archivetune.ui.screens.playlist.spotify.spotifyPlaylistTrackRows
import moe.rukamori.archivetune.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.utils.resize
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyPlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: SpotifyPlaylistViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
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
    val hazeState = remember { HazeState() }
    val downloadUtil = LocalDownloadUtil.current
    val canDownloadFlac = moe.rukamori.archivetune.utils.rememberCanDownloadFlac()
    val (savedFormatName, setSavedFormatName) = rememberPreference(
        PlaylistDownloadFormatKey,
        defaultValue = if (canDownloadFlac) PlaylistDownloadFormat.FLAC.name else PlaylistDownloadFormat.YOUTUBE.name,
    )
    val savedFormat = remember(savedFormatName, canDownloadFlac) {
        moe.rukamori.archivetune.download.PlaylistDownloadFormatOptions.fromSavedName(savedFormatName, canDownloadFlac)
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
        mutableStateOf<moe.rukamori.archivetune.download.PlaylistOfflineStatus?>(null)
    }
    val offlineStatus = remember(downloadJob?.phase, panelStatus) {
        when (downloadJob?.phase) {
            PlaylistDownloadPhase.IDENTIFYING -> moe.rukamori.archivetune.download.PlaylistOfflineStatus.PROCESSING
            PlaylistDownloadPhase.QUEUED -> panelStatus ?: moe.rukamori.archivetune.download.PlaylistOfflineStatus.DOWNLOADING
            PlaylistDownloadPhase.CANCELLED -> moe.rukamori.archivetune.download.PlaylistOfflineStatus.CANCELLED
            PlaylistDownloadPhase.FAILED -> moe.rukamori.archivetune.download.PlaylistOfflineStatus.FAILED
            null -> moe.rukamori.archivetune.download.PlaylistOfflineStatus.NOT_DOWNLOADED
        }
    }

    var announcedJob by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(downloadJob?.phase, downloadJob?.startedAtMs) {
        val job = downloadJob ?: return@LaunchedEffect
        if (job.phase != PlaylistDownloadPhase.QUEUED || announcedJob == job.startedAtMs) return@LaunchedEffect
        announcedJob = job.startedAtMs
        val queued = job.trackedIds.size - job.alreadyQueued
        val message = buildString {
            append(
                if (job.notFound == 0) {
                    context.getString(R.string.download_playlist_queued, queued)
                } else {
                    context.getString(R.string.download_playlist_queued_partial, queued, job.notFound)
                },
            )
            if (job.alreadyDownloaded > 0) {
                append(" ")
                append(context.getString(R.string.download_playlist_already, job.alreadyDownloaded))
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
    val newTracksToSyncCount =
        remember(tracks, ytCompletedIds, dbDownloadedIds, offlineStatus) {
            val activeDownload =
                offlineStatus == moe.rukamori.archivetune.download.PlaylistOfflineStatus.DOWNLOADING ||
                    offlineStatus == moe.rukamori.archivetune.download.PlaylistOfflineStatus.PROCESSING ||
                    offlineStatus == moe.rukamori.archivetune.download.PlaylistOfflineStatus.QUEUED
            if (activeDownload || tracks.isEmpty()) {
                0
            } else {
                val allOfflineIds = ytCompletedIds + dbDownloadedIds
                val aliasGroups =
                    tracks.map { track ->
                        val placeholder = "spotify:${track.id}"
                        listOf(
                            placeholder,
                            track.id,
                            moe.rukamori.archivetune.spotify.SpotifyPlaceholders.streamIdFor(placeholder),
                        )
                    }
                val delta =
                    moe.rukamori.archivetune.download.PlaylistDeltaCalculator.computeWithAliases(
                        trackIdGroups = aliasGroups,
                        downloadedIds = allOfflineIds,
                    )
                if (delta.hasNewTracksToSync) delta.missingCount else 0
            }
        }
    val systemBarsTopPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()

    val showTopBarTitle by remember {
        derivedStateOf { lazyListState.firstVisibleItemIndex > 0 }
    }

    val (disableBlur) = rememberPreference(DisableBlurKey, false)

    val thumbnailUrl =
        remember(playlist) {
            playlist?.let { SpotifyMapper.getPlaylistThumbnail(it)?.resize(544, 544) }
        }

    var isSearching by rememberSaveable { mutableStateOf(false) }
    val hasHeader = !isSearching && playlist != null
    val hasArtworkBackdrop = hasHeader && !thumbnailUrl.isNullOrBlank()
    val headerProgress = rememberHeaderScrollProgress(
        lazyListState = lazyListState,
        hasCollapsibleHeader = hasArtworkBackdrop,
        collapseDistance = ImmersiveArtworkTokens.BackdropHeight,
        standardThreshold = 48.dp,
    )
    val playerAwareInsets = LocalPlayerAwareWindowInsets.current
    val imeInsets = WindowInsets.ime
    val contentInsets = if (hasArtworkBackdrop) {
        playerAwareInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    } else {
        playerAwareInsets
    }
    val contentPadding = contentInsets.union(imeInsets).asPaddingValues()
    var showCopyDialog by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val focusRequester = remember { FocusRequester() }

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

    val loadedDurationMs =
        remember(tracks) {
            tracks.sumOf { track -> track.durationMs.toLong() }
        }

    LaunchedEffect(isSearching) {
        if (isSearching) focusRequester.requestFocus()
    }

    if (isSearching) {
        BackHandler {
            isSearching = false
            query = TextFieldValue()
        }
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

    val artworkBackground = rememberArtworkBackground(thumbnailUrl)

    ExpressivePullToRefreshBox(
        isRefreshing = state.isLoading && tracks.isNotEmpty(),
        onRefresh = viewModel::reload,
        modifier =
            Modifier
                .fillMaxSize()
                .artworkBackground(artworkBackground),
    ) {
        ProvideArtworkSurface(artworkBackground) {
            LazyColumn(
            state = lazyListState,
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
        ) {
            if (!isSearching) {
                playlist?.let { currentPlaylist ->
                    item(key = "header") {
                        SpotifyPlaylistHeader(
                            playlist = currentPlaylist,
                            tracksCount = tracks.size,
                            loadedDurationMs = loadedDurationMs,
                            thumbnailUrl = thumbnailUrl,
                            systemBarsTopPadding = systemBarsTopPadding,
                            hasTracks = tracks.isNotEmpty(),
                            headerProgress = headerProgress,
                            disableBlur = disableBlur || lazyListState.isScrollInProgress,
                            onReload = { viewModel.reload() },
                            onPlay = { playPlaylist() },
                            onShuffle = { playPlaylist(shuffled = true) },
                            onDownload = downloadPlaylist,
                            downloadProgress = downloadProgress,
                            offlineStatus = offlineStatus,
                            newTracksToSyncCount = newTracksToSyncCount,
                            onSyncNewTracks = downloadPlaylist,
                        )
                    }
                }
                if (downloadJob != null && playlistIdKey != null) {
                    item(key = "download_panel") {
                        moe.rukamori.archivetune.ui.screens.playlist.download.PlaylistDownloadPanelHost(
                            playlistId = playlistIdKey,
                            downloadUtil = downloadUtil,
                            onStatusChange = { panelStatus = it },
                            onResume = database?.takeIf { tracks.isNotEmpty() }?.let { db ->
                                { format: PlaylistDownloadFormat ->
                                    PlaylistDownloadCoordinator.start(
                                        context = context,
                                        database = db,
                                        playlistId = playlistIdKey,
                                        tracks = tracks,
                                        alreadyDownloadedIds = downloadUtil.completedDownloadIds.value,
                                        format = format,
                                        pendingYoutubeIds = downloadUtil.pendingYoutubeIds(),
                                        playlistTitle = playlist?.name,
                                    )
                                }
                            },
                        )
                    }
                }
            }

            if (state.isLoading && tracks.isEmpty()) {
                items(count = 8, key = { idx -> "skeleton_$idx" }) {
                    moe.rukamori.archivetune.ui.screens.playlist.spotify.PlaylistTrackSkeletonRow()
                }
            }

            state.errorMessage?.let { error ->
                item(key = "error") {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }

            if (!state.isLoading && state.errorMessage == null && filteredTracks.isEmpty()) {
                item(key = "empty") {
                    YumaEmptyState(
                        title =
                            stringResource(
                                if (query.text.isBlank()) {
                                    R.string.spotify_no_tracks
                                } else {
                                    R.string.no_results_found
                                },
                            ),
                        mood = YumaMood.Shrug,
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

        DraggableScrollbar(
            modifier =
                Modifier
                    .padding(
                        LocalPlayerAwareWindowInsets.current.union(WindowInsets.ime).asPaddingValues(),
                    ).align(Alignment.CenterEnd),
            scrollState = lazyListState,
            headerItems = if (!isSearching && playlist != null) 1 else 0,
        )

        HeaderHazeBackdrop(
            progress = headerProgress,
            hasCollapsibleHeader = hasArtworkBackdrop,
            hazeState = hazeState,
            alwaysShowFallback = true,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        TopAppBar(
            colors =
                TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            title = {
                if (isSearching) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.search),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleLarge,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent,
                            ),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                    )
                } else {
                    moe.rukamori.archivetune.ui.component.YumaTopBarTitle(
                        visible = showTopBarTitle,
                        text = playlist?.name ?: stringResource(R.string.spotify_playlists),
                    )
                }
            },
            navigationIcon = {
                if (isSearching) {
                    IconButton(
                        onClick = {
                            isSearching = false
                            query = TextFieldValue()
                        },
                        onLongClick = {},
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.close),
                            contentDescription = null,
                        )
                    }
                } else {
                    moe.rukamori.archivetune.ui.component.YumaBackButton(
                        onClick = { navController.navigateUp() },
                        onLongClick = { navController.backToMain() },
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            },
            actions = {
                if (!isSearching) {
                    IconButton(
                        onClick = { isSearching = true },
                        onLongClick = {},
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_search),
                            contentDescription = null,
                        )
                    }
                    IconButton(
                        onClick = { showCopyDialog = true },
                        onLongClick = {},
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.playlist_add),
                            contentDescription = stringResource(R.string.copy_to_playlist),
                        )
                    }
                    if (playlist != null && tracks.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    val res = runCatching {
                                        moe.rukamori.archivetune.download.PlaylistM3uExporter.exportSpotifyPlaylist(
                                            context = context,
                                            playlistName = playlist.name,
                                            tracks = tracks,
                                        )
                                    }.getOrNull()
                                    val msg = when {
                                        res == null -> "Falha ao gravar a playlist .m3u8"
                                        res.exportedCount > 0 ->
                                            "Exportado ${res.displayPath} (${res.exportedCount}/${res.totalTracks} faixas offline)"
                                        else -> "Nenhuma faixa offline encontrada para exportar em .m3u8"
                                    }
                                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                                }
                            },
                            onLongClick = {},
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.share),
                                contentDescription = "Exportar playlist .m3u8",
                            )
                        }
                    }
                }
            },
            scrollBehavior = null,
        )

        if (showDownloadFormatDialog) {
            playlist?.let { currentPlaylist ->
                PlaylistDownloadFormatDialog(
                    playlistName = currentPlaylist.name,
                    trackCount = tracks.distinctBy { it.id }.size,
                    canDownloadQobuz = canDownloadFlac,
                    initialFormat = savedFormat,
                    onDismiss = { showDownloadFormatDialog = false },
                    onConfirm = { chosenFormat ->
                        showDownloadFormatDialog = false
                        setSavedFormatName(chosenFormat.name)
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

