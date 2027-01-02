/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.InnerTubeCookieKey
import re.muwmix.yuma.constants.ListThumbnailSize
import re.muwmix.yuma.constants.ThumbnailCornerRadius
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.innertube.utils.hasYouTubeLoginCookie
import re.muwmix.yuma.models.PlaylistSource
import re.muwmix.yuma.models.playlistSource
import re.muwmix.yuma.playlistcopy.CopyFailure
import re.muwmix.yuma.playlistcopy.CopyFailureReason
import re.muwmix.yuma.playlistcopy.PlaylistCopyDestination
import re.muwmix.yuma.playlistcopy.PlaylistCopyRequest
import re.muwmix.yuma.playlistcopy.PlaylistCopySource
import re.muwmix.yuma.playlistcopy.PlaylistCopyStage
import re.muwmix.yuma.playlistcopy.PlaylistCopyState
import re.muwmix.yuma.playlistcopy.PlaylistCopyViewModel
import re.muwmix.yuma.ui.component.DefaultDialog
import re.muwmix.yuma.ui.component.PlaylistListItem
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.menu.addtoplaylist.playlistsForAddToPlaylist
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.ui.theme.zeroShape

private const val MAX_LISTED_FAILURES = 5

@Composable
fun PlaylistCopyDialog(
    source: PlaylistCopySource,
    onDismiss: () -> Unit,
    viewModel: PlaylistCopyViewModel = hiltViewModel(),
) {
    val manager = viewModel.manager
    val state by manager.state.collectAsStateWithLifecycle()
    val database = LocalDatabase.current
    val playlists by database.playlistsByCreateDateAsc().collectAsStateWithLifecycle(initialValue = emptyList())
    val (cookie) = rememberPreference(InnerTubeCookieKey, "")
    val isLoggedIn = remember(cookie) { hasYouTubeLoginCookie(cookie) }
    val targets = remember(playlists, isLoggedIn, source) { copyTargets(playlists, isLoggedIn, source) }
    val editableCopy =
        (source as? PlaylistCopySource.Spotify)?.let { spotify ->
            playlists.firstOrNull { it.playlist.spotifySourceId == spotify.playlistId }
        }


    LaunchedEffect(Unit) {
        if (manager.state.value is PlaylistCopyState.Success || manager.state.value is PlaylistCopyState.Failure) {
            manager.dismiss()
        }
    }

    val close = {
        manager.dismiss()
        onDismiss()
    }

    DefaultDialog(
        onDismiss = close,
        title = { Text(stringResource(R.string.copy_to_playlist)) },
        contentScrollable = true,
        buttons = {
            when (val current = state) {
                is PlaylistCopyState.Success -> {
                    if (current.result.failed.any { it.reason != CopyFailureReason.LOCAL_FILE }) {
                        TextButton(onClick = manager::retry) { Text(stringResource(R.string.copy_retry_missing)) }
                    }
                    TextButton(onClick = close) { Text(stringResource(R.string.close_dialog)) }
                }
                is PlaylistCopyState.Failure -> {
                    TextButton(onClick = manager::retry) { Text(stringResource(R.string.retry)) }
                    TextButton(onClick = close) { Text(stringResource(R.string.close_dialog)) }
                }
                is PlaylistCopyState.Running, PlaylistCopyState.Idle ->
                    TextButton(onClick = close) { Text(stringResource(R.string.cancel_button)) }
            }
        },
    ) {
        when (val current = state) {
            PlaylistCopyState.Idle -> {
                Text(stringResource(R.string.copy_choose_target), modifier = Modifier.fillMaxWidth())
                if (source is PlaylistCopySource.Spotify) {
                    NewPlaylistRow(
                        label =
                            stringResource(
                                if (editableCopy == null) R.string.make_editable_copy else R.string.update_editable_copy,
                            ),
                        supporting = stringResource(R.string.editable_copy_description),
                    ) { manager.startEditableCopy(source) }
                }
                NewPlaylistRow(stringResource(R.string.copy_new_personal)) {
                    manager.start(PlaylistCopyRequest(source, PlaylistCopyDestination.NewPersonal(source.name)))
                }
                if (isLoggedIn) {
                    NewPlaylistRow(stringResource(R.string.copy_new_youtube)) {
                        manager.start(PlaylistCopyRequest(source, PlaylistCopyDestination.NewYouTube(source.name)))
                    }
                }
                targets.forEach { target ->
                    PlaylistListItem(
                        playlist = target,
                        badges = {
                            Text(
                                text = target.playlist.sourceLabel(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    manager.start(PlaylistCopyRequest(source, PlaylistCopyDestination.Existing(target.id)))
                                },
                    )
                }
            }
            is PlaylistCopyState.Running -> {
                CircularWavyProgressIndicator()
                val progress = current.progress
                Text(
                    text =
                        when (progress.stage) {
                            PlaylistCopyStage.READING -> stringResource(R.string.copy_reading)
                            PlaylistCopyStage.MATCHING -> stringResource(R.string.copy_matching, progress.completed, progress.total)
                            PlaylistCopyStage.WRITING -> stringResource(R.string.copy_writing)
                        },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            is PlaylistCopyState.Success -> {
                Text(pluralStringResource(R.plurals.copy_complete, current.result.added, current.result.added))
                FailureList(current.result.failed)
            }
            is PlaylistCopyState.Failure -> {
                Text(stringResource(R.string.copy_failed))
                FailureList(current.failed)
            }
        }
    }
}

internal fun PlaylistEntity.toCopySource(): PlaylistCopySource =
    when (playlistSource()) {
        PlaylistSource.SPOTIFY -> PlaylistCopySource.Spotify(spotifyId.orEmpty(), name, thumbnailUrl)
        PlaylistSource.YOUTUBE -> PlaylistCopySource.YouTube(browseId.orEmpty(), name, thumbnailUrl)
        PlaylistSource.PERSONAL -> PlaylistCopySource.Personal(id, name, thumbnailUrl)
    }

private val PlaylistCopySource.name: String
    get() =
        when (this) {
            is PlaylistCopySource.Spotify -> name
            is PlaylistCopySource.YouTube -> name
            is PlaylistCopySource.Personal -> name
        }

internal fun copyTargets(
    playlists: List<Playlist>,
    isLoggedIn: Boolean,
    source: PlaylistCopySource,
): List<Playlist> =
    playlistsForAddToPlaylist(playlists).filter { playlist ->
        val isSource =
            when (source) {
                is PlaylistCopySource.Personal -> playlist.id == source.playlistId
                is PlaylistCopySource.YouTube -> playlist.playlist.browseId == source.browseId
                is PlaylistCopySource.Spotify -> false
            }
        !isSource &&
            when (playlist.playlist.playlistSource()) {
                PlaylistSource.PERSONAL -> true
                PlaylistSource.YOUTUBE -> isLoggedIn && playlist.playlist.isEditable
                PlaylistSource.SPOTIFY -> false
            }
    }

@Composable
private fun PlaylistEntity.sourceLabel(): String =
    stringResource(
        when (playlistSource()) {
            PlaylistSource.SPOTIFY -> R.string.spotify_integration
            PlaylistSource.YOUTUBE -> R.string.youtube_synced
            PlaylistSource.PERSONAL -> R.string.personal_label
        },
    )

@Composable
private fun NewPlaylistRow(
    label: String,
    supporting: String? = null,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label, fontWeight = FontWeight.Medium) },
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(ListThumbnailSize)
                        .clip(zeroShape(ThumbnailCornerRadius))
                        .background(MaterialTheme.colorScheme.primaryContainer),
            ) {
                Icon(
                    painter = painterResource(R.drawable.add),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun FailureList(failed: List<CopyFailure>) {
    if (failed.isEmpty()) return
    Text(
        text = pluralStringResource(R.plurals.copy_missing, failed.size, failed.size),
        modifier = Modifier.padding(top = 8.dp),
    )
    failed.take(MAX_LISTED_FAILURES).forEach { failure ->
        val reason =
            stringResource(
                when (failure.reason) {
                    CopyFailureReason.NO_MATCH -> R.string.copy_reason_no_match
                    CopyFailureReason.SEARCH_FAILED -> R.string.copy_reason_search_failed
                    CopyFailureReason.LOCAL_FILE -> R.string.copy_reason_local_file
                },
            )
        Text(
            text = stringResource(R.string.copy_failure_item, failure.title, failure.artist, reason),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
        )
    }
}
