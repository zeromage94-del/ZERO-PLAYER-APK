package re.muwmix.yuma.viewmodels

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.utils.looksLikeLink
import re.muwmix.yuma.utils.youtubeVideoId
import javax.inject.Inject

/** A faixa do Spotify cuja versão no YouTube está sendo escolhida. [spotifyId] é o id limpo, sem prefixo. */
@Immutable
data class SpotifyVersionTarget(
    val spotifyId: String,
    val title: String,
    val artist: String,
)

data class YoutubeVersionState(
    val spotifyId: String = "",
    val searchText: String = "",
    val songs: List<SongItem> = emptyList(),
    /** O que toca hoje para esta faixa. */
    val currentId: String? = null,
    /** O usuário escolheu: a busca automática não troca. */
    val manual: Boolean = false,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val badLink: Boolean = false,
)

/** Escolher à mão a versão do YouTube de uma faixa do Spotify. Ideia do Meld (GPL-3.0), github.com/FrancescoGrazioso/Meld. */
@HiltViewModel
class YoutubeVersionViewModel @Inject constructor(
    private val database: MusicDatabase,
) : ViewModel() {
    private val _state = MutableStateFlow(YoutubeVersionState())
    val state: StateFlow<YoutubeVersionState> = _state.asStateFlow()

    private var job: Job? = null

    fun open(target: SpotifyVersionTarget) {
        job?.cancel()
        val text = "${target.artist} ${target.title}".trim()
        _state.value = YoutubeVersionState(spotifyId = target.spotifyId, searchText = text)
        job = viewModelScope.launch {
            val match = withContext(Dispatchers.IO) { database.getSpotifyMatch(target.spotifyId) }
            _state.update { it.copy(currentId = match?.youtubeId, manual = match?.isManualOverride == true) }
            load(text)
        }
    }

    fun onSearchTextChange(text: String) = _state.update { it.copy(searchText = text, badLink = false) }

    fun search() {
        val text = _state.value.searchText.trim()
        if (text.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch { load(text) }
    }

    private suspend fun load(text: String) {
        _state.update { it.copy(loading = true, failed = false, badLink = false) }
        if (looksLikeLink(text)) {
            val song = youtubeVideoId(text)?.let { songById(it) }
            _state.update { it.copy(loading = false, songs = listOfNotNull(song), badLink = song == null) }
            return
        }
        val currentId = _state.value.currentId
        val (current, songs, videos) =
            coroutineScope {
                val current = async { currentId?.let { songById(it) } }
                val songs = async { find(text, YouTube.SearchFilter.FILTER_SONG) }
                val videos = async { find(text, YouTube.SearchFilter.FILTER_VIDEO) }
                Triple(current.await(), songs.await(), videos.await())
            }
        _state.update { it.copy(songs = versionsToShow(current, songs, videos), loading = false, failed = songs == null && videos == null) }
    }

    private suspend fun find(
        text: String,
        filter: YouTube.SearchFilter,
    ): List<SongItem>? =
        withContext(Dispatchers.IO) { YouTube.search(text, filter).getOrNull()?.items?.filterIsInstance<SongItem>() }

    private suspend fun songById(id: String): SongItem? =
        withContext(Dispatchers.IO) { YouTube.queue(listOf(id)).getOrNull()?.firstOrNull { it.id == id } }

    /** [song] null devolve a escolha ao app. [onSaved] roda depois de gravar, com o id que tocava antes. */
    fun choose(
        song: SongItem?,
        onSaved: (previousId: String?) -> Unit,
    ) {
        val spotifyId = _state.value.spotifyId.ifEmpty { return }
        val previousId = _state.value.currentId
        viewModelScope.launch {
            if (song == null) {
                SpotifyPlaybackResolver.forgetVersion(spotifyId, database)
                _state.update { it.copy(manual = false, currentId = null) }
            } else {
                SpotifyPlaybackResolver.chooseVersion(spotifyId, song, database)
                _state.update { it.copy(manual = true, currentId = song.id) }
            }
            onSaved(previousId)
        }
    }
}

private const val MAX_SONGS = 10
private const val MAX_VIDEOS = 6

/** A versão de hoje primeiro, depois as gravações e, no fim, os vídeos (ao vivo, clipe). */
internal fun versionsToShow(
    current: SongItem?,
    songs: List<SongItem>?,
    videos: List<SongItem>?,
): List<SongItem> =
    (listOfNotNull(current) + songs.orEmpty().take(MAX_SONGS) + videos.orEmpty().take(MAX_VIDEOS)).distinctBy { it.id }
