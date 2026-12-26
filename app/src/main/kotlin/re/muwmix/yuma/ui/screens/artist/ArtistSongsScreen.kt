/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.ArtistSongSortDescendingKey
import re.muwmix.yuma.constants.ArtistSongSortType
import re.muwmix.yuma.constants.ArtistSongSortTypeKey
import re.muwmix.yuma.constants.CONTENT_TYPE_HEADER
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.HideOnScrollFAB
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.YumaSortHeader
import re.muwmix.yuma.ui.component.asScrollContract
import re.muwmix.yuma.ui.haptics.rememberYumaHaptics
import re.muwmix.yuma.ui.menu.SongMenu
import re.muwmix.yuma.ui.scaffold.HeaderHazeBackdrop
import re.muwmix.yuma.ui.scaffold.rememberHeaderScrollProgress
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.ui.screens.library.ArtistSongsViewModel
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.ui.screens.playlist.download.DownloadAllButton
import re.muwmix.yuma.ui.screens.playlist.download.DownloadAllPanel
import re.muwmix.yuma.ui.screens.playlist.download.artistSongsDownloadJobId

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ArtistSongsScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: ArtistSongsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val menuState = LocalMenuState.current
    val haptics = rememberYumaHaptics()
    val playerConnection = LocalPlayerConnection.current ?: return
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    val (sortType, onSortTypeChange) =
        rememberEnumPreference(
            ArtistSongSortTypeKey,
            ArtistSongSortType.CREATE_DATE,
        )
    val (sortDescending, onSortDescendingChange) =
        rememberPreference(
            ArtistSongSortDescendingKey,
            true,
        )
    val hideExplicit by rememberPreference(key = HideExplicitKey, defaultValue = false)
    val artist by viewModel.artist.collectAsStateWithLifecycle()
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    val headerProgress = rememberHeaderScrollProgress(
        lazyListState = lazyListState,
        hasCollapsibleHeader = false,
        standardThreshold = 48.dp,
    )
    val fabHazeState = remember { HazeState() }

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = lazyListState,
            contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
            modifier = Modifier.hazeSource(fabHazeState),
        ) {
            item(key = "download_panel") {
                DownloadAllPanel(artistSongsDownloadJobId(viewModel.artistId))
            }

            item(
                key = "header",
                contentType = CONTENT_TYPE_HEADER,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    YumaSortHeader(
                        sortType = sortType,
                        sortDescending = sortDescending,
                        onSortTypeChange = onSortTypeChange,
                        onSortDescendingChange = onSortDescendingChange,
                        sortTypeText = { sortType ->
                            when (sortType) {
                                ArtistSongSortType.CREATE_DATE -> R.string.sort_by_create_date
                                ArtistSongSortType.NAME -> R.string.sort_by_name
                                ArtistSongSortType.PLAY_TIME -> R.string.sort_by_play_time
                            }
                        },
                    )

                    Spacer(Modifier.weight(1f))

                    Text(
                        text = pluralStringResource(R.plurals.n_song, songs.size, songs.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            itemsIndexed(
                items = songs,
                key = { index, item -> "${item.id}_$index" },
            ) { index, song ->
                YumaTrackRow(
                    song = song,
                    onClick = {
                        if (song.id == mediaMetadata?.id) {
                            playerConnection.player.togglePlayPause()
                        } else {
                            playerConnection.playQueue(
                                ListQueue(
                                    title = resources.getString(R.string.queue_all_songs),
                                    items = songs.map { it.toMediaItem() },
                                    startIndex = index,
                                ),
                            )
                        }
                    },
                    onLongClick = {
                        haptics.longPress()
                        menuState.show {
                            SongMenu(
                                originalSong = song,
                                navController = navController,
                                onDismiss = menuState::dismiss,
                            )
                        }
                    },
                    onMenuClick = {
                        menuState.show {
                            SongMenu(
                                originalSong = song,
                                navController = navController,
                                onDismiss = menuState::dismiss,
                            )
                        }
                    },
                    showInLibraryIcon = true,
                    isActive = song.id == mediaMetadata?.id,
                    isPlaying = isPlaying,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .animateItem(),
                )
            }
        }

        HeaderHazeBackdrop(
            progress = headerProgress,
            hasCollapsibleHeader = false,
            hazeState = fabHazeState,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        TopAppBar(
            title = { Text(artist?.artist?.name.orEmpty()) },
            navigationIcon = {
                TopAppBarBackButton(navController = navController)
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
            ),
            scrollBehavior = scrollBehavior,
            actions = {
                if (songs.isNotEmpty()) {
                    DownloadAllButton(
                        jobId = artistSongsDownloadJobId(viewModel.artistId),
                        name = artist?.artist?.name.orEmpty(),
                        shownIds = remember(songs) { songs.map { it.id } },
                        loadSeeds = { songs.map { DownloadTrackSeed.of(it) } },
                    )
                }
            },
        )

        HideOnScrollFAB(
            scrollContract = lazyListState.asScrollContract(),
            icon = R.drawable.shuffle,
            label = resources.getString(R.string.shuffle),
            hazeState = fabHazeState,
            onClick = {
                playerConnection.playQueue(
                    ListQueue(
                        title = artist?.artist?.name,
                        items = songs.shuffled().map { it.toMediaItem() },
                    ),
                )
            },
        )
    }
}
