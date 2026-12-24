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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.ui.screens.library.local.LocalSongSortType
import re.muwmix.yuma.utils.reportException
import java.text.Collator
import java.time.LocalDateTime
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class LocalSongsViewModel
    @Inject
    constructor(
        database: MusicDatabase,
        private val localSongScanner: LocalSongScanner,
        private val downloadedTrackCatalog: re.muwmix.yuma.download.DownloadedTrackCatalog,
    ) : ViewModel() {
        /** Ao voltar para a tela: reconciliação leve em segundo plano + varredura incremental rápida. */
        fun reconcileFiles() {
            downloadedTrackCatalog.reconcile(force = false)
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { localSongScanner.scanIfPermitted(force = false) }
            }
        }

        private val _scanState = MutableStateFlow(LocalSongsScanState())
        val scanState =
            combine(_scanState, localSongScanner.isScanning) { state, scannerBusy ->
                state.copy(isScanning = state.isScanning || scannerBusy)
            }.stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                LocalSongsScanState(isScanning = localSongScanner.isScanning.value),
            )

        private val filterQuery = MutableStateFlow("")
        private val filterSortType = MutableStateFlow(LocalSongSortType.MODIFIED)
        private val filterSortDescending = MutableStateFlow(true)

        /**
         * `null` enquanto o Room ainda está emitindo a 1ª leitura — evita disparar uma varredura
         * completa no frame 0 só porque a lista inicial era vazia.
         */
        val songs: StateFlow<List<Song>?> =
            database.localSongs().stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                null,
            )

        /** Filtragem e ordenação com Collator em background (Dispatchers.Default), fora da UI thread. */
        val visibleSongs: StateFlow<List<Song>> =
            combine(songs, filterQuery, filterSortType, filterSortDescending) { rawSongs, rawQuery, sortType, sortDescending ->
                val list = rawSongs ?: return@combine emptyList()
                val normalizedQuery = rawQuery.trim()
                val supportedSongs =
                    list.filter { song ->
                        val mime = song.format?.mimeType
                        mime.isNullOrBlank() ||
                            mime.equals("audio/*", ignoreCase = true) ||
                            SupportedLocalAudio.isSupportedMimeType(mime)
                    }
                val filteredSongs =
                    if (normalizedQuery.isBlank()) {
                        supportedSongs
                    } else {
                        supportedSongs.filter { song ->
                            song.song.title.contains(normalizedQuery, ignoreCase = true) ||
                                song.song.albumName.orEmpty().contains(normalizedQuery, ignoreCase = true) ||
                                song.artists.any { artist -> artist.name.contains(normalizedQuery, ignoreCase = true) }
                        }
                    }

                val sortedSongs =
                    when (sortType) {
                        LocalSongSortType.MODIFIED -> {
                            filteredSongs.sortedBy { song -> song.song.dateModified ?: LocalDateTime.MIN }
                        }

                        LocalSongSortType.NAME -> {
                            val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
                            filteredSongs.sortedWith(compareBy(collator) { song -> song.song.title })
                        }

                        LocalSongSortType.ARTIST -> {
                            val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
                            filteredSongs.sortedWith(
                                compareBy(collator) { song ->
                                    song.artists.joinToString(separator = "") { artist -> artist.name }
                                },
                            )
                        }

                        LocalSongSortType.ALBUM -> {
                            val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
                            filteredSongs.sortedWith(
                                compareBy(collator) { song -> song.song.albumName.orEmpty() },
                            )
                        }
                    }

                if (sortDescending) sortedSongs.asReversed() else sortedSongs
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        internal fun updateFilterAndSort(
            query: String,
            sortType: LocalSongSortType,
            sortDescending: Boolean,
        ) {
            filterQuery.value = query
            filterSortType.value = sortType
            filterSortDescending.value = sortDescending
        }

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
