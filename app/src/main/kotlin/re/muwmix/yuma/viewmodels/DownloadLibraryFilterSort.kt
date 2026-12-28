/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.viewmodels

import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.download.QobuzDownloadedItem
import androidx.compose.runtime.Immutable
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadLibraryUiModel
import re.muwmix.yuma.downloads.DownloadSectionUiModel

internal fun DownloadLibraryUiModel.filteredBy(query: String): DownloadLibraryUiModel {
    val normalizedQuery = query.trim()
    if (normalizedQuery.isEmpty()) return this

    fun List<DownloadSectionUiModel>.filteredSections(): List<DownloadSectionUiModel> =
        mapNotNull { section ->
            section.entries
                .filter { entry ->
                    entry.title.contains(normalizedQuery, ignoreCase = true) ||
                        entry.supportingText.orEmpty().contains(normalizedQuery, ignoreCase = true)
                }.takeIf { it.isNotEmpty() }
                ?.let { entries -> section.copy(entries = entries) }
        }

    return copy(
        downloadedSections = downloadedSections.filteredSections(),
        progressSections = progressSections.filteredSections(),
    )
}

/**
 * A mesma música baixada no YouTube Music e no Qobuz (FLAC/MP3) aparecia duas vezes. A entrada do Qobuz
 * é a cópia superior e fica; a do YouTube sai da seção de músicas (álbuns e playlists continuam).
 */
internal fun DownloadLibraryUiModel.withoutQobuzCopies(qobuz: List<QobuzDownloadedItem>): DownloadLibraryUiModel {
    if (qobuz.isEmpty()) return this
    val qobuzIds = qobuz.mapTo(HashSet()) { it.songId }
    val qobuzTracks = HashMap<String, MutableList<Int>>()
    for (item in qobuz) {
        val key = re.muwmix.yuma.download.LibraryCheck.trackIdentity(item.title, item.artist) ?: continue
        qobuzTracks.getOrPut(key) { ArrayList() } += item.durationSec
    }
    fun DownloadEntryUiModel.hasQobuzCopy(): Boolean {
        if (isCollection) return false
        if (id in qobuzIds || songIds.any { it in qobuzIds }) return true
        val key = re.muwmix.yuma.download.LibraryCheck.trackIdentity(title, supportingText.orEmpty()) ?: return false
        val durations = qobuzTracks[key] ?: return false
        return durations.any {
            re.muwmix.yuma.download.LibraryCheck.durationsMatch(
                it,
                durationSeconds ?: 0,
                toleranceSec = re.muwmix.yuma.download.DownloadedTracks.DURATION_TOLERANCE_SEC,
            )
        }
    }
    return copy(
        downloadedSections =
            downloadedSections.mapNotNull { section ->
                if (section.mediaType != DownloadMediaType.SONG) return@mapNotNull section
                val entries = section.entries.filterNot { it.hasQobuzCopy() }
                if (entries.isEmpty()) null else section.copy(entries = entries)
            },
    )
}

/** FLAC and MP3 files come from Qobuz, so with one of them selected the YouTube Music downloads leave the list. */
internal fun DownloadLibraryUiModel.filteredBy(format: DownloadFormatFilter): DownloadLibraryUiModel =
    when (format) {
        DownloadFormatFilter.ALL, DownloadFormatFilter.YOUTUBE -> this
        DownloadFormatFilter.FLAC,
        DownloadFormatFilter.HIRES_24BIT,
        DownloadFormatFilter.MP3,
        -> copy(downloadedSections = emptyList())
    }

internal fun QobuzDownloadedItem.matches(
    format: DownloadFormatFilter,
    query: String,
): Boolean {
    val formatMatches =
        when (format) {
            DownloadFormatFilter.ALL -> true
            DownloadFormatFilter.FLAC -> badge.startsWith("FLAC")
            DownloadFormatFilter.HIRES_24BIT -> badge.contains("24-bit", ignoreCase = true)
            DownloadFormatFilter.MP3 -> badge.startsWith("MP3")
            DownloadFormatFilter.YOUTUBE -> false
        }
    val text = query.trim()
    return formatMatches &&
        (text.isEmpty() || listOf(title, artist, album).any { it.contains(text, ignoreCase = true) })
}

