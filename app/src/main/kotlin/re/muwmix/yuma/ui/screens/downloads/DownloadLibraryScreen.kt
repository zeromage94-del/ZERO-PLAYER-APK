/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import re.muwmix.yuma.LocalAnimationsDisabled
import re.muwmix.yuma.constants.PureBlackKey
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.constants.RemoveYoutubeCopyAfterFlacUpgradeKey
import re.muwmix.yuma.utils.rememberPreference
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.downloads.DownloadSectionUiModel
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.EmptyPlaceholder
import re.muwmix.yuma.ui.component.YumaCollapsingScaffold
import re.muwmix.yuma.ui.component.rememberCollapseProgress
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.viewmodels.DownloadLibraryEvent
import re.muwmix.yuma.viewmodels.DownloadLibraryScreenState
import re.muwmix.yuma.viewmodels.DownloadLibraryTab
import re.muwmix.yuma.viewmodels.DownloadLibraryViewModel

@Composable
fun DownloadLibraryScreen(
    navController: NavController,
    /** Como aba da barra inferior: sem Voltar, e tocar de novo na aba sobe a lista. */
    isTab: Boolean = false,
    viewModel: DownloadLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.screenState.collectAsStateWithLifecycle()
    val playerConnection = LocalPlayerConnection.current
    val snackbarHostState = remember { SnackbarHostState() }
    val tabRequest by re.muwmix.yuma.download.DownloadLibraryTabBus.request.collectAsStateWithLifecycle()
    val systemDeleteLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            viewModel.onSystemDeleteResult(result.resultCode == android.app.Activity.RESULT_OK)
        }

    // Volta do gerenciador de arquivos: o que foi apagado lá sai da lista.
    androidx.lifecycle.compose.LifecycleResumeEffect(viewModel) {
        viewModel.reconcileFiles(force = false)
        onPauseOrDispose { }
    }

    LaunchedEffect(tabRequest) {
        val pending = tabRequest ?: return@LaunchedEffect
        viewModel.selectTab(pending.tab)
        re.muwmix.yuma.download.DownloadLibraryTabBus.consume(pending.seq)
    }

    LaunchedEffect(viewModel, playerConnection) {
        viewModel.events.collect { event ->
            when (event) {
                is DownloadLibraryEvent.Message -> {
                    snackbarHostState.showSnackbar(navController.context.getString(event.messageRes))
                }

                is DownloadLibraryEvent.MessageArgs -> {
                    snackbarHostState.showSnackbar(
                        navController.context.getString(event.messageRes, event.arg1, event.arg2),
                    )
                }

                is DownloadLibraryEvent.Navigate -> {
                    navController.navigate(event.route)
                }

                is DownloadLibraryEvent.PlaySong -> {
                    playerConnection?.playQueue(
                        ListQueue(
                            title = event.queueTitleRes?.let(navController.context::getString) ?: event.metadata.title,
                            items = event.queue.map { metadata -> metadata.toMediaItem() },
                            startIndex = event.startIndex,
                        ),
                    )
                }

                is DownloadLibraryEvent.PlayNext -> {
                    playerConnection?.playNext(event.metadata.toMediaItem())
                }

                is DownloadLibraryEvent.AddToQueue -> {
                    playerConnection?.addToQueue(event.metadata.toMediaItem())
                }

                is DownloadLibraryEvent.RequestSystemDelete -> {
                    systemDeleteLauncher.launch(
                        androidx.activity.result.IntentSenderRequest.Builder(event.intentSender).build(),
                    )
                }
            }
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    DownloadLibraryScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        viewModel = viewModel,
        scrollToTop = if (isTab) backStackEntry?.savedStateHandle else null,
        onBack = if (isTab) null else ({ navController.navigateUp() }),
        onBackToMain = navController::backToMain,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadLibraryScreenContent(
    state: DownloadLibraryScreenState,
    snackbarHostState: SnackbarHostState,
    viewModel: DownloadLibraryViewModel,
    scrollToTop: SavedStateHandle?,
    onBack: (() -> Unit)?,
    onBackToMain: () -> Unit,
) {
    val selectedTab = state.selectedTab()
    val query = state.query()
    val isSearchActive = state.isSearchActive()
    val tabs = remember { DownloadLibraryTab.entries }
    val pagerState = rememberPagerState(initialPage = tabs.indexOf(selectedTab), pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val downloadedListState = rememberLazyListState()
    val progressListState = rememberLazyListState()
    val activeListState =
        if (pagerState.currentPage == DownloadLibraryTab.PROGRESS.ordinal) {
            progressListState
        } else {
            downloadedListState
        }
    val shouldScrollToTop by remember(scrollToTop) {
        scrollToTop?.getStateFlow("scrollToTop", false) ?: MutableStateFlow(false)
    }.collectAsStateWithLifecycle()
    LaunchedEffect(shouldScrollToTop) {
        if (shouldScrollToTop) {
            activeListState.animateScrollToItem(0)
            scrollToTop?.set("scrollToTop", false)
        }
    }
    val collapseProgressState = rememberCollapseProgress(activeListState)
    val animationsDisabled = LocalAnimationsDisabled.current
    val smoothCollapseProgress by animateFloatAsState(
        targetValue = collapseProgressState.value,
        animationSpec = if (animationsDisabled) snap() else tween(durationMillis = 160),
        label = "downloadCollapseProgress",
    )
    val (pureBlack) = rememberPreference(PureBlackKey, false)
    val scaffoldBackground =
        if (pureBlack) Color.Black else androidx.compose.material3.MaterialTheme.colorScheme.surface
    // Exportar para pasta: copia os arquivos baixados (YouTube e Qobuz), sem converter, para uma pasta
    // à escolha. Roda em escopo de app: sair desta tela não interrompe a cópia.
    val exportState by viewModel.exportManager.progress.collectAsStateWithLifecycle()
    val exportProgress = exportState?.let { "${it.done}/${it.total}" }
    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null || exportProgress != null) return@rememberLauncherForActivityResult
            viewModel.exportManager.start(uri)
        }

    BackHandler(enabled = isSearchActive, onBack = viewModel::closeSearch)

    LaunchedEffect(selectedTab) {
        val targetPage = tabs.indexOf(selectedTab)
        if (pagerState.settledPage != targetPage && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(targetPage)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page -> viewModel.selectTab(tabs[page]) }
    }

    YumaCollapsingScaffold(
        title = stringResource(R.string.downloads),
        modifier = Modifier
            .fillMaxSize()
            .background(scaffoldBackground),
        onBack = onBack,
        onBackLongClick = onBackToMain.takeIf { onBack != null },
        progressProvider = { smoothCollapseProgress },
        actions = {
            DownloadDuplicatesAction()
            IconButton(
                onClick = { if (exportProgress == null) exportLauncher.launch(null) },
            ) {
                if (exportProgress != null) {
                    androidx.compose.material3.Text(exportProgress.orEmpty(), style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                } else {
                    Icon(painterResource(R.drawable.snippet_folder), contentDescription = stringResource(R.string.export_downloads))
                }
            }
            DownloadLibraryActions(
                sort = state.sort,
                onSelectSortField = viewModel::selectSortField,
                onSelectSortOrder = viewModel::selectSortOrder,
                onActivateSearch = viewModel::activateSearch,
            )
        },
        searchBar =
            if (isSearchActive) {
                {
                    DownloadSearchBar(
                        query = query,
                        onQueryChange = viewModel::updateQuery,
                        onSubmitSearch = viewModel::submitSearch,
                        onCloseSearch = viewModel::closeSearch,
                        onClearQuery = viewModel::clearQuery,
                    )
                }
            } else {
                null
            },
        subHeader = {
            DownloadTabs(
                tabs = tabs,
                pagerState = pagerState,
                onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        when (state) {
            is DownloadLibraryScreenState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator()
                }
            }

            is DownloadLibraryScreenState.Error -> {
                EmptyPlaceholder(
                    icon = R.drawable.error,
                    text = stringResource(state.messageRes),
                    modifier = Modifier.padding(innerPadding),
                )
            }

            is DownloadLibraryScreenState.Empty,
            is DownloadLibraryScreenState.Success,
            -> {
                val downloadedSections = (state as? DownloadLibraryScreenState.Success)?.library?.downloadedSections.orEmpty()
                val progressSections = (state as? DownloadLibraryScreenState.Success)?.library?.progressSections.orEmpty()
                val youtubeCodecLabels by viewModel.youtubeCodecLabels.collectAsStateWithLifecycle()
                val fallbackBadgeIds by viewModel.fallbackBadgeIds.collectAsStateWithLifecycle()
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalYoutubeCodecLabels provides youtubeCodecLabels,
                    LocalFallbackBadgeIds provides fallbackBadgeIds,
                ) {
                    DownloadPager(
                        pagerState = pagerState,
                        query = query,
                        downloadedSections = downloadedSections,
                        progressSections = progressSections,
                        downloadedListState = downloadedListState,
                        progressListState = progressListState,
                        contentPadding = innerPadding,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }

    state.pendingRemoval?.let { removal ->
        DownloadRemovalConfirmationDialog(
            pendingRemoval = removal,
            onConfirm = viewModel::confirmRemove,
            onDismiss = viewModel::dismissRemoveConfirmation,
        )
    }
    val pendingQobuzRemoval by viewModel.pendingQobuzRemoval.collectAsStateWithLifecycle()
    pendingQobuzRemoval?.let { items ->
        re.muwmix.yuma.ui.screens.playlist.download.ConfirmRemoveCollectionDownloadsDialog(
            trackCount = items.size,
            onConfirm = viewModel::confirmRemoveQobuz,
            onDismiss = viewModel::dismissRemoveQobuz,
        )
    }
}

@Composable
private fun DownloadPager(
    pagerState: PagerState,
    query: String,
    downloadedSections: List<DownloadSectionUiModel>,
    progressSections: List<DownloadSectionUiModel>,
    downloadedListState: LazyListState,
    progressListState: LazyListState,
    contentPadding: PaddingValues,
    viewModel: DownloadLibraryViewModel,
) {
    val qobuzItems by viewModel.qobuzDownloads.collectAsStateWithLifecycle()
    val qobuzAlbumGroups by viewModel.qobuzAlbumGroups.collectAsStateWithLifecycle()
    val qobuzGroupMode by viewModel.qobuzGroupMode.collectAsStateWithLifecycle()
    val qobuzQueue by viewModel.qobuzQueue.collectAsStateWithLifecycle()
    val notMetRequirements by viewModel.notMetRequirements.collectAsStateWithLifecycle()
    val isAuditingOrphans by viewModel.isAuditingOrphans.collectAsStateWithLifecycle()
    val batch by viewModel.batch.collectAsStateWithLifecycle()
    val formatFilter by viewModel.formatFilter.collectAsStateWithLifecycle()
    val fallbackUpgradeIds by viewModel.fallbackUpgradeIds.collectAsStateWithLifecycle()
    val youtubeUpgradeIds by viewModel.youtubeUpgradeIds.collectAsStateWithLifecycle()
    val upgradeCandidateIds = fallbackUpgradeIds.ifEmpty { youtubeUpgradeIds }
    val canDownloadFlac = re.muwmix.yuma.utils.rememberCanDownloadFlac()
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    var showUpgradeConfirm by remember { mutableStateOf(false) }
    var detailsItem by remember { mutableStateOf<re.muwmix.yuma.download.QobuzDownloadedItem?>(null) }
    var addToPlaylistItem by remember { mutableStateOf<re.muwmix.yuma.download.QobuzDownloadedItem?>(null) }
    val (removeYtAfterUpgrade, onRemoveYtAfterUpgrade) = rememberPreference(RemoveYoutubeCopyAfterFlacUpgradeKey, true)
    detailsItem?.let { item ->
        QobuzFileDetailsDialog(
            item = item,
            onDismiss = { detailsItem = null },
        )
    }
    addToPlaylistItem?.let { item ->
        re.muwmix.yuma.ui.menu.AddToPlaylistDialog(
            isVisible = true,
            allowSyncing = false,
            onGetSong = { listOf(item.songId) },
            onDismiss = { addToPlaylistItem = null },
        )
    }
    if (showUpgradeConfirm && upgradeCandidateIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showUpgradeConfirm = false },
            title = { Text(stringResource(R.string.downloads_upgrade_fallback_dialog_title)) },
            text = {
                Column {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(
                            R.plurals.downloads_upgrade_fallback_dialog_body,
                            upgradeCandidateIds.size,
                            upgradeCandidateIds.size,
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onRemoveYtAfterUpgrade(!removeYtAfterUpgrade) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = removeYtAfterUpgrade,
                            onCheckedChange = onRemoveYtAfterUpgrade,
                        )
                        Text(
                            text = stringResource(R.string.downloads_upgrade_fallback_remove_yt_option),
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUpgradeConfirm = false
                        viewModel.upgradeFallbackToFlac()
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpgradeConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
    HorizontalPager(
        state = pagerState,
        beyondViewportPageCount = 1,
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.Top,
    ) { page ->
        val inProgress = page == DownloadLibraryTab.PROGRESS.ordinal
        DownloadSections(
            sections = if (inProgress) progressSections else downloadedSections,
            inProgress = inProgress,
            query = query,
            listState = if (inProgress) progressListState else downloadedListState,
            contentPadding = contentPadding,
            onOpenEntry = viewModel::open,
            onPauseEntry = viewModel::pause,
            onResumeEntry = viewModel::resume,
            onCancelEntry = viewModel::cancel,
            onRequestRemoveEntry = viewModel::requestRemove,
            onPauseSection = viewModel::pause,
            onResumeSection = viewModel::resume,
            onRequestRemoveSection = viewModel::requestRemove,
            onRetryFailedEntry = viewModel::retryFailed,
            onRetryAllFailed = viewModel::retryAllFailed,
            qobuzItems = qobuzItems,
            qobuzAlbumGroups = qobuzAlbumGroups,
            qobuzGroupMode = qobuzGroupMode,
            onToggleQobuzGroupMode = {
                viewModel.selectQobuzGroupMode(
                    if (qobuzGroupMode == re.muwmix.yuma.viewmodels.QobuzGroupMode.TRACKS) {
                        re.muwmix.yuma.viewmodels.QobuzGroupMode.ALBUMS
                    } else {
                        re.muwmix.yuma.viewmodels.QobuzGroupMode.TRACKS
                    },
                )
            },
            onPlayQobuzAlbum = viewModel::playQobuzAlbum,
            onPlayQobuz = viewModel::playQobuz,
            onPlayQobuzNext = viewModel::playQobuzNext,
            onAddQobuzToQueue = viewModel::addQobuzToQueue,
            onAddQobuzToPlaylist = { addToPlaylistItem = it },
            onGoToQobuzAlbum = viewModel::navigateToQobuzAlbum,
            onGoToQobuzArtist = viewModel::navigateToQobuzArtist,
            onShareQobuz = { item ->
                val uri = item.fileUri ?: return@DownloadSections
                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "audio/*"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    putExtra(android.content.Intent.EXTRA_SUBJECT, item.title)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(
                        android.content.Intent.createChooser(shareIntent, resources.getString(R.string.share)),
                    )
                }
            },
            onShowQobuzDetails = { detailsItem = it },
            onRemoveQobuz = viewModel::requestRemoveQobuz,
            qobuzQueue = qobuzQueue,
            notMetRequirements = notMetRequirements,
            onPauseQobuzQueue = viewModel::pauseQobuzQueue,
            onResumeQobuzQueue = viewModel::resumeQobuzQueue,
            onCancelQobuzTrack = viewModel::cancelQobuzTrack,
            onRetryFailedQobuzTrack = { viewModel.retryFailedQobuzTrack(it.songId) },
            onFallbackQobuzTrackToYouTube = viewModel::fallbackQobuzTrackToYouTube,
            onDismissFailedQobuzTrack = { viewModel.dismissFailedQobuzTrack(it.songId) },
            onCancelQobuzQueue = viewModel::cancelQobuzQueue,
            onCancelAll = viewModel::cancelAll,
            batch = batch,
            formatFilter = formatFilter,
            onSelectFormat = viewModel::selectFormat,
            onPlayAll = { viewModel.playAll(shuffle = false) },
            onShuffleAll = { viewModel.playAll(shuffle = true) },
            fallbackUpgradeCount = if (canDownloadFlac) upgradeCandidateIds.size else 0,
            onUpgradeFallbackToFlac = { showUpgradeConfirm = true },
            onCleanOrphans = viewModel::auditOfflineConsistency,
            isAuditingOrphans = isAuditingOrphans,
        )
    }
}

private fun DownloadLibraryScreenState.selectedTab(): DownloadLibraryTab =
    when (this) {
        is DownloadLibraryScreenState.Loading -> selectedTab
        is DownloadLibraryScreenState.Success -> selectedTab
        is DownloadLibraryScreenState.Empty -> selectedTab
        is DownloadLibraryScreenState.Error -> selectedTab
    }

private fun DownloadLibraryScreenState.query(): String =
    when (this) {
        is DownloadLibraryScreenState.Loading -> query
        is DownloadLibraryScreenState.Success -> query
        is DownloadLibraryScreenState.Empty -> query
        is DownloadLibraryScreenState.Error -> query
    }

private fun DownloadLibraryScreenState.isSearchActive(): Boolean =
    when (this) {
        is DownloadLibraryScreenState.Loading -> isSearchActive
        is DownloadLibraryScreenState.Success -> isSearchActive
        is DownloadLibraryScreenState.Empty -> isSearchActive
        is DownloadLibraryScreenState.Error -> isSearchActive
    }
