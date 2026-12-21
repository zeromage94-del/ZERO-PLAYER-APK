/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.localmedia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.localmedia.LocalSongScanConfig
import re.muwmix.yuma.localmedia.LocalSongScanSummary
import re.muwmix.yuma.localmedia.LocalSongScanner
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject

@HiltViewModel
class LocalSongsViewModel
    @Inject
    constructor(
        database: MusicDatabase,
        private val localSongScanner: LocalSongScanner,
        private val downloadedTrackCatalog: re.muwmix.yuma.download.DownloadedTrackCatalog,
    ) : ViewModel() {
        /** Ao voltar para a tela: arquivos apagados fora do app saem da lista e do banco. */
        fun reconcileFiles() = downloadedTrackCatalog.reconcile()

        private val _scanState = MutableStateFlow(LocalSongsScanState())
        val scanState =
            combine(_scanState, localSongScanner.isScanning) { state, scannerBusy ->
                state.copy(isScanning = state.isScanning || scannerBusy)
            }.stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                LocalSongsScanState(isScanning = localSongScanner.isScanning.value),
            )

        val songs =
            database.localSongs().stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                emptyList(),
            )

        fun scanDevice(scanConfig: LocalSongScanConfig = LocalSongScanConfig()) {
            if (_scanState.value.isScanning || localSongScanner.isScanning.value) return
            viewModelScope.launch(Dispatchers.IO) {
                _scanState.value = _scanState.value.copy(isScanning = true, errorMessage = null)
                runCatching { localSongScanner.scanDevice(scanConfig) }
                    .onSuccess { summary ->
                        _scanState.value =
                            LocalSongsScanState(
                                isScanning = false,
                                lastSummary = summary,
                                errorMessage = null,
                            )
                    }.onFailure { error ->
                        reportException(error)
                        _scanState.value =
                            _scanState.value.copy(
                                isScanning = false,
                                errorMessage = error.message,
                            )
                    }
            }
        }
    }

data class LocalSongsScanState(
    val isScanning: Boolean = false,
    val lastSummary: LocalSongScanSummary? = null,
    val errorMessage: String? = null,
)
