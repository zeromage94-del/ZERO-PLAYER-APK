/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.menu.youtube.song

import android.content.Context
import android.widget.Toast
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.utils.hasYouTubeLoginCookie
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.resolvers.isNetworkConnectionFailure
import re.muwmix.yuma.ui.component.BottomSheetPageState
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.MenuSurfaceSection
import re.muwmix.yuma.ui.component.NewMenuItem
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.main.LocalSnackbarHostState
import re.muwmix.yuma.ui.main.LocalSyncUtils
import re.muwmix.yuma.ui.utils.ShowMediaInfoContent
import re.muwmix.yuma.ui.utils.showDislikeUndoSnackbar
import java.time.LocalDateTime

@Composable
internal fun YouTubeSongLibrarySection(
    song: SongItem,
    librarySong: Song?,
    database: MusicDatabase,
    coroutineScope: CoroutineScope,
    context: Context,
) {
    val menuState = LocalMenuState.current
    val playerConnection = LocalPlayerConnection.current
    val syncUtils = LocalSyncUtils.current
    val snackbarHostState = LocalSnackbarHostState.current
    val fallbackScope = rememberCoroutineScope()
    val snackbarScope = playerConnection?.scope ?: fallbackScope
    val dislikedIds by (playerConnection?.dislikedIds ?: remember { MutableStateFlow<Set<String>>(emptySet()) }).collectAsStateWithLifecycle()
    val isDisliked = song.id in dislikedIds
    val dislikedTrackText = stringResource(R.string.disliked_track)
    val undoText = stringResource(R.string.undo)

    val sectionCount = 2
    MenuSurfaceSection {
        NewMenuItem(
            headlineContent = {
                Text(
                    text =
                        if (librarySong?.song?.inLibrary != null) {
                            stringResource(R.string.remove_from_library)
                        } else {
                            stringResource(R.string.add_to_library)
                        },
                )
            },
            leadingContent = {
                Icon(
                    painter =
                        painterResource(
                            if (librarySong?.song?.inLibrary != null) {
                                R.drawable.library_add_check
                            } else {
                                R.drawable.library_add
                            },
                        ),
                    contentDescription = null,
                )
            },
            onClick = {
                coroutineScope.launch(Dispatchers.IO) {
                    val shouldAdd = librarySong?.song?.inLibrary == null
                    // Sem conta não há onde curtir: a música entra só na biblioteca deste aparelho.
                    val isSignedIn = hasYouTubeLoginCookie(YouTube.cookie)
                    val failure = if (isSignedIn) YouTube.likeVideo(song.id, shouldAdd).exceptionOrNull() else null
                    if (failure != null) {
                        val message = if (failure.isNetworkConnectionFailure()) R.string.error_no_internet else R.string.error_unknown
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, context.getString(message), Toast.LENGTH_SHORT).show()
                        }
                        return@launch
                    }

                    val now = LocalDateTime.now()
                    database.withTransaction {
                        val base = librarySong?.song ?: song.toMediaMetadata().toSongEntity()
                        if (librarySong == null) {
                            insert(song.toMediaMetadata())
                        }
                        update(
                            if (isSignedIn) {
                                base.copy(
                                    liked = shouldAdd,
                                    likedYtm = shouldAdd,
                                    likedDate = if (shouldAdd) now else null,
                                    inLibrary = if (shouldAdd) now else null,
                                )
                            } else {
                                base.toggleLibrary()
                            },
                        )
                    }
                }
            },
            index = 0,
            count = sectionCount,
        )

        NewMenuItem(
            headlineContent = {
                Text(
                    text =
                        stringResource(
                            if (isDisliked) R.string.remove_dislike else R.string.dislike,
                        ),
                )
            },
            leadingContent = {
                Icon(
                    painter = painterResource(if (isDisliked) R.drawable.thumb_down_filled else R.drawable.thumb_down),
                    contentDescription = null,
                )
            },
            onClick = {
                val targetDisliked = !isDisliked
                if (playerConnection != null) {
                    playerConnection.setDislike(song.id, targetDisliked)
                } else {
                    syncUtils.dislikeSong(song.id, targetDisliked)
                }
                menuState.dismiss()
                if (targetDisliked) {
                    showDislikeUndoSnackbar(
                        scope = snackbarScope,
                        snackbarHostState = snackbarHostState,
                        message = dislikedTrackText,
                        undoLabel = undoText,
                        onUndo = {
                            if (playerConnection != null) {
                                playerConnection.setDislike(song.id, false)
                            } else {
                                syncUtils.dislikeSong(song.id, false)
                            }
                        },
                    )
                }
            },
            index = 1,
            count = sectionCount,
        )
    }
}

@Composable
internal fun YouTubeSongDetailsSection(
    songId: String,
    bottomSheetPageState: BottomSheetPageState,
    onDismiss: () -> Unit,
) {
    val menuState = LocalMenuState.current
    MenuSurfaceSection {
        NewMenuItem(
            headlineContent = { Text(text = stringResource(R.string.details)) },
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.ic_about),
                    contentDescription = null,
                )
            },
            onClick = {
                menuState.show {
                    ShowMediaInfoContent(
                        videoId = songId,
                        onDismiss = { menuState.dismiss() },
                    )
                }
            },
            index = 0,
            count = 1,
        )
    }
}
