/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadService
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.SpeedDialSongIdsKey
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalSyncUtils
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.SpeedDialPin
import re.muwmix.yuma.utils.SpeedDialPinType
import re.muwmix.yuma.utils.parseSpeedDialPins
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.utils.serializeSpeedDialPins
import re.muwmix.yuma.utils.toggleSpeedDialPin
import java.time.LocalDateTime
import re.muwmix.yuma.constants.ListThumbnailSize
import re.muwmix.yuma.constants.ThumbnailCornerRadius
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.YouTubeQueue
import re.muwmix.yuma.spotify.SpotifyMapper
import re.muwmix.yuma.spotify.SpotifyPageTargets
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.spotify.SpotifyTracksQueue
import re.muwmix.yuma.spotify.models.SpotifyAlbum
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyPlaylist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations
import re.muwmix.yuma.spotify.toPlaceholderId
import re.muwmix.yuma.ui.component.ItemThumbnail
import re.muwmix.yuma.ui.component.ListItem
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewAction
import re.muwmix.yuma.ui.component.NewActionGrid
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.screens.playlist.download.PlaylistDownloadLauncherDialogs
import re.muwmix.yuma.ui.screens.playlist.download.SingleTrackFormatDialog
import re.muwmix.yuma.ui.screens.playlist.download.enqueueSingleSpotifyTrackDownload
import re.muwmix.yuma.ui.screens.playlist.download.loadFullSpotifyAlbumSeeds
import re.muwmix.yuma.ui.screens.playlist.download.loadFullSpotifyPlaylistSeeds
import re.muwmix.yuma.ui.screens.playlist.download.loadSpotifyArtistTopSeeds
import re.muwmix.yuma.ui.screens.playlist.download.rememberPlaylistDownloadLauncher
import re.muwmix.yuma.playback.service.replaceSpotifyVersion
import re.muwmix.yuma.viewmodels.SpotifyVersionTarget
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import re.muwmix.yuma.ui.screens.playlist.download.spotifyAlbumDownloadJobId
import re.muwmix.yuma.ui.screens.playlist.download.spotifyArtistTopTracksDownloadJobId
import re.muwmix.yuma.ui.utils.ShowMediaInfoContent
import re.muwmix.yuma.ui.utils.resize
import re.muwmix.yuma.utils.isTrackLiked
import re.muwmix.yuma.utils.joinByBullet

internal fun enqueueSpotifyTrack(
    scope: CoroutineScope,
    track: SpotifyTrack,
    database: MusicDatabase,
    playerConnection: PlayerConnection?,
    playNext: Boolean,
) {
    if (playerConnection == null) return
    scope.launch {
        val item = SpotifyPlaybackResolver.resolveToMediaItem(track, database) ?: return@launch
        withContext(Dispatchers.Main) {
            if (playNext) {
                playerConnection.playNext(item)
            } else {
                playerConnection.addToQueue(item)
            }
        }
    }
}

