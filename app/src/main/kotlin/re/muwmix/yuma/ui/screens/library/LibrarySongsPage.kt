/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.LibrarySongSortDescendingKey
import re.muwmix.yuma.constants.LibrarySongSortTypeKey
import re.muwmix.yuma.constants.SongSortType
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.QobuzDownloadLibrary
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.utils.rememberEnumPreference
import re.muwmix.yuma.utils.rememberPreference

/** Tudo que é do usuário: salvo, curtido, baixado ou achado no aparelho, cada música uma vez. */
internal fun librarySongs(
    database: MusicDatabase,
    qobuzDownloads: QobuzDownloadLibrary,
    downloadUtil: DownloadUtil,
): Flow<List<Song>> =
    combine(
        database.librarySongs(),
        qobuzDownloads.observe(),
        downloadUtil.completedDownloadIds,
    ) { songs, files, youtubeIds ->
        val downloadedIds = files.mapTo(HashSet(youtubeIds)) { it.songId }
        songs.filter { it.belongsToLibrary(downloadedIds) }.withoutFileCopies()
    }

@HiltViewModel
internal class LibrarySongsViewModel
    @Inject
    constructor(
        database: MusicDatabase,
        qobuzDownloads: QobuzDownloadLibrary,
        downloadUtil: DownloadUtil,
    ) : ViewModel() {
        /** Nulo enquanto o banco não respondeu, para a tela não piscar "vazia". */
        val songs: StateFlow<List<Song>?> =
            librarySongs(database, qobuzDownloads, downloadUtil)
                .flowOn(Dispatchers.IO)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

/** Página "Músicas": tudo que foi salvo, curtido, baixado ou achado no aparelho. */
@Composable
internal fun LibrarySongsPage(
    navController: NavController,
    query: String,
    scrollSignal: Int,
    viewModel: LibrarySongsViewModel = hiltViewModel(),
) {
    val allSongs by viewModel.songs.collectAsStateWithLifecycle()
    val connection = LocalPlayerConnection.current
    val actions = rememberLibraryActions(navController)
    val nowPlaying = rememberLibraryNowPlaying()
    val gridState = rememberLazyGridState()
    ScrollToTopEffect(scrollSignal, gridState)

    var sortType by rememberEnumPreference(LibrarySongSortTypeKey, SongSortType.CREATE_DATE)
    var isDescending by rememberPreference(LibrarySongSortDescendingKey, true)
    val songs by produceState<List<Song>?>(null, allSongs, sortType, isDescending, query) {
        value = allSongs?.let { withContext(Dispatchers.Default) { orderedLibrarySongs(it, sortType, isDescending, query) } }
    }
    val shown = songs ?: return
    val playFrom = rememberSongListPlayer(shown)
    val title = stringResource(R.string.songs)

    LibraryGrid(isGridView = false, state = gridState) { layout ->
        wideItem("library_controls", layout) {
            LibraryControls(
                sortLabel = sortType.label(),
                options =
                    SongSortType.entries.map { option ->
                        LibrarySortOption(option.label(), option == sortType) {
                            sortType = option
                            isDescending = option == SongSortType.CREATE_DATE || option == SongSortType.PLAY_TIME
                        }
                    },
                margin = layout.margin,
            ) {
                LibrarySortDirectionButton(isDescending) { isDescending = it }
                if (shown.isNotEmpty()) {
                    LibraryToolButton(
                        iconRes = R.drawable.shuffle,
                        label = stringResource(R.string.shuffle),
                        onClick = {
                            connection?.playQueue(ListQueue(title = title, items = shown.shuffled().map { it.toMediaItem() }))
                        },
                    )
                    LibraryToolButton(
                        iconRes = R.drawable.play,
                        label = stringResource(R.string.play_all),
                        onClick = { playFrom(0) },
                        isOn = true,
                    )
                }
            }
        }
        itemsIndexed(
            shown,
            key = { _, song -> song.id },
            contentType = { _, _ -> CONTENT_TYPE_SONG },
        ) { index, song ->
            LibrarySongRow(song, layout, nowPlaying, actions) { playFrom(index) }
        }
        if (shown.isEmpty()) {
            emptyItem(
                layout = layout,
                query = query,
                iconRes = R.drawable.music_note,
                titleRes = R.string.library_songs_empty_title,
                detailRes = R.string.library_songs_empty_detail,
            )
        }
    }
}

@Composable
private fun SongSortType.label(): String =
    stringResource(
        when (this) {
            SongSortType.CREATE_DATE -> R.string.library_sort_added
            SongSortType.NAME -> R.string.sort_by_name
            SongSortType.ARTIST -> R.string.sort_artist
            SongSortType.PLAY_TIME -> R.string.play_time
        },
    )

@Composable
internal fun LibrarySongRow(
    song: Song,
    layout: LibraryLayout,
    nowPlaying: LibraryNowPlaying,
    actions: LibraryActions,
    onClick: () -> Unit,
) {
    val isActive = song.id == nowPlaying.songId
    YumaTrackRow(
        song = song,
        onClick = onClick,
        onLongClick = { actions.showSongMenu(song) },
        onMenuClick = { actions.showSongMenu(song) },
        isActive = isActive,
        isPlaying = isActive && nowPlaying.isPlaying,
        // A linha já tem 16 dp de margem própria; em telas largas a página pede 24 dp.
        modifier = Modifier.padding(horizontal = (layout.margin - 16.dp).coerceAtLeast(0.dp)),
    )
}

/** Músicas que batem com a busca: primeiro pelo nome, depois as achadas pelo artista ou pelo álbum. */
@Composable
internal fun rememberFoundSongs(query: String, viewModel: LibrarySongsViewModel = hiltViewModel()): List<Song> {
    val allSongs by viewModel.songs.collectAsStateWithLifecycle()
    val found by produceState(emptyList<Song>(), allSongs, query) {
        value =
            withContext(Dispatchers.Default) {
                orderedLibrarySongs(allSongs.orEmpty(), SongSortType.NAME, isDescending = false, query = query)
                    .sortedByDescending { matchesPlaylistQuery(it.song.title, query) }
            }
    }
    return found
}

/** Toca a lista mostrada a partir da posição; tocar na faixa atual pausa ou continua. */
@Composable
internal fun rememberSongListPlayer(songs: List<Song>): (Int) -> Unit {
    val connection = LocalPlayerConnection.current
    val title = stringResource(R.string.songs)
    return { index ->
        val song = songs.getOrNull(index)
        when {
            connection == null || song == null -> Unit
            song.id == connection.mediaMetadata.value?.id -> connection.player.togglePlayPause()
            else ->
                connection.playQueue(
                    ListQueue(title = title, items = songs.map { it.toMediaItem() }, startIndex = index),
                )
        }
    }
}
