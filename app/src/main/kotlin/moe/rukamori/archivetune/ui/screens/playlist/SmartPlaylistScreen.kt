package moe.rukamori.archivetune.ui.screens.playlist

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.library.SmartPlaylistEngine
import moe.rukamori.archivetune.library.SmartPlaylistPreset
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.EmptyPlaceholder
import moe.rukamori.archivetune.ui.component.YumaCollapsingScaffold
import moe.rukamori.archivetune.ui.component.YumaTrackRow
import moe.rukamori.archivetune.ui.component.rememberCollapseProgress
import moe.rukamori.archivetune.ui.main.LocalDatabase
import moe.rukamori.archivetune.ui.main.LocalPlayerConnection
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.R

@Composable
fun SmartPlaylistScreen(
    navController: NavController,
    presetId: String,
) {
    val preset = remember(presetId) { SmartPlaylistPreset.fromId(presetId) }
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val allSongs by database.allSongs().collectAsState(initial = emptyList())
    var formatsMap by remember { mutableStateOf<Map<String, FormatEntity>>(emptyMap()) }

    LaunchedEffect(allSongs) {
        formatsMap = withContext(Dispatchers.IO) {
            val map = HashMap<String, FormatEntity>(allSongs.size)
            for (s in allSongs) {
                database.format(s.id).firstOrNull()?.let { map[s.id] = it }
            }
            map
        }
    }

    val songs = remember(preset, allSongs, formatsMap) {
        SmartPlaylistEngine.evaluate(preset, allSongs, formatsMap)
    }

    val listState = rememberLazyListState()
    val collapseProgress = rememberCollapseProgress(listState)

    YumaCollapsingScaffold(
        title = preset.title,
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
                text = "Nenhuma faixa corresponde a \"${preset.title}\" ainda.",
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
                            text = "${preset.subtitle} · ${songs.size} faixa(s)",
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
                                            title = preset.title,
                                            items = songs.map { it.toMediaItem() },
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Tocar")
                            }
                            FilledTonalButton(
                                onClick = {
                                    playerConnection?.playQueue(
                                        ListQueue(
                                            title = preset.title,
                                            items = songs.shuffled().map { it.toMediaItem() },
                                        ),
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Aleatório")
                            }
                        }
                    }
                }

                itemsIndexed(songs, key = { _, item -> item.id }) { index, song ->
                    YumaTrackRow(
                        song = song,
                        onClick = {
                            playerConnection?.playQueue(
                                ListQueue(
                                    title = preset.title,
                                    items = songs.map { it.toMediaItem() },
                                    startIndex = index,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}
