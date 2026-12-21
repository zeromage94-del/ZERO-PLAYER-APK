/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.download.PlaylistM3uExporter
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.spotify.SpotifyPlaylistPaging
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.spotifyAwareQueue
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.ui.screens.playlist.download.toSimpleAlbum
import timber.log.Timber
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp

/** Faixas completas de um álbum do Spotify, com a capa do álbum e o número da faixa preenchidos. */
suspend fun loadSpotifyAlbumTracks(albumId: String): List<SpotifyTrack> =
    withContext(Dispatchers.IO) {
        val album = Spotify.album(albumId).getOrNull() ?: return@withContext emptyList()
        val simpleAlbum = album.toSimpleAlbum()
        album.tracks?.items.orEmpty().mapIndexed { index, track ->
            val enriched = if (track.album == null) track.copy(album = simpleAlbum) else track
            enriched.copy(trackNumber = enriched.trackNumber ?: (index + 1))
        }
    }

/** Todas as faixas de uma playlist do Spotify; uma página com erro sobe como exceção. */
suspend fun loadSpotifyPlaylistTracks(playlistId: String): List<SpotifyTrack> =
    withContext(Dispatchers.IO) {
        SpotifyPlaylistPaging
            .readAll { offset, limit -> Spotify.playlistTracks(playlistId = playlistId, limit = limit, offset = offset).getOrThrow() }
            .mapNotNull { it.track }
            .distinctBy { it.id }
    }

/** As faixas mais tocadas de um artista do Spotify. */
suspend fun loadSpotifyArtistTopTracks(artistId: String): List<SpotifyTrack> =
    withContext(Dispatchers.IO) {
        Spotify.artistTopTracks(artistId).getOrNull()?.tracks.orEmpty().distinctBy { it.id }
    }

/** O que fazer com as faixas de um álbum, playlist ou artista do Spotify, a partir do menu. */
enum class SpotifyCollectionAction { PLAY, SHUFFLE, PLAY_NEXT, ADD_TO_QUEUE, EXPORT_M3U8 }

/**
 * Carrega as faixas e executa [action]: tocar/aleatório usam a mesma fila das telas do Spotify
 * ([spotifyAwareQueue], que resolve cada faixa na hora de tocar); "tocar a seguir"/"adicionar à fila"
 * entram como placeholders registrados; o .m3u8 aponta para as cópias offline já baixadas.
 */
fun runSpotifyCollectionAction(
    scope: CoroutineScope,
    context: Context,
    playerConnection: PlayerConnection?,
    title: String,
    action: SpotifyCollectionAction,
    loadTracks: suspend () -> List<SpotifyTrack>,
    onDone: () -> Unit,
) {
    scope.launch {
        val tracks =
            try {
                loadTracks()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Spotify collection load failed for %s", title)
                null
            }
        if (tracks.isNullOrEmpty()) {
            Toast.makeText(context, R.string.collection_load_failed, Toast.LENGTH_SHORT).show()
            return@launch
        }
        when (action) {
            SpotifyCollectionAction.EXPORT_M3U8 -> exportM3u8(context, title, tracks)
            else -> enqueue(playerConnection ?: return@launch, title, tracks, action)
        }
        onDone()
    }
}

private fun enqueue(
    playerConnection: PlayerConnection,
    title: String,
    tracks: List<SpotifyTrack>,
    action: SpotifyCollectionAction,
) {
    val ordered = if (action == SpotifyCollectionAction.SHUFFLE) tracks.shuffled() else tracks
    val items = ordered.mapNotNull { it.toPlaceholderMetadata() }
    if (items.isEmpty()) return
    when (action) {
        SpotifyCollectionAction.PLAY, SpotifyCollectionAction.SHUFFLE -> {
            val token = playerConnection.beginPlayQueueRequest()
            playerConnection.playQueueIfCurrent(spotifyAwareQueue(title = title, items = items), generation = token)
        }
        SpotifyCollectionAction.PLAY_NEXT -> {
            SpotifyPlaceholders.register(items)
            playerConnection.playNext(items.map { it.toMediaItem() })
        }
        SpotifyCollectionAction.ADD_TO_QUEUE -> {
            SpotifyPlaceholders.register(items)
            playerConnection.addToQueue(items.map { it.toMediaItem() })
        }
        SpotifyCollectionAction.EXPORT_M3U8 -> Unit
    }
}

