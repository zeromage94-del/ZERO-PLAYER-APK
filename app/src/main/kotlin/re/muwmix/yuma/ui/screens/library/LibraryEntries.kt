/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import androidx.compose.runtime.Immutable
import java.text.Collator
import java.time.LocalDateTime
import java.util.Locale
import re.muwmix.yuma.constants.SongSortType
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.download.LibraryCheck
import re.muwmix.yuma.spotify.models.SpotifyPlaylist

/** Um item da lista única da aba "Tudo". */
@Immutable
internal sealed interface LibraryEntry {
    /** Única na lista toda: ids de tabelas diferentes podem coincidir. */
    val key: String
    val title: String

    /** Nulo quando a origem não informa: o Spotify não diz quando a playlist entrou na conta. */
    val addedAt: LocalDateTime?

    data class AppPlaylist(val playlist: Playlist) : LibraryEntry {
        override val key get() = "playlist:${playlist.id}"
        override val title get() = playlist.playlist.name
        override val addedAt get() = playlist.playlist.bookmarkedAt ?: playlist.playlist.createdAt
    }

    data class AccountPlaylist(val playlist: SpotifyPlaylist) : LibraryEntry {
        override val key get() = "spotify:${playlist.id}"
        override val title get() = playlist.name
        override val addedAt get() = null
    }

    data class SavedAlbum(val album: Album) : LibraryEntry {
        override val key get() = "album:${album.id}"
        override val title get() = album.album.title
        override val addedAt get() = album.album.bookmarkedAt ?: album.album.likedDate
    }

    data class FollowedArtist(val artist: Artist) : LibraryEntry {
        override val key get() = "artist:${artist.id}"
        override val title get() = artist.artist.name
        override val addedAt get() = artist.artist.bookmarkedAt
    }
}

/** Junta playlists, álbuns e artistas. A playlist do Spotify que já tem cópia no app aparece uma vez só (a cópia). */
internal fun libraryEntries(
    playlists: List<Playlist>,
    spotifyPlaylists: List<SpotifyPlaylist>,
    albums: List<Album>,
    artists: List<Artist>,
): List<LibraryEntry> {
    val shownPlaylists =
        withoutSpotifyMirrorsOfCopies(playlists.filterNot { it.playlist.isHidden }) { it.playlist }
            .filterNot { it.playlist.name.contains("episode", ignoreCase = true) }
    val accountPlaylists =
        visibleSpotifyLibraryPlaylists(
            playlists = spotifyPlaylists,
            filter = PlaylistSourceFilter.ALL,
            query = "",
            copiedSpotifyIds = copiedSpotifyPlaylistIds(playlists.map { it.playlist }),
        )
    val entries =
        shownPlaylists.map(LibraryEntry::AppPlaylist) +
            accountPlaylists.map(LibraryEntry::AccountPlaylist) +
            albums.map(LibraryEntry::SavedAlbum) +
            artists.map(LibraryEntry::FollowedArtist)
    return entries.distinctBy { it.key }
}

/** Ordem da aba "Tudo". */
internal enum class LibraryOrder { NEWEST, OLDEST, NAME, NAME_DESCENDING }

/**
 * Junta playlists, álbuns e artistas numa lista só. Na ordem por data, o que não tem data vai para o
 * fim, na ordem em que veio da conta.
 */
internal fun orderedLibrary(
    entries: List<LibraryEntry>,
    order: LibraryOrder,
    query: String = "",
): List<LibraryEntry> {
    val shown = entries.filter { matchesPlaylistQuery(it.title, query) }
    val byName =
        Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }.let { collator ->
            Comparator<LibraryEntry> { a, b -> collator.compare(a.title, b.title) }
        }
    val (dated, undated) = shown.partition { it.addedAt != null }
    return when (order) {
        LibraryOrder.NEWEST -> dated.sortedByDescending { it.addedAt } + undated
        LibraryOrder.OLDEST -> dated.sortedBy { it.addedAt } + undated
        LibraryOrder.NAME -> shown.sortedWith(byName)
        LibraryOrder.NAME_DESCENDING -> shown.sortedWith(byName.reversed())
    }
}

/** Quando a música entrou na biblioteca, pela pista mais antiga que o app guardou. */
internal fun Song.addedToLibraryAt(): LocalDateTime? =
    listOfNotNull(song.inLibrary, song.dateDownload, song.likedDate).minOrNull() ?: song.dateModified

/**
 * Salva, curtida, no aparelho ou baixada de verdade. A data de download do banco não basta: ela também é gravada
 * em músicas que só ficaram no cache de reprodução.
 */
internal fun Song.belongsToLibrary(downloadedIds: Set<String>): Boolean =
    song.inLibrary != null || song.liked || song.isLocal || song.id in downloadedIds

/**
 * Um FLAC baixado aparece duas vezes no banco: a música e o arquivo achado no aparelho. Fica a música, que toca
 * esse mesmo arquivo e ainda leva ao álbum e ao artista. Arquivos sem par continuam na lista.
 */
internal fun List<Song>.withoutFileCopies(): List<Song> {
    if (none { it.song.isLocal }) return this
    val durationsByTrack = HashMap<String, MutableList<Int>>()
    forEach { song ->
        if (!song.song.isLocal) song.trackKey()?.let { durationsByTrack.getOrPut(it) { ArrayList() } += song.song.duration }
    }
    return filterNot { song ->
        song.song.isLocal &&
            durationsByTrack[song.trackKey()].orEmpty().any {
                LibraryCheck.durationsMatch(it, song.song.duration, toleranceSec = DownloadedTracks.DURATION_TOLERANCE_SEC)
            }
    }
}

private fun Song.trackKey(): String? = LibraryCheck.trackIdentity(song.title, artists.joinToString { it.name })

/** Busca por nome da música, artista ou álbum, e ordena para a página "Músicas". */
internal fun orderedLibrarySongs(
    songs: List<Song>,
    sortType: SongSortType,
    isDescending: Boolean,
    query: String = "",
): List<Song> {
    val shown =
        songs.filter { song ->
            song.artists.none { it.blockedAt != null } &&
                (
                    matchesPlaylistQuery(song.song.title, query) ||
                        song.artists.any { matchesPlaylistQuery(it.name, query) } ||
                        matchesPlaylistQuery(song.song.albumName.orEmpty(), query)
                )
        }
    val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
    val sorted =
        when (sortType) {
            SongSortType.CREATE_DATE -> shown.sortedBy { it.addedToLibraryAt() ?: LocalDateTime.MIN }
            SongSortType.NAME -> shown.sortedWith(compareBy(collator) { it.song.title })
            SongSortType.ARTIST -> shown.sortedWith(compareBy(collator) { song -> song.artists.joinToString { it.name } })
            SongSortType.PLAY_TIME -> shown.sortedBy { it.song.totalPlayTime }
        }
    return if (isDescending) sorted.asReversed() else sorted
}