@Composable
fun SpotifyTrackMenu(
    track: SpotifyTrack,
    navController: NavController,
    onPlay: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current
    val database = playerConnection?.service?.database ?: LocalDatabase.current
    // Curtir não depende do serviço de reprodução: sem ele a curtida vai para o Room e sincroniza depois.
    val syncUtils = playerConnection?.service?.syncUtils ?: LocalSyncUtils.current
    val downloadUtil = LocalDownloadUtil.current
    val scope = rememberCoroutineScope()

    // A mesma faixa no Room: o placeholder do Spotify e, se já casada, a versão do YouTube Music.
    val placeholderMeta = remember(track) { track.toPlaceholderMetadata() }
    var matchedYoutubeId by remember(track) { mutableStateOf<String?>(null) }
    LaunchedEffect(track) {
        val ids = listOfNotNull(LikeSourceResolver.extractCleanSpotifyId(track.id), track.id.takeIf(String::isNotBlank)).distinct()
        if (ids.isNotEmpty()) {
            matchedYoutubeId =
                withContext(Dispatchers.IO) { database.getSpotifyMatches(ids).firstOrNull()?.youtubeId }
        }
    }
    val placeholderSong by remember(placeholderMeta?.id) {
        placeholderMeta?.id?.let(database::song) ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val matchedSong by remember(matchedYoutubeId) {
        matchedYoutubeId?.let(database::song) ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val youtubeDownload by remember(matchedYoutubeId) {
        matchedYoutubeId?.let(downloadUtil::getDownload) ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val downloadedSong = listOfNotNull(matchedSong, placeholderSong).firstOrNull { it.song.dateDownload != null }
    val youtubeDownloaded = youtubeDownload?.state == Download.STATE_COMPLETED
    val librarySong = placeholderSong ?: matchedSong
    val inLibrary = librarySong?.song?.inLibrary != null

    val (speedDialSongIds, onSpeedDialSongIdsChange) = rememberPreference(SpeedDialSongIdsKey, "")
    val speedDialPins = remember(speedDialSongIds) { parseSpeedDialPins(speedDialSongIds) }
    val pinId = matchedYoutubeId ?: placeholderMeta?.id
    val isInSpeedDial = pinId != null && speedDialPins.any { it.type == SpeedDialPinType.SONG && it.id == pinId }
    var showAddToPlaylist by rememberSaveable { mutableStateOf(false) }
    var showArtistPicker by rememberSaveable { mutableStateOf(false) }

    AddToPlaylistDialog(
        isVisible = showAddToPlaylist,
        onGetSong = {
            val meta = placeholderMeta ?: return@AddToPlaylistDialog emptyList()
            database.withTransaction { insert(meta) }
            listOf(meta.id)
        },
        onDismiss = { showAddToPlaylist = false },
        onAddComplete = { _, playlistNames ->
            val message =
                if (playlistNames.size == 1) {
                    context.getString(R.string.added_to_playlist, playlistNames.first())
                } else {
                    context.getString(R.string.added_to_n_playlists, playlistNames.size)
                }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        },
    )

    val likedKeys by remember(database) {
        database.likedSpotifyTrackKeys().map { it.toSet() }
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val isLiked = remember(track, likedKeys) { likedKeys.isTrackLiked(track) }

    val thumbnailUrl = remember(track) {
        track.album?.images?.firstOrNull()?.url ?: SpotifyMapper.getTrackThumbnailMedium(track)
    }
    val artistsText = remember(track) { track.artists.joinToString { it.name } }
    var showDownloadFormatDialog by remember { mutableStateOf(false) }

    if (showDownloadFormatDialog) {
        SingleTrackFormatDialog(
            trackTitle = track.name,
            onDismiss = { showDownloadFormatDialog = false },
            onConfirm = { chosenFormat ->
                showDownloadFormatDialog = false
                onDismiss()
                val appContext = context.applicationContext
                scope.launch {
                    val ok = enqueueSingleSpotifyTrackDownload(appContext, database, track, chosenFormat)
                    if (!ok) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(appContext, R.string.page_not_found_on_youtube, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
        )
    }

    SpotifyMenuHeader(
        title = track.name,
        subtitle = artistsText.ifBlank { null },
        thumbnailUrl = thumbnailUrl,
        placeholderIconRes = R.drawable.music_note,
        trailingContent = {
            IconButton(
                onClick = {
                    scope.launch(Dispatchers.IO) {
                        SpotifyLibraryMutations.toggleTrackLike(track, database, syncUtils)
                    }
                },
            ) {
                Icon(
                    painter = painterResource(if (isLiked) R.drawable.favorite else R.drawable.favorite_border),
                    tint = if (isLiked) MaterialTheme.colorScheme.error else LocalContentColor.current,
                    contentDescription = null,
                )
            }
        },
    )

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
        contentPadding = spotifyMenuContentPadding(),
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            NewActionGrid(
                actions = buildList {
                    add(
                        NewAction(
                            icon = { MenuActionIcon(R.drawable.play) },
                            text = stringResource(R.string.play),
                            onClick = {
                                onDismiss()
                                if (onPlay != null) {
                                    onPlay()
                                } else if (playerConnection != null) {
                                    scope.launch {
                                        val meta = SpotifyPlaybackResolver.resolveToMetadata(track, database)
                                        if (meta != null) {
                                            playerConnection.playQueue(
                                                SpotifyTracksQueue(
                                                    title = track.name,
                                                    allTracks = listOf(track),
                                                    startIndex = 0,
                                                    preloadItem = meta,
                                                    totalCount = 1,
                                                    hasCustomOrder = true,
                                                ),
                                            )
                                        }
                                    }
                                }
                            },
                        ),
                    )
                    if (playerConnection != null) {
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.playlist_play) },
                                text = stringResource(R.string.play_next),
                                onClick = {
                                    onDismiss()
                                    enqueueSpotifyTrack(scope, track, database, playerConnection, playNext = true)
                                },
                            ),
                        )
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.queue_music) },
                                text = stringResource(R.string.add_to_queue),
                                onClick = {
                                    onDismiss()
                                    enqueueSpotifyTrack(scope, track, database, playerConnection, playNext = false)
                                },
                            ),
                        )
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.radio) },
                                text = stringResource(R.string.start_radio),
                                onClick = {
                                    onDismiss()
                                    scope.launch {
                                        val meta = SpotifyPlaybackResolver.resolveToMetadata(track, database)
                                        if (meta != null) {
                                            withContext(Dispatchers.Main) {
                                                playerConnection.playQueue(YouTubeQueue.radio(meta))
                                            }
                                        }
                                    }
                                },
                            ),
                        )
                    }
                    if (downloadedSong != null || youtubeDownloaded) {
                        // Mesmo estado das músicas do YouTube Music/Local: baixada aparece como baixada e
                        // pode ser removida (FLAC/MP3 do Qobuz e/ou cópia do YouTube Music).
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.offline) },
                                text = stringResource(R.string.remove_download),
                                onClick = {
                                    onDismiss()
                                    val youtubeId = matchedYoutubeId
                                    if (youtubeDownloaded && youtubeId != null) {
                                        DownloadService.sendRemoveDownload(context, ExoDownloadService::class.java, youtubeId, false)
                                    }
                                    downloadedSong?.let { song ->
                                        FlacDownloader.deleteFlac(
                                            context,
                                            song.id,
                                            song.song.title,
                                            song.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", "),
                                            song.song.albumName.orEmpty(),
                                        )
                                    }
                                },
                            ),
                        )
                    } else {
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.download) },
                                text = stringResource(R.string.action_download),
                                onClick = { showDownloadFormatDialog = true },
                            ),
                        )
                    }
                    if (placeholderMeta != null) {
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.playlist_add) },
                                text = stringResource(R.string.add_to_playlist),
                                onClick = { showAddToPlaylist = true },
                            ),
                        )
                    }
                    if (track.id.isNotBlank()) {
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.ic_share) },
                                text = stringResource(R.string.share),
                                onClick = {
                                    onDismiss()
                                    shareUrl(context, "https://open.spotify.com/track/${track.id}")
                                },
                            ),
                        )
                    }
                    add(
                        NewAction(
                            icon = { MenuActionIcon(R.drawable.ic_about) },
                            text = stringResource(R.string.details),
                            onClick = {
                                scope.launch {
                                    val meta = SpotifyPlaybackResolver.resolveToMetadata(track, database)
                                    withContext(Dispatchers.Main) {
                                        if (meta != null) {
                                            menuState.show {
                                                ShowMediaInfoContent(
                                                    videoId = meta.id,
                                                    onDismiss = menuState::dismiss,
                                                )
                                            }
                                        } else {
                                            onDismiss()
                                            Toast.makeText(context, R.string.page_not_found_on_youtube, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                        ),
                    )
                },
            )
        }

        if (placeholderMeta != null) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
            item {
                MenuSurfaceSection {
                    NewMenuItem(
                        headlineContent = {
                            Text(text = stringResource(if (inLibrary) R.string.remove_from_library else R.string.add_to_library))
                        },
                        leadingContent = {
                            Icon(
                                painter = painterResource(if (inLibrary) R.drawable.library_add_check else R.drawable.library_add),
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                val now = LocalDateTime.now()
                                database.withTransaction {
                                    val current = librarySong?.song ?: run {
                                        insert(placeholderMeta)
                                        getSongById(placeholderMeta.id)?.song
                                    } ?: return@withTransaction
                                    update(current.copy(inLibrary = if (inLibrary) null else now))
                                }
                            }
                        },
                        index = 0,
                        count = 2,
                    )
                    NewMenuItem(
                        headlineContent = {
                            Text(text = stringResource(if (isInSpeedDial) R.string.remove_from_speed_dial else R.string.pin_to_speed_dial))
                        },
                        leadingContent = {
                            Icon(
                                painter = painterResource(if (isInSpeedDial) R.drawable.bookmark_filled else R.drawable.bookmark),
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            val id = pinId ?: return@NewMenuItem
                            scope.launch {
                                if (!isInSpeedDial && id == placeholderMeta.id) {
                                    withContext(Dispatchers.IO) { database.withTransaction { insert(placeholderMeta) } }
                                }
                                onSpeedDialSongIdsChange(
                                    serializeSpeedDialPins(toggleSpeedDialPin(speedDialPins, SpeedDialPin(type = SpeedDialPinType.SONG, id = id))),
                                )
                                onDismiss()
                            }
                        },
                        index = 1,
                        count = 2,
                    )
                }
            }
        }

        val versionId = LikeSourceResolver.extractCleanSpotifyId(track.id)
        if (versionId != null) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
            item {
                MenuSurfaceSection {
                    NewMenuItem(
                        headlineContent = { Text(text = stringResource(R.string.youtube_version_title)) },
                        supportingContent = { Text(text = stringResource(R.string.youtube_version_desc)) },
                        leadingContent = {
                            Icon(
                                painter = painterResource(R.drawable.music_note),
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuState.show {
                                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                    YoutubeVersionMenuContent(
                                        target = SpotifyVersionTarget(versionId, track.name, artistsText),
                                        onChosen = { song, previousId ->
                                            playerConnection?.service?.replaceSpotifyVersion(versionId, previousId, song)
                                            menuState.dismiss()
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }

        val albumId = track.album?.id?.takeIf { it.isNotBlank() }
        val primaryArtist = track.artists.firstOrNull()
        val navCount = (if (albumId != null) 1 else 0) + (if (primaryArtist != null) 1 else 0)
        if (navCount > 0) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            item {
                MenuSurfaceSection {
                    var idx = 0
                    if (albumId != null) {
                        NewMenuItem(
                            headlineContent = { Text(text = stringResource(R.string.view_album)) },
                            leadingContent = {
                                Icon(
                                    painter = painterResource(R.drawable.album),
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                onDismiss()
                                navController.navigate("spotify_album/$albumId")
                            },
                            index = idx++,
                            count = navCount,
                        )
                    }
                    if (primaryArtist != null) {
                        NewMenuItem(
                            headlineContent = { Text(text = stringResource(R.string.view_artist)) },
                            leadingContent = {
                                Icon(
                                    painter = painterResource(R.drawable.artist),
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                // Faixa com vários artistas: escolher qual abrir, como nos menus do YouTube Music.
                                if (track.artists.size > 1) {
                                    showArtistPicker = !showArtistPicker
                                } else {
                                    openSpotifyArtist(scope, track, primaryArtist, database, navController, context, onDismiss)
                                }
                            },
                            index = idx,
                            count = navCount,
                        )
                    }
                }
            }
            if (showArtistPicker && track.artists.size > 1) {
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                }
                item {
                    MenuSurfaceSection {
                        track.artists.forEachIndexed { index, artist ->
                            NewMenuItem(
                                headlineContent = { Text(text = artist.name) },
                                leadingContent = {
                                    Icon(
                                        painter = painterResource(R.drawable.artist),
                                        contentDescription = null,
                                    )
                                },
                                onClick = { openSpotifyArtist(scope, track, artist, database, navController, context, onDismiss) },
                                index = index,
                                count = track.artists.size,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openSpotifyArtist(
    scope: CoroutineScope,
    track: SpotifyTrack,
    artist: re.muwmix.yuma.spotify.models.SpotifySimpleArtist,
    database: MusicDatabase,
    navController: NavController,
    context: Context,
    onDismiss: () -> Unit,
) {
    scope.launch {
        val ytId = SpotifyPageTargets.artistId(
            songId = track.toPlaceholderId() ?: track.id,
            artistId = artist.id.orEmpty(),
            artistName = artist.name,
            database = database,
        )
        if (ytId != null) {
            onDismiss()
            navController.navigate("artist/$ytId")
        } else {
            Toast.makeText(context, R.string.page_not_found_on_youtube, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun SpotifyAlbumMenu(
    album: SpotifyAlbum,
    navController: NavController,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val thumbnailUrl = remember(album) { SpotifyMapper.getAlbumThumbnail(album) }
    val artistsText = remember(album) { album.artists.joinToString { it.name } }
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    PlaylistDownloadLauncherDialogs(downloadLauncher, onStarted = onDismiss)
    val collectionActions =
        if (album.id.isBlank()) {
            emptyList()
        } else {
            rememberSpotifyCollectionActions(
                title = album.name,
                webUrl = "https://open.spotify.com/album/${album.id}",
                libraryUri = "spotify:album:${album.id}",
                saveLabelRes = R.string.save_on_spotify,
                loadTracks = { loadSpotifyAlbumTracks(album.id) },
                onDismiss = onDismiss,
            )
        }

    SpotifyMenuHeader(
        title = album.name,
        subtitle = artistsText.ifBlank { null },
        thumbnailUrl = thumbnailUrl,
        placeholderIconRes = R.drawable.album,
    )

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
        contentPadding = spotifyMenuContentPadding(),
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            NewActionGrid(
                actions = buildList {
                    add(
                        NewAction(
                            icon = { MenuActionIcon(R.drawable.album) },
                            text = stringResource(R.string.view_album),
                            onClick = {
                                onDismiss()
                                onOpen()
                            },
                        ),
                    )
                    if (album.id.isNotBlank()) {
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.download) },
                                text = stringResource(R.string.action_download),
                                onClick = {
                                    downloadLauncher.open(
                                        scope = scope,
                                        jobId = spotifyAlbumDownloadJobId(album.id),
                                        name = album.name,
                                        loadSeeds = { loadFullSpotifyAlbumSeeds(album.id) },
                                        onLoadFailed = {
                                            Toast.makeText(context, "Não foi possível carregar o álbum", Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                },
                            ),
                        )
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.ic_share) },
                                text = stringResource(R.string.share),
                                onClick = {
                                    onDismiss()
                                    shareUrl(context, "https://open.spotify.com/album/${album.id}")
                                },
                            ),
                        )
                    }
                    addAll(collectionActions)
                },
            )
        }

        val primaryArtist = album.artists.firstOrNull()
        if (primaryArtist != null) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            item {
                MenuSurfaceSection {
                    NewMenuItem(
                        headlineContent = { Text(text = stringResource(R.string.view_artist)) },
                        leadingContent = {
                            Icon(
                                painter = painterResource(R.drawable.artist),
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            scope.launch {
                                val ytId = SpotifyPageTargets.artistId(
                                    songId = "",
                                    artistId = primaryArtist.id.orEmpty(),
                                    artistName = primaryArtist.name,
                                    database = database,
                                )
                                if (ytId != null) {
                                    onDismiss()
                                    navController.navigate("artist/$ytId")
                                } else {
                                    Toast.makeText(context, R.string.page_not_found_on_youtube, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        index = 0,
                        count = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun SpotifyPlaylistMenu(
    playlist: SpotifyPlaylist,
    navController: NavController,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    PlaylistDownloadLauncherDialogs(downloadLauncher, onStarted = onDismiss)
    val thumbnailUrl = remember(playlist) { SpotifyMapper.getPlaylistThumbnail(playlist) }
    val collectionActions =
        if (playlist.id.isBlank()) {
            emptyList()
        } else {
            rememberSpotifyCollectionActions(
                title = playlist.name,
                webUrl = "https://open.spotify.com/playlist/${playlist.id}",
                libraryUri = "spotify:playlist:${playlist.id}",
                saveLabelRes = R.string.save_on_spotify,
                loadTracks = { loadSpotifyPlaylistTracks(playlist.id) },
                onDismiss = onDismiss,
            )
        }
    val trackCount = playlist.tracks?.total ?: 0
    val countText = if (trackCount > 0) pluralStringResource(R.plurals.n_track, trackCount, trackCount) else null
    val subtitle = joinByBullet(playlist.owner?.displayName, countText).ifBlank { null }

    SpotifyMenuHeader(
        title = playlist.name,
        subtitle = subtitle,
        thumbnailUrl = thumbnailUrl,
        placeholderIconRes = R.drawable.queue_music,
    )

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
        contentPadding = spotifyMenuContentPadding(),
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            NewActionGrid(
                actions = buildList {
                    add(
                        NewAction(
                            icon = { MenuActionIcon(R.drawable.queue_music) },
                            text = stringResource(R.string.view_all),
                            onClick = {
                                onDismiss()
                                onOpen()
                            },
                        ),
                    )
                    if (playlist.id.isNotBlank()) {
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.download) },
                                text = stringResource(R.string.action_download),
                                onClick = {
                                    downloadLauncher.open(
                                        scope = scope,
                                        jobId = playlist.id,
                                        name = playlist.name,
                                        loadSeeds = { loadFullSpotifyPlaylistSeeds(playlist.id) },
                                        onLoadFailed = {
                                            Toast.makeText(context, "Não foi possível carregar a playlist", Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                },
                            ),
                        )
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.ic_share) },
                                text = stringResource(R.string.share),
                                onClick = {
                                    onDismiss()
                                    shareUrl(context, "https://open.spotify.com/playlist/${playlist.id}")
                                },
                            ),
                        )
                    }
                    addAll(collectionActions)
                },
            )
        }
    }
}

@Composable
fun SpotifyArtistMenu(
    artist: SpotifyArtist,
    navController: NavController,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadLauncher = rememberPlaylistDownloadLauncher()
    PlaylistDownloadLauncherDialogs(downloadLauncher, onStarted = onDismiss)
    val thumbnailUrl = remember(artist) { SpotifyMapper.getArtistThumbnail(artist) }
    val collectionActions =
        if (artist.id.isBlank()) {
            emptyList()
        } else {
            rememberSpotifyCollectionActions(
                title = artist.name,
                webUrl = "https://open.spotify.com/artist/${artist.id}",
                libraryUri = "spotify:artist:${artist.id}",
                saveLabelRes = R.string.follow_on_spotify,
                loadTracks = { loadSpotifyArtistTopTracks(artist.id) },
                onDismiss = onDismiss,
            )
        }

    SpotifyMenuHeader(
        title = artist.name,
        subtitle = null,
        thumbnailUrl = thumbnailUrl,
        placeholderIconRes = R.drawable.artist,
        isCircular = true,
    )

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
        contentPadding = spotifyMenuContentPadding(),
    ) {
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            NewActionGrid(
                actions = buildList {
                    add(
                        NewAction(
                            icon = { MenuActionIcon(R.drawable.artist) },
                            text = stringResource(R.string.view_artist),
                            onClick = {
                                onDismiss()
                                onOpen()
                            },
                        ),
                    )
                    if (artist.id.isNotBlank()) {
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.download) },
                                text = stringResource(R.string.action_download),
                                onClick = {
                                    downloadLauncher.open(
                                        scope = scope,
                                        jobId = spotifyArtistTopTracksDownloadJobId(artist.id),
                                        name = artist.name,
                                        loadSeeds = { loadSpotifyArtistTopSeeds(artist.id) },
                                        onLoadFailed = {
                                            Toast.makeText(context, "Não foi possível carregar as faixas do artista", Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                },
                            ),
                        )
                        add(
                            NewAction(
                                icon = { MenuActionIcon(R.drawable.ic_share) },
                                text = stringResource(R.string.share),
                                onClick = {
                                    onDismiss()
                                    shareUrl(context, "https://open.spotify.com/artist/${artist.id}")
                                },
                            ),
                        )
                    }
                    addAll(collectionActions)
                },
            )
        }
    }
}

@Composable
private fun SpotifyMenuHeader(
    title: String,
    subtitle: String?,
    thumbnailUrl: String?,
    placeholderIconRes: Int,
    isCircular: Boolean = false,
    trailingContent: @Composable () -> Unit = {},
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        ListItem(
            title = title,
            subtitle = subtitle,
            thumbnailContent = {
                ItemThumbnail(
                    thumbnailUrl = thumbnailUrl?.resize(200, 200),
                    isActive = false,
                    isPlaying = false,
                    shape = if (isCircular) CircleShape else RoundedCornerShape(ThumbnailCornerRadius),
                    placeholderIconRes = placeholderIconRes,
                    modifier = Modifier.size(ListThumbnailSize),
                )
            },
            trailingContent = { trailingContent() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        )
    }
}

@Composable
private fun MenuActionIcon(resId: Int) {
    Icon(
        painter = painterResource(resId),
        contentDescription = null,
        modifier = Modifier.size(28.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun spotifyMenuContentPadding(): PaddingValues =
    PaddingValues(
        start = 0.dp,
        top = 0.dp,
        end = 0.dp,
        bottom = 8.dp + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding(),
    )

private fun shareUrl(context: Context, url: String) {
    val intent = Intent().apply {
        action = Intent.ACTION_SEND
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    context.startActivity(Intent.createChooser(intent, null))
}
