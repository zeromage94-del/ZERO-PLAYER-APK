/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.playback.queue

import androidx.annotation.OptIn
import androidx.annotation.StringRes
import kotlin.coroutines.cancellation.CancellationException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarVoiceCommand
import re.muwmix.yuma.car.CarVoiceCommandParser
import re.muwmix.yuma.constants.AutoDownloadOnLikeKey
import re.muwmix.yuma.extensions.metadata
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.extensions.SilentHandler
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.playback.queues.Queue
import re.muwmix.yuma.utils.DislikeStore
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.SyncUtils
import re.muwmix.yuma.utils.get
import re.muwmix.yuma.utils.isLocalMediaId
import re.muwmix.yuma.utils.reportException
import timber.log.Timber

@OptIn(UnstableApi::class)
internal class QueueLibraryToggles(
    private val scope: CoroutineScope,
    private val ioScope: CoroutineScope,
    private val database: MusicDatabase,
    private val syncUtils: SyncUtils,
    private val dislikeStore: DislikeStore,
    private val dataStore: DataStore<Preferences>,
    private val delegate: Delegate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(
        scope: CoroutineScope,
        database: MusicDatabase,
        syncUtils: SyncUtils,
        dislikeStore: DislikeStore,
        dataStore: DataStore<Preferences>,
        delegate: Delegate,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        scope = scope,
        ioScope = scope,
        database = database,
        syncUtils = syncUtils,
        dislikeStore = dislikeStore,
        dataStore = dataStore,
        delegate = delegate,
        ioDispatcher = ioDispatcher,
    )

    interface Delegate {
        fun ensureScopesActive()
        suspend fun resolveVoiceMediaItems(query: String): List<MediaItem>
        fun playQueue(queue: Queue)
        fun playNextVoiceItems(items: List<MediaItem>) {}
        fun getCurrentSong(): Song?
        fun getCurrentMediaMetadata(): MediaMetadata?
        fun getCurrentMetadata(): MediaMetadata?
        fun getActiveQueue(): Queue
        fun downloadSong(song: SongEntity)
        fun downloadCurrentSongInFlac(): String? = null
        fun startRadioFromVoice() {}
        fun getCurrentTimeline(): Timeline
        fun getMediaItemCount(): Int
        fun getCurrentMediaItemIndex(): Int
        fun getMediaItemAt(index: Int): MediaItem
        fun getRepeatMode(): Int
        fun isShuffleModeEnabled(): Boolean
        fun seekToDefaultPosition(index: Int)
        fun setPlayWhenReady(playWhenReady: Boolean)
        fun getText(@StringRes id: Int, vararg args: Any): String
    }

    private val toggleLikeMutex = Mutex()

    fun playFromVoiceSearch(
        query: String,
        onFeedback: ((String) -> Unit)? = null,
    ) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        val parsed = CarVoiceCommandParser.parse(trimmed)
        if (parsed != null &&
            parsed !is CarVoiceCommand.PlayQuery &&
            parsed !is CarVoiceCommand.PlayPlaylist &&
            parsed !is CarVoiceCommand.PlayAlbum
        ) {
            when (parsed) {
                CarVoiceCommand.Pause -> {
                    delegate.setPlayWhenReady(false)
                    onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_paused))
                    return
                }
                CarVoiceCommand.Resume -> {
                    delegate.setPlayWhenReady(true)
                    onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_resumed))
                    return
                }
                CarVoiceCommand.Like -> {
                    toggleLike()
                    onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_liked))
                    return
                }
                CarVoiceCommand.StartRadio -> {
                    delegate.startRadioFromVoice()
                    onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_radio))
                    return
                }
                CarVoiceCommand.DownloadCurrent -> {
                    val status = delegate.downloadCurrentSongInFlac()
                    onFeedback?.invoke(status ?: delegate.getText(R.string.car_voice_feedback_nothing_to_download))
                    return
                }
                CarVoiceCommand.Next,
                CarVoiceCommand.Previous,
                CarVoiceCommand.ToggleShuffle,
                CarVoiceCommand.ShowPlaylists,
                -> return
                is CarVoiceCommand.PlayQuery,
                is CarVoiceCommand.PlayPlaylist,
                is CarVoiceCommand.PlayAlbum,
                -> Unit
            }
        }
        val playCmd = parsed as? CarVoiceCommand.PlayQuery
        val playlistCmd = parsed as? CarVoiceCommand.PlayPlaylist
        val albumCmd = parsed as? CarVoiceCommand.PlayAlbum
        val displayQuery = playCmd?.query ?: playlistCmd?.query ?: albumCmd?.query ?: trimmed
        delegate.ensureScopesActive()
        scope.launch(SilentHandler) {
            val mediaItems =
                withContext(ioDispatcher) {
                    delegate.resolveVoiceMediaItems(trimmed)
                }
            if (mediaItems.isEmpty()) {
                onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_not_found, displayQuery))
                return@launch
            }
            val first = mediaItems.first()
            val title = first.mediaMetadata.title?.toString().orEmpty().ifBlank { displayQuery }
            val artist = first.mediaMetadata.artist?.toString().orEmpty()
            val label = if (artist.isNotBlank()) "$title — $artist" else title
            val isLocal = first.mediaId.isLocalMediaId()
            if (playCmd?.playNext == true) {
                delegate.playNextVoiceItems(listOf(first))
                onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_queued, label))
            } else if (playlistCmd != null) {
                delegate.playQueue(ListQueue(title = playlistCmd.query, items = mediaItems))
                onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_playlist, playlistCmd.query, mediaItems.size))
            } else if (albumCmd != null) {
                delegate.playQueue(ListQueue(title = albumCmd.query, items = mediaItems))
                onFeedback?.invoke(delegate.getText(R.string.car_voice_feedback_album, albumCmd.query, mediaItems.size))
            } else {
                delegate.playQueue(ListQueue(items = mediaItems))
                val sourceTag = if (isLocal) "Download FLAC" else "YouTube"
                onFeedback?.invoke("$sourceTag · $label")
            }
        }
    }

    fun toggleLibrary() {
        database.query {
            delegate.getCurrentSong()?.let {
                update(it.song.toggleLibrary())
            }
        }
    }

    fun toggleDislike(songId: String) {
        setDislike(songId, !dislikeStore.isDisliked(songId))
    }

    fun setDislike(songId: String, disliked: Boolean) {
        if (songId.isBlank()) return
        syncUtils.dislikeSong(songId, disliked)
        if (!disliked) return
        val currentMediaId = delegate.getCurrentMediaMetadata()?.id ?: delegate.getCurrentMetadata()?.id
        if (currentMediaId == songId) {
            val nextIndex =
                findNextNonDislikedIndex(
                    timeline = delegate.getCurrentTimeline(),
                    startIndex = delegate.getCurrentMediaItemIndex(),
                    mediaItemCount = delegate.getMediaItemCount(),
                    repeatMode = delegate.getRepeatMode(),
                    shuffleModeEnabled = delegate.isShuffleModeEnabled(),
                    getMediaIdAt = { idx -> runCatching { delegate.getMediaItemAt(idx).mediaId }.getOrNull() },
                    isDisliked = { id -> id == songId || dislikeStore.isDisliked(id) },
                )
            if (nextIndex != null) {
                Timber.i("QueueLibraryToggles: auto-skipping disliked track songId=%s targetIndex=%d", songId, nextIndex)
                delegate.seekToDefaultPosition(nextIndex)
            } else {
                Timber.i("QueueLibraryToggles: pausing playback, all tracks in queue are disliked (songId=%s)", songId)
                delegate.setPlayWhenReady(false)
            }
        }
    }

    fun toggleLike() {
        val mediaMetadata = delegate.getCurrentMediaMetadata() ?: delegate.getCurrentMetadata() ?: return
        Timber.tag("MediaNotification").d("toggleLike() called for mediaId=${mediaMetadata.id}, title=${mediaMetadata.title}")
        val currentSongSong = delegate.getCurrentSong()?.song
        val source = LikeSourceResolver.resolve(
            mediaId = mediaMetadata.id,
            spotifyTrackId = mediaMetadata.spotifyTrackId,
            queue = delegate.getActiveQueue(),
            isLocal = currentSongSong?.isLocal ?: mediaMetadata.id.isLocalMediaId(),
        )
        val cleanSpotifyId = LikeSourceResolver.extractCleanSpotifyId(mediaMetadata.spotifyTrackId ?: mediaMetadata.id)
        ioScope.launch {
            try {
                val song =
                    toggleLikeMutex.withLock {
                        database.withTransaction {
                            val currentSongEntity =
                                getSongByMetadata(
                                    songId = mediaMetadata.id,
                                    spotifyId = cleanSpotifyId,
                                    isrc = mediaMetadata.isrc?.takeIf { it.isNotBlank() },
                                )
                                    ?: run {
                                        insert(mediaMetadata) {
                                            it.copy(isLocal = mediaMetadata.id.isLocalMediaId())
                                        }
                                        getSongByMetadata(
                                            songId = mediaMetadata.id,
                                            spotifyId = cleanSpotifyId,
                                            isrc = mediaMetadata.isrc?.takeIf { it.isNotBlank() },
                                        ) ?: getSongById(mediaMetadata.id)
                                    }
                                    ?: return@withTransaction null
                            currentSongEntity.song.localToggleLike(source).also(::update)
                        }
                    } ?: return@launch

                Timber.tag("MediaNotification").d("toggleLike() successful: song=${song.id}, liked=${song.liked}")
                val spotifyId = if (!mediaMetadata.spotifyTrackId.isNullOrBlank()) {
                    mediaMetadata.spotifyTrackId
                } else if (cleanSpotifyId != null && LikeSourceResolver.isSpotifyId(mediaMetadata.id, song.isLocal)) {
                    cleanSpotifyId
                } else if (LikeSourceResolver.isSpotifyId(song.id, song.isLocal)) {
                    song.id
                } else {
                    null
                }
                syncUtils.likeSong(song, source, spotifyId)

                if (!song.isLocal && dataStore.get(AutoDownloadOnLikeKey, false) && song.liked) {
                    delegate.downloadSong(song)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("MediaNotification").e(e, "toggleLike() failed for mediaId=${mediaMetadata.id}")
                reportException(e)
            }
        }
    }
}