internal fun groupQobuzByAlbum(
    items: List<QobuzDownloadedItem>,
    singlesLabel: String = "Singles",
): List<QobuzAlbumGroup> {
    if (items.isEmpty()) return emptyList()
    return items
        .groupBy { item ->
            val albumName = item.album.trim().ifBlank { singlesLabel }
            val artistName = item.artist.trim()
            "${albumName.lowercase()}|${artistName.lowercase()}"
        }.entries
        .map { (key, tracks) ->
            val first = tracks.first()
            val albumName = first.album.trim().ifBlank { singlesLabel }
            val artistName = first.artist.trim()
            val topBadge =
                tracks.maxByOrNull { badgePriority(it.badge) }?.badge ?: first.badge
            QobuzAlbumGroup(
                key = key,
                album = albumName,
                artist = artistName,
                tracks = tracks,
                totalBytes = tracks.sumOf { it.sizeBytes },
                topBadge = topBadge,
            )
        }.sortedWith(
            compareBy<QobuzAlbumGroup, String>(String.CASE_INSENSITIVE_ORDER) { it.album }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.artist },
        )
}

private fun badgePriority(badge: String): Int =
    when {
        badge.contains("24-bit", ignoreCase = true) -> 4
        badge.contains("16-bit", ignoreCase = true) -> 3
        badge.startsWith("FLAC", ignoreCase = true) -> 2
        badge.startsWith("MP3", ignoreCase = true) -> 1
        else -> 0
    }

/** How many songs are listed in Downloaded and the space they take (broken down by format). */
@Immutable
internal data class DownloadedSummary(
    val songCount: Int,
    val sizeBytes: Long,
    val flacCount: Int = 0,
    val youtubeCount: Int = 0,
    val flacBytes: Long = 0L,
    val youtubeBytes: Long = 0L,
    val mp3Count: Int = 0,
)

internal fun downloadedSummaryOf(
    sections: List<DownloadSectionUiModel>,
    qobuzItems: List<QobuzDownloadedItem>,
): DownloadedSummary {
    // Playlists and albums repeat the songs of the song section.
    val songs = sections.firstOrNull { it.mediaType == DownloadMediaType.SONG }?.entries.orEmpty()
    val youtubeBytes = songs.sumOf { it.sizeBytes }
    val flacBytes = qobuzItems.sumOf { it.sizeBytes }
    val mp3Count = qobuzItems.count { it.badge.startsWith("MP3") }
    return DownloadedSummary(
        songCount = songs.size + qobuzItems.size,
        sizeBytes = youtubeBytes + flacBytes,
        flacCount = qobuzItems.size,
        youtubeCount = songs.size,
        flacBytes = flacBytes,
        youtubeBytes = youtubeBytes,
        mp3Count = mp3Count,
    )
}

internal fun DownloadLibraryUiModel.sortedBy(sort: DownloadLibrarySort): DownloadLibraryUiModel {
    fun List<DownloadEntryUiModel>.sortedEntries(): List<DownloadEntryUiModel> {
        val comparator: Comparator<DownloadEntryUiModel> =
            when (sort.field) {
                DownloadLibrarySortField.NAME ->
                    Comparator { first, second ->
                        String.CASE_INSENSITIVE_ORDER.compare(first.title, second.title)
                    }

                DownloadLibrarySortField.DATE_MODIFIED -> compareBy(DownloadEntryUiModel::modifiedAtMs)
            }.thenBy(DownloadEntryUiModel::id)
        val sortedEntries = sortedWith(comparator)
        return if (sort.order == DownloadLibrarySortOrder.ASCENDING) sortedEntries else sortedEntries.asReversed()
    }

    fun List<DownloadSectionUiModel>.sortedSections(): List<DownloadSectionUiModel> =
        map { section ->
            section.copy(
                entries = section.entries.sortedEntries(),
            )
        }

    return copy(
        downloadedSections = downloadedSections.sortedSections(),
        progressSections = progressSections.sortedSections(),
    )
}

/** As duas fontes numa lista só, na ordem escolhida. Empates mantêm a ordem de chegada. */
internal fun downloadedItemsOf(
    files: List<QobuzDownloadedItem>,
    youtubeSongs: List<DownloadEntryUiModel>,
    sort: DownloadLibrarySort,
): List<DownloadedItem> {
    val items = files.map(DownloadedItem::File) + youtubeSongs.map(DownloadedItem::YouTube)
    val isDescending = sort.order == DownloadLibrarySortOrder.DESCENDING
    return when (sort.field) {
        DownloadLibrarySortField.DATE_MODIFIED ->
            if (isDescending) items.sortedByDescending { it.addedAtMs } else items.sortedBy { it.addedAtMs }

        DownloadLibrarySortField.NAME -> {
            val byName = compareBy<DownloadedItem, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
            items.sortedWith(if (isDescending) byName.reversed() else byName)
        }
    }
}

internal fun DownloadLibraryScreenState.downloadedSongs(): List<DownloadEntryUiModel> =
    (this as? DownloadLibraryScreenState.Success)
        ?.library
        ?.downloadedSections
        ?.firstOrNull { it.mediaType == DownloadMediaType.SONG }
        ?.entries
        .orEmpty()
