package re.muwmix.yuma.ui.screens.playlist

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceAtLeast
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadedTrackCatalogEntryPoint
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.library.SmartPlaylistEngine
import re.muwmix.yuma.library.SmartPlaylistPreset
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.YumaTrackRow
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionHeader
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionScreen
import re.muwmix.yuma.ui.screens.collection.ZeroCollectionTopBar
import re.muwmix.yuma.ui.screens.collection.collectionDuration
import re.muwmix.yuma.ui.screens.collection.mosaicCovers
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.joinByBullet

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
    val presetTitle = stringResource(preset.titleRes)

    fun play(items: List<Song>) {
        playerConnection?.playQueue(ListQueue(title = presetTitle, items = items.map { it.toMediaItem() }))
    }

    ZeroCollectionScreen(
        title = presetTitle,
        cover = songs.firstOrNull()?.song?.thumbnailUrl,
        listState = listState,
        isHeaderShown = true,
        itemsBeforeTracks = 1,
        topBar = { scrollProgress ->
            ZeroCollectionTopBar(
                title = presetTitle,
                scrollProgress = scrollProgress,
                onBack = { navController.navigateUp() },
                onBackToMain = { navController.backToMain() },
            )
        },
    ) {
        item(key = "smart_header") {
            ZeroCollectionHeader(
                title = presetTitle,
                metadata =
                    joinByBullet(
                        pluralStringResource(R.plurals.n_song, songs.size, songs.size),
                        collectionDuration(songs.sumOf { it.song.duration.coerceAtLeast(0) }),
                    ),
                covers = remember(songs) { mosaicCovers(songs.map { it.song.thumbnailUrl }) },
                description = stringResource(preset.subtitleRes),
                onPlay = { play(songs) }.takeIf { songs.isNotEmpty() },
                onShuffle = { play(songs.shuffled()) }.takeIf { songs.isNotEmpty() },
            )
        }

        if (songs.isEmpty()) {
            item(key = "empty") { ZeroStatePanel(title = stringResource(R.string.smart_playlist_empty, presetTitle), iconRes = R.drawable.queue_music) }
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
