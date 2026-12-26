package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.library.SmartPlaylistEngine
import re.muwmix.yuma.library.SmartPlaylistPreset
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.EmptyPlaceholder
import re.muwmix.yuma.ui.component.YumaCollapsingScaffold
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.rememberCollapseProgress
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadedTrackCatalogEntryPoint
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.extensions.togglePlayPause

/** The download catalog answers whether a downloaded song's file is still on the device. */
private class CatalogDeviceFiles(private val tracks: DownloadedTracks) : SmartPlaylistEngine.DeviceFiles {
    private fun Song.find() =
        tracks.find(
            title = song.title,
            artist = artists.joinToString { it.name },
            durationSec = song.duration.takeIf { it > 0 },
            album = song.albumName,
        )

    // Without the duration the catalog cannot be sure, so a name match still counts as present.
    override fun isOnDevice(song: Song): Boolean =
        song.find() != null || tracks.mayHave(song.song.title, song.artists.joinToString { it.name })

    override fun isFlacOnDevice(song: Song): Boolean = song.find()?.codec == "flac"
}

@Composable
fun SmartPlaylistScreen(
    navController: NavController,
    presetId: String,
) {
    val preset = remember(presetId) { SmartPlaylistPreset.fromId(presetId) }
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val allSongs by database.allSongs().collectAsStateWithLifecycle(initialValue = emptyList())
    val allFormats by database.allFormats().collectAsStateWithLifecycle(initialValue = emptyList())

    val context = LocalContext.current
    val catalog = remember(context) {
        EntryPointAccessors
            .fromApplication(context.applicationContext, DownloadedTrackCatalogEntryPoint::class.java)
            .downloadedTrackCatalog()
    }
    LaunchedEffect(catalog) {
        if (catalog.tracks.value == null) catalog.refresh()
    }
    val deviceTracks by catalog.tracks.collectAsStateWithLifecycle()
    val deviceFiles = remember(deviceTracks) { deviceTracks?.let(::CatalogDeviceFiles) }

    val songs by produceState(initialValue = emptyList<Song>(), preset, allSongs, allFormats, deviceFiles) {
        value = withContext(Dispatchers.Default) {
            val formatsMap = allFormats.associateBy { it.id }
            SmartPlaylistEngine.evaluate(preset, allSongs, formatsMap, deviceFiles = deviceFiles)
        }
    }
    val isPlaying by (playerConnection?.isPlaying ?: remember { MutableStateFlow(false) }).collectAsStateWithLifecycle()
    val mediaMetadata by (playerConnection?.mediaMetadata ?: remember { MutableStateFlow<re.muwmix.yuma.models.MediaMetadata?>(null) }).collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    val collapseProgress = rememberCollapseProgress(listState)
    val presetTitle = stringResource(preset.titleRes)
    val presetSubtitle = stringResource(preset.subtitleRes)

    YumaCollapsingScaffold(
        title = presetTitle,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        onBack = navController::navigateUp,
        onBackLongClick = navController::backToMain,
        progressProvider = { collapseProgress.value },
    ) { innerPadding ->
        if (songs.isEmpty()) {
            EmptyPlaceholder(
                icon = R.drawable.music_note,
                text = stringResource(R.string.smart_playlist_empty, presetTitle),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 120.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "smart_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "$presetSubtitle · ${pluralStringResource(R.plurals.n_song, songs.size, songs.size)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    playerConnection?.playQueue(
                                        ListQueue(
                                            title = presetTitle,
                                            items = songs.map { it.toMediaItem() },
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.play))
                            }
                            FilledTonalButton(
                                onClick = {
                                    playerConnection?.playQueue(
                                        ListQueue(
                                            title = presetTitle,
                                            items = songs.shuffled().map { it.toMediaItem() },
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.shuffle))
                            }
                        }
                    }
                }

                itemsIndexed(songs, key = { index, item -> "${item.id}_$index" }) { index, song ->
                    val isActive = song.song.id == mediaMetadata?.id
                    YumaTrackRow(
                        song = song,
                        isActive = isActive,
                        isPlaying = isActive && isPlaying,
                        onClick = {
                            if (isActive) {
                                playerConnection?.player?.togglePlayPause()
                            } else {
                                // Snapshot of what the user sees now: the list may reorder while a song plays.
                                val snapshot = songs
                                playerConnection?.playQueue(
                                    ListQueue(
                                        title = presetTitle,
                                        items = snapshot.map { it.toMediaItem() },
                                        startIndex = index.coerceIn(snapshot.indices),
                                    ),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}
