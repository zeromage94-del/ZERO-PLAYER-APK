/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import re.muwmix.yuma.R
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.innertube.pages.ArtistPage
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.playback.queues.YouTubeQueue
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.menu.CollectionMenuAction
import re.muwmix.yuma.ui.menu.CollectionMenuActionList

@Composable
internal fun rememberArtistUiState(
    loadedArtistPage: ArtistPage?,
    libraryArtist: Artist?,
    loadedLibrarySongs: List<Song>,
    loadedLibraryAlbums: List<Album>,
    blockState: ArtistBlockState,
    showsLibrary: Boolean,
): ArtistUiState =
    remember(loadedArtistPage, libraryArtist, loadedLibrarySongs, loadedLibraryAlbums, blockState, showsLibrary) {
        val isBlocked = (blockState as? ArtistBlockState.Success)?.isBlocked == true
        ArtistUiState(
            artistPage =
                if (isBlocked) {
                    loadedArtistPage?.copy(
                        artist =
                            loadedArtistPage.artist.copy(
                                playEndpoint = null,
                                shuffleEndpoint = null,
                                radioEndpoint = null,
                            ),
                        sections = emptyList(),
                    )
                } else {
                    loadedArtistPage
                },
            libraryArtist = libraryArtist,
            librarySongs = loadedLibrarySongs.takeUnless { isBlocked }.orEmpty(),
            libraryAlbums = loadedLibraryAlbums.takeUnless { isBlocked }.orEmpty(),
            blockState = blockState,
            showsLibrary = showsLibrary,
        )
    }

@Composable
internal fun rememberArtistActions(
    uiState: ArtistUiState,
    playerConnection: PlayerConnection,
): ArtistActions {
    val database = LocalDatabase.current
    val unknownArtist = stringResource(R.string.unknown_artist)
    return remember(uiState, playerConnection, database, unknownArtist) {
        val title = uiState.name ?: unknownArtist
        val artist = uiState.artistPage?.artist
        ArtistActions(
            onPlay = artistPlayback(uiState, title, playerConnection, isShuffled = false),
            onShuffle = artistPlayback(uiState, title, playerConnection, isShuffled = true),
            onRadio = artist?.radioEndpoint?.let { endpoint -> { playerConnection.playQueue(YouTubeQueue(endpoint)) } },
            onFollow =
                if (uiState.isLocal || (artist == null && uiState.libraryArtist == null)) {
                    null
                } else {
                    { toggleArtistFollow(database, uiState) }
                },
        )
    }
}

/**
 * Tocar ou Aleatório. No YouTube Music usa o link do artista; sem link, ou se ele falhar, toca as principais
 * músicas que a página já trouxe. Nulo quando não há o que tocar.
 */
private fun artistPlayback(
    uiState: ArtistUiState,
    title: String,
    playerConnection: PlayerConnection,
    isShuffled: Boolean,
): (() -> Unit)? {
    if (uiState.showsLibrary) {
        val songs = uiState.librarySongs.ifEmpty { return null }
        return {
            val ordered = if (isShuffled) songs.shuffled() else songs
            playerConnection.playQueue(ListQueue(title = title, items = ordered.map { it.toMediaItem() }))
        }
    }
    val artist = uiState.artistPage?.artist
    val endpoint = if (isShuffled) artist?.shuffleEndpoint else artist?.playEndpoint ?: artist?.shuffleEndpoint
    val topSongs = uiState.topSongs
    if (endpoint == null && topSongs.isEmpty()) return null
    return {
        val items = (if (isShuffled) topSongs.shuffled() else topSongs).map { it.toMediaItem() }
        playerConnection.playQueue(
            if (endpoint != null) {
                YouTubeQueue(endpoint, fallbackItems = items, fallbackTitle = title)
            } else {
                ListQueue(title = title, items = items)
            },
        )
    }
}

private fun toggleArtistFollow(
    database: MusicDatabase,
    uiState: ArtistUiState,
) {
    val saved = uiState.libraryArtist?.artist
    val online = uiState.artistPage?.artist
    database.transaction {
        if (saved != null) {
            update(saved.toggleLike())
        } else if (online != null) {
            insert(
                ArtistEntity(
                    id = online.id,
                    name = online.title,
                    channelId = online.channelId,
                    thumbnailUrl = online.thumbnail,
                ).toggleLike(),
            )
        }
    }
}

@Composable
internal fun ArtistEffects(
    viewModel: ArtistViewModel,
    snackbarHostState: SnackbarHostState,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ArtistEvent.Share -> {
                    val shareIntent =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, event.link)
                        }
                    context.startActivity(Intent.createChooser(shareIntent, null))
                }

                is ArtistEvent.CopyLink -> {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(resources.getString(R.string.copy_link), event.link))
                    Toast.makeText(context, R.string.link_copied, Toast.LENGTH_SHORT).show()
                }

                is ArtistEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(resources.getString(event.messageRes))
                }
            }
        }
    }
}

/** "Mais opções" da página: rádio, sobre, compartilhar, copiar link e bloquear. */
@Composable
internal fun ArtistPageMenu(
    uiState: ArtistUiState,
    onRadio: (() -> Unit)?,
    onAbout: (() -> Unit)?,
    onAction: (ArtistAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val canBlock = uiState.blockState !is ArtistBlockState.Loading && !uiState.name.isNullOrBlank()

    @Composable
    fun action(
        @StringRes labelRes: Int,
        @DrawableRes iconRes: Int,
        onClick: () -> Unit,
    ) = CollectionMenuAction(
        label = stringResource(labelRes),
        iconRes = iconRes,
        onClick = {
            onDismiss()
            onClick()
        },
    )

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom))
            .padding(bottom = 8.dp),
    ) {
        CollectionMenuActionList(
            listOfNotNull(
                onRadio?.let { action(R.string.start_radio, R.drawable.radio, it) },
                onAbout?.let { action(R.string.about, R.drawable.ic_about, it) },
                action(R.string.share, R.drawable.ic_share) { onAction(ArtistAction.Share) },
                action(R.string.copy_link, R.drawable.copy) { onAction(ArtistAction.CopyLink) },
                if (canBlock) {
                    action(if (uiState.isBlocked) R.string.unblock_artist else R.string.block_artist, R.drawable.block) {
                        onAction(ArtistAction.ToggleBlock)
                    }
                } else {
                    null
                },
            ),
        )
    }
}
