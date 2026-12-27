/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.downloads

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import re.muwmix.yuma.constants.LocalSongsExcludedFoldersKey
import re.muwmix.yuma.constants.LocalSongsIncludedFoldersKey
import re.muwmix.yuma.constants.LocalSongsMinDurationSecondsKey
import re.muwmix.yuma.localmedia.LocalSongScanConfig
import re.muwmix.yuma.localmedia.LocalSongsViewModel
import re.muwmix.yuma.ui.screens.library.local.LocalDuplicatesAction
import re.muwmix.yuma.utils.rememberPreference

/**
 * A mesma busca "Excluir duplicatas inferiores" de Arquivos locais, no menu da tela Downloads. Depois de apagar,
 * varre o aparelho com a configuração de Arquivos locais para a lista não mostrar arquivos que sumiram.
 */
@Composable
internal fun DownloadDuplicatesAction(
    localSongsViewModel: LocalSongsViewModel = hiltViewModel(),
    trigger: @Composable (isBusy: Boolean, onStart: () -> Unit) -> Unit,
) {
    val (minimumDurationSeconds) = rememberPreference(LocalSongsMinDurationSecondsKey, 0)
    val (includedFolders) = rememberPreference(LocalSongsIncludedFoldersKey, emptySet<String>())
    val (excludedFolders) = rememberPreference(LocalSongsExcludedFoldersKey, emptySet<String>())
    LocalDuplicatesAction(
        onFinished = {
            localSongsViewModel.scanDevice(
                LocalSongScanConfig(
                    minimumDurationSeconds = minimumDurationSeconds,
                    includedFolders = includedFolders,
                    excludedFolders = excludedFolders,
                ),
            )
        },
        trigger = trigger,
    )
}
