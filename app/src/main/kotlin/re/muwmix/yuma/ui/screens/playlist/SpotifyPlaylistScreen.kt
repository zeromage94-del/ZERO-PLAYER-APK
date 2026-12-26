/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.playlist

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
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.constants.DisableBlurKey
import re.muwmix.yuma.constants.PlaylistDownloadFormatKey
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.KeptPlaylist
import re.muwmix.yuma.download.KeptPlaylists
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.ui.screens.playlist.download.pendingYoutubeIds
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.PlaylistDownloadPhase
import re.muwmix.yuma.download.PlaylistDownloadProgressCalculator
import re.muwmix.yuma.download.TrackDownloadSnapshot
import re.muwmix.yuma.download.TrackTransferState
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playlistcopy.PlaylistCopySource
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.spotifyAwareQueue
import re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations
import re.muwmix.yuma.spotify.toPlaceholderId
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.spotify.SpotifyPlaylistViewModel
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.ui.component.DraggableScrollbar
import re.muwmix.yuma.ui.component.ExpressivePullToRefreshBox
import re.muwmix.yuma.ui.component.IconButton
import re.muwmix.yuma.ui.component.ImmersiveArtworkTokens
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.ProvideArtworkSurface
import re.muwmix.yuma.ui.component.YumaEmptyState
import re.muwmix.yuma.ui.component.artworkBackground
import re.muwmix.yuma.ui.component.rememberArtworkBackground
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.menu.SpotifyTrackMenu
import re.muwmix.yuma.ui.scaffold.HeaderHazeBackdrop
import re.muwmix.yuma.ui.scaffold.rememberHeaderScrollProgress
import re.muwmix.yuma.ui.menu.PlaylistCopyDialog
import re.muwmix.yuma.ui.screens.playlist.spotify.PlaylistDownloadFormatDialog
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownloadPanel
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistHeader
import re.muwmix.yuma.ui.screens.playlist.spotify.KeepPlaylistDownloadedRow
import re.muwmix.yuma.ui.screens.playlist.spotify.spotifyPlaylistTrackRows
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.ui.utils.resize
import re.muwmix.yuma.utils.rememberPreference
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyPlaylistScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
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
    val hazeState = remember { HazeState() }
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

    var announcedJob by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(downloadJob?.phase, downloadJob?.startedAtMs) {
        val job = downloadJob ?: return@LaunchedEffect
        if (job.phase != PlaylistDownloadPhase.QUEUED || announcedJob == job.startedAtMs) return@LaunchedEffect
        announcedJob = job.startedAtMs
        val queued = job.trackedIds.size - job.alreadyQueued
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
                            // Como nas outras telas de detalhe: ler isScrollInProgress aqui recompunha o header
                            // inteiro no início e no fim de cada scroll (e o blur piscava).
                            disableBlur = disableBlur,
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
                if (playlistIdKey != null && tracks.isNotEmpty() && database != null) {
                    item(key = "keep_downloaded") {
                        KeepPlaylistDownloadedRow(
                            kept = keptPlaylist,
                            onChange = { keep ->
                                when {
                                    !keep -> scope.launch { KeptPlaylists.forget(context, playlistIdKey) }
                                    offlineDelta == null || offlineDelta.missingCount == 0 -> keepPlaylist(downloadJob?.format ?: savedFormat)
                                    else -> {
                                        keepAfterChoice = true
                                        showDownloadFormatDialog = true
                                    }
                                }
                            },
                        )
                    }
                }
                if (downloadJob != null && playlistIdKey != null) {
                    item(key = "download_panel") {
                        re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadPanelHost(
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
                    re.muwmix.yuma.ui.screens.playlist.spotify.PlaylistTrackSkeletonRow()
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
                    re.muwmix.yuma.ui.component.YumaTopBarTitle(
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
                            contentDescription = stringResource(R.string.close),
                        )
                    }
                } else {
                    re.muwmix.yuma.ui.component.YumaBackButton(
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
                            contentDescription = stringResource(R.string.search),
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
                                        re.muwmix.yuma.download.PlaylistM3uExporter.exportSpotifyPlaylist(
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

