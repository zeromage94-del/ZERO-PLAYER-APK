/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.common.collect.ImmutableList
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.download.QobuzDownloadedItem
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadLibraryUiModel
import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.downloads.DownloadSectionUiModel
import re.muwmix.yuma.downloads.ManageDownloadsUseCase
import re.muwmix.yuma.downloads.QobuzQueueUiModel
import re.muwmix.yuma.downloads.currentDownloadBatch
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.resolvers.formatIdForSource
import re.muwmix.yuma.ui.component.quality.AudioQuality
import re.muwmix.yuma.ui.component.quality.audioQualityOf
import timber.log.Timber

@HiltViewModel
class DownloadLibraryViewModel
    @Inject
    constructor(
        private val manageDownloads: ManageDownloadsUseCase,
        val exportManager: re.muwmix.yuma.download.DownloadExportManager,
        private val qobuzLibrary: re.muwmix.yuma.download.QobuzDownloadLibrary,
        private val database: MusicDatabase,
        private val downloadedTrackCatalog: re.muwmix.yuma.download.DownloadedTrackCatalog,
    ) : ViewModel() {
        init {
            // Reconciliação silenciosa em segundo plano (respeita intervalo mínimo e não zera caches).
            downloadedTrackCatalog.reconcile(force = false)
        }

        /** Pull-to-refresh / volta ao primeiro plano: relê as pastas e reconcilia na hora. */
        fun reconcileFiles(force: Boolean = true) = downloadedTrackCatalog.reconcile(force)

        private val query = MutableStateFlow("")
        private val isSearchActive = MutableStateFlow(false)
        private val sort = MutableStateFlow(DownloadLibrarySort())
        private val pendingRemoval = MutableStateFlow<DownloadRemovalConfirmation?>(null)
        private val selectedFormat = MutableStateFlow(DownloadFormatFilter.ALL)
        val formatFilter = selectedFormat.asStateFlow()
        private val selectedQobuzGroupMode = MutableStateFlow(QobuzGroupMode.TRACKS)
        val qobuzGroupMode = selectedQobuzGroupMode.asStateFlow()

        /** Uma leitura dos arquivos Qobuz para a lista, o aviso de upgrade e a deduplicação com o YouTube. */
        private val qobuzItemsShared =
            qobuzLibrary.observe().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), replay = 1)

        /** Seção "FLAC/MP3 (Qobuz)": arquivos reais no aparelho, filtrados pela busca e pelo formato. */
        val qobuzDownloads =
            combine(qobuzItemsShared, query, selectedFormat) { items, q, format ->
                items.filter { it.matches(format, q) }
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .catch { emit(emptyList()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        /** Agrupamento por álbum/pasta da seção Qobuz, calculado fora da UI thread para manter 120 Hz. */
        val qobuzAlbumGroups =
            qobuzDownloads
                .map { items -> groupQobuzByAlbum(items) }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        /** Downloads do Qobuz na fila ou baixando, para "Baixando agora". */
        val qobuzQueue =
            manageDownloads
                .observeQobuzQueue()
                .catch { emit(QobuzQueueUiModel.Empty) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QobuzQueueUiModel.Empty)

        /** Bitmask de [androidx.media3.exoplayer.scheduler.Requirements] aguardados pela fila (Wi-Fi / carregador). */
        val notMetRequirements =
            manageDownloads
                .observeNotMetRequirements()
                .catch { emit(0) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

        /** IDs de faixas baixadas no YouTube por fallback do Qobuz (estado reativo fora da composição). */
        val fallbackBadgeIds =
            manageDownloads
                .observeFallbackBadgeIds()
                .catch { emit(emptySet()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

        val pendingQobuzRemoval = MutableStateFlow<List<re.muwmix.yuma.download.QobuzDownloadedItem>?>(null)
        @Volatile
        private var pendingSystemDeleteItems: List<QobuzDownloadedItem> = emptyList()

        fun requestRemoveQobuz(items: List<re.muwmix.yuma.download.QobuzDownloadedItem>) {
            if (items.isNotEmpty()) pendingQobuzRemoval.value = items
        }

        fun dismissRemoveQobuz() {
            pendingQobuzRemoval.value = null
        }

        fun confirmRemoveQobuz() {
            val items = pendingQobuzRemoval.value ?: return
            pendingQobuzRemoval.value = null
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val result = qobuzLibrary.remove(items)
                    if (result.hasPendingSystemDelete) {
                        val sender = qobuzLibrary.createDeleteRequest(result.pendingDeleteUris)
                        if (sender != null) {
                            pendingSystemDeleteItems = result.pendingItems
                            eventChannel.send(DownloadLibraryEvent.RequestSystemDelete(sender))
                        } else {
                            eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                        }
                    } else if (result.failedIds.isNotEmpty()) {
                        eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                    }
                    // Todas as abas e badges leem o catálogo: relê já, sem esperar o MediaStore avisar.
                    downloadedTrackCatalog.refresh()
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                }
            }
        }

        fun onSystemDeleteResult(confirmed: Boolean) {
            val pending = pendingSystemDeleteItems
            pendingSystemDeleteItems = emptyList()
            if (pending.isEmpty()) return
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val cleared = qobuzLibrary.finalizeRemoved(pending)
                    if (confirmed && cleared.size < pending.size) {
                        eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                    }
                    downloadedTrackCatalog.refresh()
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                }
            }
        }

        private val libraryResults =
            manageDownloads
                .observe()
                .map<DownloadLibraryUiModel, DownloadLibraryResult> { DownloadLibraryResult.Data(it) }
                .catch { emit(DownloadLibraryResult.Failure) }
                .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), replay = 1)

        /** Formato medido de cada download do YouTube Music, numa consulta em lote ao Room. */
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val youtubeQualities =
            libraryResults
                .map { result ->
                    (result as? DownloadLibraryResult.Data)
                        ?.library
                        ?.downloadedSections
                        ?.flatMapTo(HashSet()) { it.songIds }
                        .orEmpty()
                }.distinctUntilChanged()
                .mapLatest { ids ->
                    // O formato é gravado por música e fonte; procurar só pelo id da música não acha nada.
                    val songIdByFormatId = ids.associateBy { formatIdForSource(it, PlaybackSource.YT_MUSIC) }
                    songIdByFormatId.keys
                        .chunked(SONG_QUERY_CHUNK)
                        .flatMap { chunk -> database.formatsByIds(chunk) }
                        .mapNotNull { format ->
                            val songId = songIdByFormatId[format.id] ?: return@mapNotNull null
                            format.toAudioQuality()?.let { songId to it }
                        }.toMap()
                }.flowOn(Dispatchers.IO)
                .catch { emit(emptyMap()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

        /** Capas das faixas na fila FLAC e das que falharam: o worker só guarda título e artista. */
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val queueCovers =
            qobuzQueue
                .map { queue -> (queue.items.map { it.songId } + queue.failedItems.map { it.songId }).toSet() }
                .distinctUntilChanged()
                .mapLatest { ids ->
                    ids
                        .chunked(SONG_QUERY_CHUNK)
                        .flatMap { chunk -> database.getSongsByIds(chunk) }
                        .mapNotNull { song -> song.song.thumbnailUrl?.let { song.song.id to it } }
                        .toMap()
                }.flowOn(Dispatchers.IO)
                .catch { emit(emptyMap()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

        /** Quanto do lote atual (YouTube Music + Qobuz) já terminou. */
        val batch =
            combine(libraryResults, qobuzQueue) { result, queue ->
                currentDownloadBatch((result as? DownloadLibraryResult.Data)?.library?.batchItems.orEmpty() + queue.batchItems)
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

        /** Faixas atualmente baixadas no YouTube Music por fallback do Qobuz que ainda não têm FLAC local. */
        val fallbackUpgradeIds =
            combine(
                libraryResults,
                qobuzItemsShared,
                manageDownloads.observeFallbackBadgeIds(),
                manageDownloads.observeQobuzUnavailableIds(),
            ) { result, qobuzItems, badgeIds, unavailableIds ->
                if (badgeIds.isEmpty()) return@combine emptyList()
                val qobuzIds = qobuzItems.mapTo(hashSetOf()) { it.songId }
                val youtubeSongIds =
                    (result as? DownloadLibraryResult.Data)
                        ?.library
                        ?.downloadedSections
                        ?.firstOrNull { it.mediaType == DownloadMediaType.SONG }
                        ?.songIds
                        .orEmpty()
                // Já tentadas e o Qobuz não tem a faixa: oferecer de novo só repetia a falha sem nada acontecer.
                youtubeSongIds.filter { id -> id in badgeIds && id !in qobuzIds && id !in unavailableIds }
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .catch { emit(emptyList()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        /** Todas as faixas baixadas apenas no YouTube Music (mesmo sem badge de fallback) elegíveis para promoção a FLAC. */
        val youtubeUpgradeIds =
            combine(
                libraryResults,
                qobuzItemsShared,
                manageDownloads.observeQobuzUnavailableIds(),
            ) { result, qobuzItems, unavailableIds ->
                val qobuzIds = qobuzItems.mapTo(hashSetOf()) { it.songId }
                val youtubeSongIds =
                    (result as? DownloadLibraryResult.Data)
                        ?.library
                        ?.downloadedSections
                        ?.firstOrNull { it.mediaType == DownloadMediaType.SONG }
                        ?.songIds
                        .orEmpty()
                youtubeSongIds.filter { id -> id !in qobuzIds && id !in unavailableIds }
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .catch { emit(emptyList()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        private val actionJobs = ConcurrentHashMap<String, Job>()
        private val eventChannel = Channel<DownloadLibraryEvent>(Channel.BUFFERED)
        val events = eventChannel.receiveAsFlow()
        private val _isAuditingOrphans = MutableStateFlow(false)
        val isAuditingOrphans: kotlinx.coroutines.flow.StateFlow<Boolean> = _isAuditingOrphans.asStateFlow()

        private val screenControls =
            combine(
                query,
                isSearchActive,
                sort,
                pendingRemoval,
            ) { currentQuery, searchActive, currentSort, removalConfirmation ->
                DownloadLibraryScreenControls(
                    query = currentQuery,
                    isSearchActive = searchActive,
                    sort = currentSort,
                    pendingRemoval = removalConfirmation,
                )
            }

        private data class FilteredLibraryData(
            val rawEmpty: Boolean,
            val library: DownloadLibraryUiModel,
        )

        /**
         * Filtragem e ordenação desacopladas de [isSearchActive]/[pendingRemoval]: abrir a busca ou uma
         * confirmação não refiltra nem reordena as 700+ faixas.
         */
        private val filteredLibraryResults =
            combine(
                libraryResults,
                query,
                selectedFormat,
                sort,
                qobuzItemsShared,
            ) { result, currentQuery, format, currentSort, qobuzItems ->
                when (result) {
                    is DownloadLibraryResult.Data -> {
                        if (result.library.isEmpty) {
                            FilteredLibraryData(rawEmpty = true, library = result.library)
                        } else {
                            FilteredLibraryData(
                                rawEmpty = false,
                                library =
                                    result.library
                                        .withoutQobuzCopies(qobuzItems)
                                        .filteredBy(currentQuery)
                                        .filteredBy(format)
                                        .sortedBy(currentSort),
                            )
                        }
                    }

                    DownloadLibraryResult.Failure -> null
                }
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)

        val screenState =
            combine(
                filteredLibraryResults,
                screenControls,
            ) { result, controls ->
                when {
                    result == null -> {
                        DownloadLibraryScreenState.Error(
                            messageRes = R.string.downloads_load_failed,
                            query = controls.query,
                            isSearchActive = controls.isSearchActive,
                            sort = controls.sort,
                            pendingRemoval = controls.pendingRemoval,
                        )
                    }

                    result.rawEmpty -> {
                        DownloadLibraryScreenState.Empty(
                            query = controls.query,
                            isSearchActive = controls.isSearchActive,
                            sort = controls.sort,
                            pendingRemoval = controls.pendingRemoval,
                        )
                    }

                    else -> {
                        DownloadLibraryScreenState.Success(
                            library = result.library,
                            query = controls.query,
                            isSearchActive = controls.isSearchActive,
                            sort = controls.sort,
                            pendingRemoval = controls.pendingRemoval,
                        )
                    }
                }
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000L),
                    initialValue =
                        DownloadLibraryScreenState.Loading(
                            query = "",
                            isSearchActive = false,
                            sort = sort.value,
                        ),
                )

        /** O que aparece em "Baixadas": arquivos e downloads do YouTube na mesma ordem. */
        val downloadedItems =
            combine(qobuzDownloads, screenState) { files, state ->
                downloadedItemsOf(files, state.downloadedSongs(), state.sort)
            }.distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        private fun listedItems(): List<DownloadedItem> =
            screenState.value.let { state -> downloadedItemsOf(qobuzDownloads.value, state.downloadedSongs(), state.sort) }

        fun selectFormat(format: DownloadFormatFilter) {
            selectedFormat.value = format
        }

        fun selectQobuzGroupMode(mode: QobuzGroupMode) {
            selectedQobuzGroupMode.value = mode
        }

        fun playQobuzAlbum(group: QobuzAlbumGroup) {
            val items = group.tracks
            if (items.isEmpty()) return
            viewModelScope.launch(Dispatchers.IO) {
                val queue = qobuzMetadata(items)
                eventChannel.send(
                    DownloadLibraryEvent.PlaySong(
                        metadata = queue.first(),
                        queue = ImmutableList.copyOf(queue),
                        startIndex = 0,
                    ),
                )
            }
        }

        fun activateSearch() {
            isSearchActive.value = true
        }

        fun closeSearch() {
            query.value = ""
            isSearchActive.value = false
        }

        fun updateQuery(value: String) {
            query.value = value
        }

        fun selectSort(value: DownloadLibrarySort) {
            sort.value = value
        }

        fun open(entry: DownloadEntryUiModel) {
            val route = entry.destinationRoute
            when {
                route != null -> eventChannel.trySend(DownloadLibraryEvent.Navigate(route))
                entry.playbackMetadata != null -> playFromList(DownloadedItem.YouTube(entry))
            }
        }

        fun play(item: DownloadedItem) {
            when (item) {
                is DownloadedItem.File -> playQobuz(item.item)
                is DownloadedItem.YouTube -> open(item.entry)
            }
        }

        fun playQobuz(item: QobuzDownloadedItem) {
            warmLocalAudioIndex(item)
            playFromList(DownloadedItem.File(item))
        }

        /**
         * Toca a música com a lista mostrada inteira como fila; fora dela (busca que mudou), toca sozinha.
         * Não exige downloads do YouTube Music: sem nenhum, [screenState] fica em [DownloadLibraryScreenState.Empty].
         */
        private fun playFromList(item: DownloadedItem) {
            val listed = listedItems()
            val items = if (listed.any { it.songId == item.songId }) listed else listOf(item)
            viewModelScope.launch(Dispatchers.IO) {
                val queue = metadataOf(items)
                if (queue.isEmpty()) return@launch
                val startIndex = queue.indexOfFirst { it.id == item.songId }.coerceAtLeast(0)
                eventChannel.send(
                    DownloadLibraryEvent.PlaySong(
                        metadata = queue[startIndex],
                        queue = ImmutableList.copyOf(queue),
                        startIndex = startIndex,
                    ),
                )
            }
        }

        private fun warmLocalAudioIndex(item: QobuzDownloadedItem) {
            val uri = item.fileUri ?: return
            re.muwmix.yuma.playback.resolvers.LocalAudioIndex.warm(
                mediaId = item.songId,
                match =
                    re.muwmix.yuma.download.FlacDownloader.LocalAudioMatch(
                        uri = uri,
                        codec = item.codec?.ifBlank { "flac" } ?: "flac",
                        bitsPerSample = item.bitsPerSample,
                        sampleRateHz = item.sampleRateHz,
                        sizeBytes = item.sizeBytes,
                    ),
            )
        }

        /** Toca tudo o que está listado em Baixados (com a busca e o filtro atuais), em ordem ou embaralhado. */
        fun playAll(shuffle: Boolean) {
            val items = listedItems()
            if (items.isEmpty()) return
            viewModelScope.launch(Dispatchers.IO) {
                val listed = metadataOf(items)
                if (listed.isEmpty()) return@launch
                val queue = if (shuffle) listed.shuffled() else listed
                eventChannel.send(
                    DownloadLibraryEvent.PlaySong(
                        metadata = queue.first(),
                        queue = ImmutableList.copyOf(queue),
                        startIndex = 0,
                        queueTitleRes = R.string.downloads,
                    ),
                )
            }
        }

        private suspend fun metadataOf(items: List<DownloadedItem>): List<MediaMetadata> {
            val files = items.mapNotNull { (it as? DownloadedItem.File)?.item }
            val filesById = qobuzMetadata(files).associateBy { it.id }
            return items
                .mapNotNull { item ->
                    when (item) {
                        is DownloadedItem.File -> filesById[item.songId]
                        is DownloadedItem.YouTube -> item.entry.playbackMetadata
                    }
                }.distinctBy { it.id }
        }

        private suspend fun qobuzMetadata(items: List<QobuzDownloadedItem>): List<MediaMetadata> {
            val songsById =
                try {
                    items.map { it.songId }.chunked(SONG_QUERY_CHUNK)
                        .flatMap { database.getSongsByIds(it) }
                        .associateBy { it.song.id }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Timber.w(error, "Could not load the downloaded songs; playing with the listed names")
                    emptyMap()
                }
            return items.map { songsById[it.songId]?.toMediaMetadata() ?: it.toMediaMetadata() }
        }

        private fun QobuzDownloadedItem.toMediaMetadata(): MediaMetadata =
            MediaMetadata(
                id = songId,
                title = title,
                artists = listOfNotNull(artist.takeIf(String::isNotBlank)).map { MediaMetadata.Artist(id = null, name = it) },
                duration = durationSec.takeIf { it > 0 } ?: -1,
                thumbnailUrl = thumbnailUrl,
            )

        fun pause(entry: DownloadEntryUiModel) = runAction(entry.id) { manageDownloads.pause(entry.songIds) }
        fun resume(entry: DownloadEntryUiModel) = runAction(entry.id) { manageDownloads.resume(entry.songIds) }
        fun retryFailed(entry: DownloadEntryUiModel) = runAction("retry:${entry.id}") { manageDownloads.retryFailed(entry.songIds) }

        /** Tudo o que falhou, nas duas fontes. */
        fun retryAllFailed(songIds: Collection<String>) =
            runAction("retry:batch") {
                manageDownloads.retryFailed(songIds)
                manageDownloads.retryFailedQobuz()
            }

        /** Reenfileira no Qobuz (sem loop de fallback) as faixas baixadas em YouTube por fallback automático. */
        fun upgradeFallbackToFlac() {
            val ids = fallbackUpgradeIds.value.ifEmpty { youtubeUpgradeIds.value }
            if (ids.isEmpty()) return
            runAction("upgrade:fallback") {
                val queued = manageDownloads.upgradeFallbackToFlac(ids)
                if (queued > 0) {
                    eventChannel.send(DownloadLibraryEvent.Message(R.string.downloads_upgrade_fallback_started))
                }
            }
        }

        /** X of an entry in progress: what is already downloaded stays. */
        fun cancel(entry: DownloadEntryUiModel) = runAction(entry.id) { manageDownloads.cancel(entry.songIds) }
        fun remove(entry: DownloadEntryUiModel) = runAction(entry.id) { manageDownloads.remove(entry.songIds) }
        fun remove(section: DownloadSectionUiModel) = runAction("section:${section.mediaType}") { manageDownloads.remove(section.songIds) }

        /** Pausa as duas filas; o que já baixou fica. */
        fun pauseAll() =
            runAction("pause:all") {
                activeYouTubeSongIds().takeIf { it.isNotEmpty() }?.let(manageDownloads::pause)
                if (qobuzQueue.value.count > 0) manageDownloads.pauseQobuzQueue()
            }

        fun resumeAll() =
            runAction("pause:all") {
                activeYouTubeSongIds().takeIf { it.isNotEmpty() }?.let(manageDownloads::resume)
                if (qobuzQueue.value.isPaused) manageDownloads.resumeQobuzQueue()
            }

        private fun activeYouTubeSongIds(): List<String> =
            (screenState.value as? DownloadLibraryScreenState.Success)
                ?.library
                ?.progressSections
                ?.flatMap { it.songIds }
                ?.distinct()
                .orEmpty()

        fun cancelQobuzTrack(songId: String) = runAction("cancel:qobuz:$songId") { manageDownloads.cancelQobuzTrack(songId) }

        fun retryFailedQobuzTrack(songId: String) =
            runAction("retry:qobuz:$songId") { manageDownloads.retryFailedQobuzTrack(songId) }

        fun fallbackQobuzTrackToYouTube(item: re.muwmix.yuma.downloads.QobuzFailedItem) =
            runAction("fallback:yt:${item.songId}") {
                val ok = manageDownloads.fallbackQobuzTrackToYouTube(item)
                if (!ok) {
                    eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                }
            }

        fun dismissFailedQobuzTrack(songId: String) {
            manageDownloads.dismissFailedQobuzTrack(songId)
        }

        fun playNext(item: DownloadedItem) {
            viewModelScope.launch(Dispatchers.IO) {
                val meta = metadataOf(listOf(item)).firstOrNull() ?: return@launch
                eventChannel.send(DownloadLibraryEvent.PlayNext(meta))
            }
        }

        fun addToQueue(item: DownloadedItem) {
            viewModelScope.launch(Dispatchers.IO) {
                val meta = metadataOf(listOf(item)).firstOrNull() ?: return@launch
                eventChannel.send(DownloadLibraryEvent.AddToQueue(meta))
            }
        }

        fun openAlbum(songId: String) {
            viewModelScope.launch(Dispatchers.IO) {
                val song = runCatching { database.getSongsByIds(listOf(songId)).firstOrNull() }.getOrNull()
                val albumId = song?.album?.id ?: song?.song?.albumId
                if (!albumId.isNullOrBlank()) {
                    eventChannel.send(DownloadLibraryEvent.Navigate("album/$albumId"))
                }
            }
        }

        fun openArtist(songId: String) {
            viewModelScope.launch(Dispatchers.IO) {
                val song = runCatching { database.getSongsByIds(listOf(songId)).firstOrNull() }.getOrNull()
                val artistId = song?.artists?.firstOrNull()?.id
                if (!artistId.isNullOrBlank()) {
                    eventChannel.send(DownloadLibraryEvent.Navigate("artist/$artistId"))
                }
            }
        }

        fun auditOfflineConsistency() {
            if (_isAuditingOrphans.value) return
            _isAuditingOrphans.value = true
            runAction("audit:offline") {
                try {
                    val report = manageDownloads.auditOfflineConsistency() ?: return@runAction
                    downloadedTrackCatalog.refresh()
                    if (report.repaired == 0 && report.stalePartFilesRemoved == 0) {
                        eventChannel.send(DownloadLibraryEvent.Message(R.string.downloads_clean_orphans_clean))
                    } else {
                        eventChannel.send(
                            DownloadLibraryEvent.MessageArgs(
                                R.string.downloads_clean_orphans_result,
                                report.repaired,
                                report.stalePartFilesRemoved,
                            ),
                        )
                    }
                } finally {
                    _isAuditingOrphans.value = false
                }
            }
        }

        fun cancelAll() = runAction("cancel:all") { manageDownloads.cancelAll() }

        fun requestRemove(entry: DownloadEntryUiModel) {
            pendingRemoval.value = DownloadRemovalConfirmation.Entry(entry)
        }

        fun requestRemove(section: DownloadSectionUiModel) {
            pendingRemoval.value = DownloadRemovalConfirmation.Section(section)
        }

        fun dismissRemoveConfirmation() {
            pendingRemoval.value = null
        }

        fun confirmRemove() {
            val confirmation = pendingRemoval.value ?: return
            pendingRemoval.value = null
            when (confirmation) {
                is DownloadRemovalConfirmation.Entry -> remove(confirmation.entry)
                is DownloadRemovalConfirmation.Section -> remove(confirmation.section)
            }
        }

        private fun runAction(
            key: String,
            action: suspend () -> Unit,
        ) {
            actionJobs.remove(key)?.cancel()
            val job =
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        action()
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        // Cancelamento (nova ação com a mesma chave / tela fechada) não é falha.
                        throw cancel
                    } catch (error: Exception) {
                        eventChannel.send(DownloadLibraryEvent.Message(R.string.download_action_failed))
                    }
                }
            actionJobs[key] = job
            job.invokeOnCompletion { actionJobs.remove(key, job) }
        }

        private companion object {
            /** Abaixo do limite de parâmetros do SQLite em qualquer versão do Android. */
            const val SONG_QUERY_CHUNK = 500
        }
    }

/** Só o formato medido: sem codec conhecido não há selo. */
private fun FormatEntity.toAudioQuality(): AudioQuality? =
    audioQualityOf(
        codec = codecs.ifBlank { if ("webm" in mimeType) "opus" else "" },
        mimeType = mimeType.substringBefore(';'),
        bits = bitsPerSample ?: 0,
        sampleRateHz = sampleRate ?: 0,
        bitrateBps = bitrate,
    )
