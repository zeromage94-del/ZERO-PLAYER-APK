/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.artist

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.filterIsInstance
import re.muwmix.yuma.artist.songsSection
import re.muwmix.yuma.db.entities.Album
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.ArtistPage

internal const val ARTIST_KEY_LOADING = "loading"
internal const val ARTIST_KEY_ERROR = "artist_error"
internal const val ARTIST_KEY_HEADER = "header"
internal const val ARTIST_KEY_LATEST_RELEASE = "latest_release"
internal const val ARTIST_KEY_ABOUT = "about"

/** O que a página mostra: o artista no YouTube Music ou só o que existe dele na Biblioteca. */
@Immutable
internal data class ArtistUiState(
    val artistPage: ArtistPage? = null,
    val libraryArtist: Artist? = null,
    val librarySongs: List<Song> = emptyList(),
    val libraryAlbums: List<Album> = emptyList(),
    val blockState: ArtistBlockState = ArtistBlockState.Loading,
    val showsLibrary: Boolean = false,
) {
    val name: String? = artistPage?.artist?.title ?: libraryArtist?.artist?.name

    /** Artista de arquivos do aparelho, sem página no YouTube Music. */
    val isLocal: Boolean = libraryArtist?.artist?.isLocal == true

    val isBlocked: Boolean = (blockState as? ArtistBlockState.Success)?.isBlocked == true

    /** "Principais músicas" do YouTube Music. */
    val topSongs: List<SongItem> =
        artistPage
            ?.songsSection()
            ?.items
            .orEmpty()
            .filterIsInstance<SongItem>()
            .distinctBy { it.id }

    /** Falso quando a página mostra só o começo da lista: ter baixado o que se vê não é ter baixado tudo. */
    val showsAllSongs: Boolean = showsLibrary || artistPage?.songsSection()?.moreEndpoint == null
}

/** Ação nula não aparece na tela. */
@Immutable
internal class ArtistActions(
    val onPlay: (() -> Unit)?,
    val onShuffle: (() -> Unit)?,
    val onRadio: (() -> Unit)?,
    val onFollow: (() -> Unit)?,
)

/** O lançamento do ano mais recente. Sem ano nenhum, o primeiro álbum, que é como o YouTube Music os ordena. */
internal fun findArtistLatestRelease(artistPage: ArtistPage?): AlbumItem? =
    artistPage
        ?.sections
        .orEmpty()
        .flatMap { section -> section.items.filterIsInstance<AlbumItem>() }
        .maxByOrNull { it.year ?: 0 }

/**
 * Se a página mostra a Biblioteca em vez do YouTube Music. Sem internet a página não abre, mas o que já está na
 * Biblioteca continua à mão. Sem nenhuma música guardada volta ao YouTube Music, para não prender em tela vazia.
 */
internal fun showsArtistLibrary(
    isLocal: Boolean,
    hasSongs: Boolean,
    isChosen: Boolean,
    isPageFailed: Boolean,
): Boolean = isLocal || (hasSongs && (isChosen || isPageFailed))
