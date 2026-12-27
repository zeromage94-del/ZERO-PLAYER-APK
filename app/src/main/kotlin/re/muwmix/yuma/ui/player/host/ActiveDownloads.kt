package re.muwmix.yuma.ui.player.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkManager
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.download.PlaylistDownloadPhase
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.scaffold.isActiveDownload

/** Há download na fila, baixando ou sendo identificado, do YouTube Music ou em FLAC. */
@Composable
internal fun rememberHasActiveDownloads(): State<Boolean> {
    val context = LocalContext.current.applicationContext
    val downloadUtil = LocalDownloadUtil.current
    return remember(context, downloadUtil) {
        combine(
            downloadUtil.downloads.map { downloads -> downloads.values.any { it.isActiveDownload() } },
            WorkManager.getInstance(context)
                .getWorkInfosByTagFlow(FlacDownloader.TAG)
                .map { works -> works.any { !it.state.isFinished } },
            PlaylistDownloadCoordinator.jobs
                .map { jobs -> jobs.values.any { it.phase == PlaylistDownloadPhase.IDENTIFYING } },
        ) { youtube, flac, identifying -> youtube || flac || identifying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
}
