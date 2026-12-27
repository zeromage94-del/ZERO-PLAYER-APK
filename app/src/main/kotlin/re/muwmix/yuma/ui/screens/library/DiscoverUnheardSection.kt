package re.muwmix.yuma.ui.screens.library

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.library.DiscoverUnheardUseCase
import javax.inject.Inject

@HiltViewModel
class DiscoverUnheardViewModel
    @Inject
    constructor(
        private val discover: DiscoverUnheardUseCase,
    ) : ViewModel() {
        private val _loading = MutableStateFlow(false)
        val loading: StateFlow<Boolean> = _loading.asStateFlow()

        fun find(onFound: (List<SongItem>) -> Unit) {
            if (_loading.value) return
            _loading.value = true
            viewModelScope.launch {
                try {
                    onFound(discover())
                } finally {
                    _loading.value = false
                }
            }
        }
    }

/** Linha da Biblioteca que toca uma fila só de músicas nunca ouvidas. */
@Composable
internal fun DiscoverUnheardRow(
    margin: Dp,
    onPlay: (title: String, songs: List<SongItem>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DiscoverUnheardViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val title = stringResource(R.string.discover_unheard_title)

    LibraryRow(
        title = title,
        subtitle = stringResource(if (loading) R.string.discover_unheard_loading else R.string.discover_unheard_desc),
        margin = margin,
        onClick = {
            viewModel.find { songs ->
                if (songs.isEmpty()) {
                    Toast.makeText(context, R.string.discover_unheard_empty, Toast.LENGTH_LONG).show()
                } else {
                    onPlay(title, songs)
                }
            }
        },
        modifier = modifier,
        iconRes = R.drawable.radio,
        subtitleMaxLines = 2,
        trailing =
            if (loading) {
                {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            } else {
                null
            },
    )
}
