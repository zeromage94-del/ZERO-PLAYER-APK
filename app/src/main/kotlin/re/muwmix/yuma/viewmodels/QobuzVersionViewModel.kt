package re.muwmix.yuma.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.qbdlx.QbdlxQobuzSource
import re.muwmix.yuma.flaccore.qbdlx.QbdlxTrack
import re.muwmix.yuma.lossless.QobuzPinStore
import re.muwmix.yuma.lossless.toTrackQuery
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.resolvers.createTransientSongFromMedia
import javax.inject.Inject

data class QobuzVersionState(
    val mediaId: String = "",
    val searchText: String = "",
    val tracks: List<QbdlxTrack> = emptyList(),
    val pinnedId: Long? = null,
    val loading: Boolean = true,
    /** O Qobuz não respondeu ou não há conta ligada. */
    val failed: Boolean = false,
)

@HiltViewModel
class QobuzVersionViewModel @Inject constructor(
    private val source: QbdlxQobuzSource,
    private val pins: QobuzPinStore,
    private val database: MusicDatabase,
) : ViewModel() {
    private val _state = MutableStateFlow(QobuzVersionState())
    val state: StateFlow<QobuzVersionState> = _state.asStateFlow()

    private var query: TrackQuery? = null
    private var searchJob: Job? = null

    fun open(media: MediaMetadata) {
        if (_state.value.mediaId == media.id && !_state.value.failed) return
        searchJob?.cancel()
        _state.value = QobuzVersionState(mediaId = media.id)
        searchJob = viewModelScope.launch {
            // O mesmo pedido que o player e o download fazem: é por ele que a escolha é achada depois.
            val wanted = withContext(Dispatchers.IO) {
                (database.getSongByIdBlocking(media.id) ?: createTransientSongFromMedia(media)).toTrackQuery()
            }
            query = wanted
            _state.update { it.copy(searchText = "${wanted.artist} ${wanted.title}".trim(), pinnedId = pins.trackFor(wanted)?.id) }
            load(wanted.searchTerms())
        }
    }

    fun onSearchTextChange(text: String) = _state.update { it.copy(searchText = text) }

    fun search() {
        val text = _state.value.searchText.trim()
        if (text.isEmpty()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch { load(listOf(text)) }
    }

    private suspend fun load(terms: List<String>) {
        _state.update { it.copy(loading = true, failed = false) }
        val tracks = withContext(Dispatchers.IO) { source.candidates(terms) }
        _state.update { it.copy(tracks = tracks.orEmpty(), loading = false, failed = tracks == null) }
    }

    /** [track] null devolve a escolha ao app. [onSaved] roda depois de gravar. */
    fun choose(
        track: QbdlxTrack?,
        onSaved: () -> Unit,
    ) {
        val wanted = query ?: return
        viewModelScope.launch {
            pins.pin(wanted, track)
            _state.update { it.copy(pinnedId = track?.id) }
            onSaved()
        }
    }
}
