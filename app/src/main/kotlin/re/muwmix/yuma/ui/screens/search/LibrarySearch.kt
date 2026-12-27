/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import re.muwmix.yuma.constants.AlbumSortType
import re.muwmix.yuma.constants.ArtistSortType
import re.muwmix.yuma.constants.PlaylistSortType
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.QobuzDownloadLibrary
import re.muwmix.yuma.spotify.SpotifyLibraryRepository
import re.muwmix.yuma.ui.screens.library.LibraryEntry
import re.muwmix.yuma.ui.screens.library.libraryEntries
import re.muwmix.yuma.ui.screens.library.librarySongs

/** Uma linha do bloco "Na sua biblioteca". */
@Immutable
internal sealed interface LibraryHit {
    val key: String

    data class Entry(val entry: LibraryEntry) : LibraryHit {
        override val key get() = entry.key
    }

    data class Track(val song: Song) : LibraryHit {
        override val key get() = "song:${song.id}"
    }
}

private val DIACRITICS = Regex("\\p{Mn}+")
private val WHITESPACE = Regex("\\s+")

/** Minúsculas e sem acento: "cafe" acha "Café". */
internal fun foldForSearch(text: String): String {
    val lower = text.lowercase(Locale.ROOT)
    if (lower.all { it.code < 128 }) return lower
    return DIACRITICS.replace(Normalizer.normalize(lower, Normalizer.Form.NFD), "")
}

/** As palavras buscadas. Cada uma pode estar em um campo diferente: "strokes reptilia" acha a música pelo artista e pelo nome. */
internal class SearchTerms(query: String) {
    private val phrase = foldForSearch(query).trim()
    private val words = phrase.split(WHITESPACE).filter { it.isNotEmpty() }

    val isEmpty: Boolean get() = words.isEmpty()

    fun matches(vararg fields: String?): Boolean {
        val text = fields.filterNotNull().joinToString(" ") { foldForSearch(it) }
        return !isEmpty && words.all { it in text }
    }

    /** Menor é melhor: nome igual, nome que começa pela busca, nome que contém a busca. */
    fun rank(title: String): Int {
        val text = foldForSearch(title)
        return when {
            text == phrase -> 0
            text.startsWith(phrase) -> 1
            else -> 2
        }
    }
}

/**
 * O que é do usuário e bate com a busca: músicas achadas pelo nome, depois playlists, álbuns e artistas, depois as
 * músicas achadas pelo artista ou pelo álbum.
 */
internal fun searchLibrary(
    query: String,
    entries: List<LibraryEntry>,
    songs: List<Song>,
): List<LibraryHit> {
    val terms = SearchTerms(query)
    if (terms.isEmpty) return emptyList()
    val (byTitle, byOther) =
        songs
            .filter { song -> song.artists.none { it.blockedAt != null } }
            .filter { terms.matches(it.song.title, it.artistNames(), it.song.albumName) }
            .partition { terms.matches(it.song.title) }
    val foundEntries = entries.filter { it.matches(terms) }.sortedBy { terms.rank(it.title) }
    return byTitle.sortedBy { terms.rank(it.song.title) }.map(LibraryHit::Track) +
        foundEntries.map(LibraryHit::Entry) +
        byOther.sortedBy { foldForSearch(it.song.title) }.map(LibraryHit::Track)
}

/** As primeiras linhas, guardando lugar para até duas playlists, álbuns ou artistas quando há muitas músicas. */
internal fun List<LibraryHit>.preview(limit: Int): List<LibraryHit> {
    if (size <= limit) return this
    val reserved = count { it is LibraryHit.Entry }.coerceAtMost(2)
    var songsLeft = limit - reserved
    return filter { it is LibraryHit.Entry || songsLeft-- > 0 }.take(limit)
}

private fun LibraryEntry.matches(terms: SearchTerms): Boolean =
    when (this) {
        is LibraryEntry.SavedAlbum ->
            album.artists.none { it.blockedAt != null } &&
                terms.matches(title, album.artists.joinToString(" ") { it.name })
        is LibraryEntry.FollowedArtist -> artist.artist.blockedAt == null && terms.matches(title)
        is LibraryEntry.AppPlaylist, is LibraryEntry.AccountPlaylist -> terms.matches(title)
    }

private fun Song.artistNames(): String = artists.joinToString(" ") { it.name }

/** Busca no que é do usuário. Vem do banco, então aparece na hora e funciona sem internet. */
@HiltViewModel
internal class LibrarySearchViewModel
    @Inject
    constructor(
        database: MusicDatabase,
        qobuzDownloads: QobuzDownloadLibrary,
        downloadUtil: DownloadUtil,
        spotifyRepository: SpotifyLibraryRepository,
    ) : ViewModel() {
        private val query = MutableStateFlow<String?>(null)

        private val entries =
            combine(
                database.playlists(PlaylistSortType.CREATE_DATE, true),
                database.albumsLiked(AlbumSortType.CREATE_DATE, true),
                database.artistsBookmarked(ArtistSortType.CREATE_DATE, true),
                spotifyRepository.playlists,
            ) { playlists, albums, artists, spotifyPlaylists ->
                libraryEntries(playlists, spotifyPlaylists, albums, artists)
            }

        /** Nulo antes da primeira busca e enquanto o banco não respondeu, para a tela não dizer "nada encontrado" cedo demais. */
        val hits: StateFlow<List<LibraryHit>?> =
            combine(query, entries, librarySongs(database, qobuzDownloads, downloadUtil)) { text, entries, songs ->
                text?.let { searchLibrary(it, entries, songs) }
            }.flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        init {
            viewModelScope.launch { spotifyRepository.restoreCachedPlaylists() }
        }

        fun search(text: String) {
            query.value = text
        }
    }
