/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.viewmodels

import android.content.IntentSender
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.google.common.collect.ImmutableList
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadLibraryUiModel
import re.muwmix.yuma.downloads.DownloadSectionUiModel
import re.muwmix.yuma.models.MediaMetadata

enum class DownloadLibraryTab {
    DOWNLOADED,
    PROGRESS,
}

enum class DownloadFormatFilter {
    ALL,
    FLAC,
    HIRES_24BIT,
    MP3,
    YOUTUBE,
}

enum class QobuzGroupMode {
    TRACKS,
    ALBUMS,
}

@Immutable
data class QobuzAlbumGroup(
    val key: String,
    val album: String,
    val artist: String,
    val tracks: List<re.muwmix.yuma.download.QobuzDownloadedItem>,
    val totalBytes: Long,
    val topBadge: String,
)

enum class DownloadLibrarySortField {
    NAME,
    DATE_MODIFIED,
}

enum class DownloadLibrarySortOrder {
    ASCENDING,
    DESCENDING,
}

@Immutable
data class DownloadLibrarySort(
    val field: DownloadLibrarySortField = DownloadLibrarySortField.DATE_MODIFIED,
    val order: DownloadLibrarySortOrder = DownloadLibrarySortOrder.DESCENDING,
)

sealed interface DownloadLibraryScreenState {
    val pendingRemoval: DownloadRemovalConfirmation?
    val sort: DownloadLibrarySort

    data class Loading(
        val selectedTab: DownloadLibraryTab,
        val query: String,
        val isSearchActive: Boolean,
        override val sort: DownloadLibrarySort,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
    ) : DownloadLibraryScreenState

    data class Success(
        val selectedTab: DownloadLibraryTab,
        val library: DownloadLibraryUiModel,
        val query: String,
        val isSearchActive: Boolean,
        override val sort: DownloadLibrarySort,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
    ) : DownloadLibraryScreenState

    data class Empty(
        val selectedTab: DownloadLibraryTab,
        val query: String,
        val isSearchActive: Boolean,
        override val sort: DownloadLibrarySort,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
    ) : DownloadLibraryScreenState

    data class Error(
        val selectedTab: DownloadLibraryTab,
        @StringRes val messageRes: Int,
        val query: String,
        val isSearchActive: Boolean,
        override val sort: DownloadLibrarySort,
        override val pendingRemoval: DownloadRemovalConfirmation? = null,
    ) : DownloadLibraryScreenState
}

@Immutable
sealed interface DownloadRemovalConfirmation {
    data class Entry(
        val entry: DownloadEntryUiModel,
    ) : DownloadRemovalConfirmation

    data class Section(
        val section: DownloadSectionUiModel,
    ) : DownloadRemovalConfirmation
}

sealed interface DownloadLibraryEvent {
    data class Message(
        @StringRes val messageRes: Int,
    ) : DownloadLibraryEvent

    data class MessageArgs(
        @StringRes val messageRes: Int,
        val arg1: Int,
        val arg2: Int,
    ) : DownloadLibraryEvent

    data class Navigate(
        val route: String,
    ) : DownloadLibraryEvent

    data class PlaySong(
        val metadata: MediaMetadata,
        val queue: ImmutableList<MediaMetadata>,
        val startIndex: Int,
        /** Name of the queue; null uses the title of the song. */
        @StringRes val queueTitleRes: Int? = null,
    ) : DownloadLibraryEvent

    data class PlayNext(
        val metadata: MediaMetadata,
    ) : DownloadLibraryEvent

    data class AddToQueue(
        val metadata: MediaMetadata,
    ) : DownloadLibraryEvent

    data class RequestSystemDelete(
        val intentSender: IntentSender,
    ) : DownloadLibraryEvent
}

internal sealed interface DownloadLibraryResult {
    data class Data(
        val library: DownloadLibraryUiModel,
    ) : DownloadLibraryResult

    data object Failure : DownloadLibraryResult
}

internal data class DownloadLibraryScreenControls(
    val selectedTab: DownloadLibraryTab,
    val query: String,
    val isSearchActive: Boolean,
    val sort: DownloadLibrarySort,
    val pendingRemoval: DownloadRemovalConfirmation?,
)
