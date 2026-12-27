/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.ui.component.YumaBackButton
import re.muwmix.yuma.ui.component.YumaDropdownMenu
import re.muwmix.yuma.ui.component.YumaDropdownMenuItem
import re.muwmix.yuma.viewmodels.DownloadLibraryScreenState
import re.muwmix.yuma.viewmodels.DownloadLibraryViewModel

/** Título com buscar e o menu do que se faz de vez em quando. */
@Composable
internal fun DownloadsTopBar(
    state: DownloadLibraryScreenState,
    viewModel: DownloadLibraryViewModel,
    onBack: (() -> Unit)?,
    onBackToMain: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal))
            .statusBarsPadding()
            .height(AppBarHeight)
            .padding(start = if (onBack == null) 16.dp else 4.dp, end = 4.dp),
    ) {
        if (onBack != null) {
            YumaBackButton(onClick = onBack, onLongClick = onBackToMain)
        }
        Text(
            text = stringResource(R.string.downloads),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.headlineMedium.fontSize),
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        IconButton(onClick = { if (state.isSearchActive) viewModel.closeSearch() else viewModel.activateSearch() }) {
            Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.search_downloads))
        }
        DownloadDuplicatesAction { isSearchingDuplicates, onFindDuplicates ->
            DownloadsMenu(state, viewModel, isSearchingDuplicates, onFindDuplicates)
        }
    }
}

@Composable
private fun DownloadsMenu(
    state: DownloadLibraryScreenState,
    viewModel: DownloadLibraryViewModel,
    isSearchingDuplicates: Boolean,
    onFindDuplicates: () -> Unit,
) {
    val files by viewModel.qobuzDownloads.collectAsStateWithLifecycle()
    val isAuditingOrphans by viewModel.isAuditingOrphans.collectAsStateWithLifecycle()
    // Exportar copia os arquivos baixados, sem converter, para uma pasta à escolha. Roda em escopo de
    // app: sair desta tela não interrompe a cópia.
    val export by viewModel.exportManager.progress.collectAsStateWithLifecycle()
    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null && export == null) viewModel.exportManager.start(uri)
        }
    val youtubeSongs =
        (state as? DownloadLibraryScreenState.Success)
            ?.library
            ?.downloadedSections
            ?.firstOrNull { it.mediaType == DownloadMediaType.SONG }
    val isWorking = export != null || isSearchingDuplicates || isAuditingOrphans
    var isOpen by remember { mutableStateOf(false) }

    @Composable
    fun item(label: String, onClick: () -> Unit) =
        YumaDropdownMenuItem(
            text = label,
            selected = false,
            onClick = {
                isOpen = false
                onClick()
            },
        )

    Box(contentAlignment = Alignment.Center) {
        IconButton(onClick = { isOpen = true }) {
            Icon(painterResource(R.drawable.more_vert), contentDescription = stringResource(R.string.more_options))
        }
        if (isWorking) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
        }
        YumaDropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            val progress = export
            if (progress == null) {
                item(stringResource(R.string.export_downloads)) { exportLauncher.launch(null) }
            } else {
                item(stringResource(R.string.downloads_exporting, progress.done, progress.total)) {}
            }
            item(stringResource(R.string.cleanup_copies)) { if (!isSearchingDuplicates) onFindDuplicates() }
            item(
                stringResource(if (isAuditingOrphans) R.string.downloads_clean_orphans_running else R.string.downloads_clean_orphans),
                viewModel::auditOfflineConsistency,
            )
            if (files.isNotEmpty()) {
                item(stringResource(R.string.downloads_remove_listed_files, files.size)) { viewModel.requestRemoveQobuz(files) }
            }
            if (youtubeSongs != null) {
                item(stringResource(R.string.downloads_remove_listed_youtube, youtubeSongs.entries.size)) {
                    viewModel.requestRemove(youtubeSongs)
                }
            }
        }
    }
}
