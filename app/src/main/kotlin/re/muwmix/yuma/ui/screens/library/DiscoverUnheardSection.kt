package re.muwmix.yuma.ui.screens.library

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import re.muwmix.yuma.ui.settings.SettingsAnimations
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.YumaSegmentPosition
import re.muwmix.yuma.ui.theme.yumaClickable
import re.muwmix.yuma.ui.theme.yumaGlassCard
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

/** Cartão da biblioteca que toca uma fila só de músicas nunca ouvidas. */
@Composable
internal fun DiscoverUnheardCard(
    onPlay: (title: String, songs: List<SongItem>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DiscoverUnheardViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val title = stringResource(R.string.discover_unheard_title)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding)
                .yumaClickable(
                    pressedScale = SettingsAnimations.PressScale,
                    onClick = {
                        viewModel.find { songs ->
                            if (songs.isEmpty()) {
                                Toast.makeText(context, R.string.discover_unheard_empty, Toast.LENGTH_LONG).show()
                            } else {
                                onPlay(title, songs)
                            }
                        }
                    },
                ).yumaGlassCard(
                    shape = RoundedCornerShape(SettingsDimensions.LibrarySheetRadius),
                    position = YumaSegmentPosition.Single,
                ).padding(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                painter = painterResource(R.drawable.radio),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(if (loading) R.string.discover_unheard_loading else R.string.discover_unheard_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