/** Exporta o .m3u8 e avisa quantas faixas offline entraram; mesma mensagem da tela da playlist. */
suspend fun exportM3u8(context: Context, title: String, tracks: List<SpotifyTrack>) {
    val result =
        try {
            PlaylistM3uExporter.exportSpotifyPlaylist(context = context, playlistName = title, tracks = tracks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "m3u8 export failed for %s", title)
            null
        }
    val message =
        when {
            result == null -> context.getString(R.string.m3u8_export_failed)
            result.exportedCount > 0 ->
                context.getString(R.string.m3u8_exported, result.displayPath, result.exportedCount, result.totalTracks)
            else -> context.getString(R.string.m3u8_no_offline_tracks)
        }
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
}

fun copySpotifyLink(context: Context, url: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(url, url))
    Toast.makeText(context, R.string.link_copied, Toast.LENGTH_SHORT).show()
}

/**
 * Ações comuns a álbum, playlist e artista do Spotify, iguais às dos menus do YouTube Music:
 * tocar, aleatório, tocar a seguir, adicionar à fila, salvar/seguir, copiar link e exportar .m3u8.
 */
@androidx.compose.runtime.Composable
internal fun rememberSpotifyCollectionActions(
    title: String,
    webUrl: String?,
    libraryUri: String?,
    saveLabelRes: Int,
    loadTracks: suspend () -> List<SpotifyTrack>,
    onDismiss: () -> Unit,
): List<re.muwmix.yuma.ui.component.NewAction> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val playerConnection = re.muwmix.yuma.ui.main.LocalPlayerConnection.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun run(action: SpotifyCollectionAction) =
        runSpotifyCollectionAction(scope, context, playerConnection, title, action, loadTracks, onDismiss)

    val playLabel = androidx.compose.ui.res.stringResource(R.string.play)
    val shuffleLabel = androidx.compose.ui.res.stringResource(R.string.shuffle)
    val playNextLabel = androidx.compose.ui.res.stringResource(R.string.play_next)
    val addToQueueLabel = androidx.compose.ui.res.stringResource(R.string.add_to_queue)
    val saveLabel = androidx.compose.ui.res.stringResource(saveLabelRes)
    val copyLinkLabel = androidx.compose.ui.res.stringResource(R.string.copy_link)
    val exportLabel = androidx.compose.ui.res.stringResource(R.string.export_m3u8)

    return buildList {
        if (playerConnection != null) {
            add(collectionAction(R.drawable.play, playLabel) { run(SpotifyCollectionAction.PLAY) })
            add(collectionAction(R.drawable.shuffle, shuffleLabel) { run(SpotifyCollectionAction.SHUFFLE) })
            add(collectionAction(R.drawable.playlist_play, playNextLabel) { run(SpotifyCollectionAction.PLAY_NEXT) })
            add(collectionAction(R.drawable.queue_music, addToQueueLabel) { run(SpotifyCollectionAction.ADD_TO_QUEUE) })
        }
        if (libraryUri != null) {
            add(
                collectionAction(R.drawable.library_add, saveLabel) {
                    scope.launch {
                        val saved = re.muwmix.yuma.spotify.sync.SpotifyLibraryMutations.saveToLibrary(context, libraryUri)
                        Toast.makeText(
                            context,
                            if (saved) R.string.saved_to_spotify_library else R.string.save_to_spotify_failed,
                            Toast.LENGTH_SHORT,
                        ).show()
                        if (saved) onDismiss()
                    }
                },
            )
        }
        if (webUrl != null) {
            add(
                collectionAction(R.drawable.link, copyLinkLabel) {
                    copySpotifyLink(context, webUrl)
                    onDismiss()
                },
            )
        }
        add(collectionAction(R.drawable.share, exportLabel) { run(SpotifyCollectionAction.EXPORT_M3U8) })
    }
}

private fun collectionAction(iconRes: Int, label: String, onClick: () -> Unit) =
    re.muwmix.yuma.ui.component.NewAction(
        icon = {
            androidx.compose.material3.Icon(
                painter = androidx.compose.ui.res.painterResource(iconRes),
                contentDescription = null,
                modifier = androidx.compose.ui.Modifier.size(28.dp),
                tint = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        text = label,
        onClick = onClick,
    )

