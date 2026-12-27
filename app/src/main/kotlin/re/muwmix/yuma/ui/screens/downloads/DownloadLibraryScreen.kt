/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.PureBlackKey
import re.muwmix.yuma.constants.RemoveYoutubeCopyAfterFlacUpgradeKey
import re.muwmix.yuma.download.QobuzDownloadedItem
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.component.ZeroStateKind
import re.muwmix.yuma.ui.component.ZeroStatePanel
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.screens.library.LibrarySearchField
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.rememberCanDownloadFlac
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.viewmodels.DownloadLibraryEvent
import re.muwmix.yuma.viewmodels.DownloadLibraryScreenState
import re.muwmix.yuma.viewmodels.DownloadLibraryViewModel
import re.muwmix.yuma.viewmodels.DownloadedItem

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
    val gridState = rememberLazyGridState()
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
        // Aviso ou notificação: a fila e as falhas ficam no topo da lista.
        gridState.scrollToItem(0)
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
    val scrollToTop = if (isTab) backStackEntry?.savedStateHandle else null
    val shouldScrollToTop by remember(scrollToTop) {
        scrollToTop?.getStateFlow("scrollToTop", false) ?: MutableStateFlow(false)
    }.collectAsStateWithLifecycle()
    LaunchedEffect(shouldScrollToTop) {
        if (shouldScrollToTop) {
            gridState.animateScrollToItem(0)
            scrollToTop?.set("scrollToTop", false)
        }
    }

    DownloadLibraryContent(
        state = state,
        snackbarHostState = snackbarHostState,
        gridState = gridState,
        viewModel = viewModel,
        onBack = if (isTab) null else ({ navController.navigateUp() }),
        onBackToMain = navController::backToMain,
    )
}

@Composable
private fun DownloadLibraryContent(
    state: DownloadLibraryScreenState,
    snackbarHostState: SnackbarHostState,
    gridState: LazyGridState,
    viewModel: DownloadLibraryViewModel,
    onBack: (() -> Unit)?,
    onBackToMain: () -> Unit,
) {
    val context = LocalContext.current
    val shareLabel = stringResource(R.string.share)
    var detailsItem by remember { mutableStateOf<QobuzDownloadedItem?>(null) }
    var addToPlaylistItem by remember { mutableStateOf<DownloadedItem?>(null) }
    var showUpgradeConfirm by remember { mutableStateOf(false) }
    val fallbackUpgradeIds by viewModel.fallbackUpgradeIds.collectAsStateWithLifecycle()
    val youtubeUpgradeIds by viewModel.youtubeUpgradeIds.collectAsStateWithLifecycle()
    val upgradeCandidateIds = fallbackUpgradeIds.ifEmpty { youtubeUpgradeIds }
    val canDownloadFlac = rememberCanDownloadFlac()
    val (pureBlack) = rememberPreference(PureBlackKey, false)
    val actions =
        remember(context, shareLabel) {
            DownloadItemActions(
                onAddToPlaylist = { addToPlaylistItem = it },
                onShare = { context.shareAudio(it, shareLabel) },
                onShowDetails = { detailsItem = it },
            )
        }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (pureBlack) Color.Black else MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxSize()) {
            DownloadsTopBar(state, viewModel, onBack, onBackToMain)
            if (state.isSearchActive) {
                LibrarySearchField(
                    text = state.query,
                    hint = stringResource(R.string.search_downloads),
                    onTextChange = viewModel::updateQuery,
                    onClose = viewModel::closeSearch,
                )
            }
            if (state is DownloadLibraryScreenState.Error) {
                ZeroStatePanel(stringResource(state.messageRes), R.drawable.error, kind = ZeroStateKind.Error)
            } else {
                DownloadList(
                    state = state,
                    gridState = gridState,
                    viewModel = viewModel,
                    actions = actions,
                    onUpgradeToFlac = { showUpgradeConfirm = true },
                    upgradeCount = if (canDownloadFlac) upgradeCandidateIds.size else 0,
                )
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom)),
        )
    }

    DownloadDialogs(
        detailsItem = detailsItem,
        onCloseDetails = { detailsItem = null },
        addToPlaylistItem = addToPlaylistItem,
        onCloseAddToPlaylist = { addToPlaylistItem = null },
        upgradeCount = if (showUpgradeConfirm) upgradeCandidateIds.size else 0,
        onCloseUpgrade = { showUpgradeConfirm = false },
        viewModel = viewModel,
    )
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
private fun DownloadDialogs(
    detailsItem: QobuzDownloadedItem?,
    onCloseDetails: () -> Unit,
    addToPlaylistItem: DownloadedItem?,
    onCloseAddToPlaylist: () -> Unit,
    upgradeCount: Int,
    onCloseUpgrade: () -> Unit,
    viewModel: DownloadLibraryViewModel,
) {
    val (removeYtAfterUpgrade, onRemoveYtAfterUpgrade) = rememberPreference(RemoveYoutubeCopyAfterFlacUpgradeKey, true)
    detailsItem?.let { item ->
        QobuzFileDetailsDialog(
            item = item,
            onDismiss = onCloseDetails,
        )
    }
    addToPlaylistItem?.let { item ->
        re.muwmix.yuma.ui.menu.AddToPlaylistDialog(
            isVisible = true,
            allowSyncing = false,
            onGetSong = { listOf(item.songId) },
            onDismiss = onCloseAddToPlaylist,
        )
    }
    if (upgradeCount > 0) {
        AlertDialog(
            onDismissRequest = onCloseUpgrade,
            title = { Text(stringResource(R.string.downloads_upgrade_fallback_dialog_title)) },
            text = {
                Column {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(
                            R.plurals.downloads_upgrade_fallback_dialog_body,
                            upgradeCount,
                            upgradeCount,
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
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCloseUpgrade()
                        viewModel.upgradeFallbackToFlac()
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = onCloseUpgrade) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

private fun Context.shareAudio(item: QobuzDownloadedItem, chooserTitle: String) {
    val uri = item.fileUri ?: return
    val shareIntent =
        Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    runCatching { startActivity(Intent.createChooser(shareIntent, chooserTitle)) }
}
