/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.scaffold

import android.net.Uri
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.download.DownloadBatchSummary
import re.muwmix.yuma.download.DownloadDestination
import re.muwmix.yuma.download.DownloadDestinationTracker
import re.muwmix.yuma.download.DownloadLibraryTabBus
import re.muwmix.yuma.download.DownloadPopupClickAction
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.PlaylistDownloadCoordinator
import re.muwmix.yuma.download.PlaylistDownloadPhase
import re.muwmix.yuma.download.isSameDownloadDestinationRoute
import re.muwmix.yuma.download.resolveConcreteNavRoute
import re.muwmix.yuma.download.resolveDownloadPopupAction
import re.muwmix.yuma.extensions.toMediaItem
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playback.queues.ListQueue
import re.muwmix.yuma.ui.main.LocalDatabase
import re.muwmix.yuma.ui.navigation.SettingsRoutes
import re.muwmix.yuma.viewmodels.DownloadLibraryTab
import java.util.UUID
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import re.muwmix.yuma.BuildConfig
import re.muwmix.yuma.R
import re.muwmix.yuma.app.init.SplashGate
import re.muwmix.yuma.constants.AppBarHeight
import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.defaultUpdateChannel
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.network.NetworkBannerUiState
import re.muwmix.yuma.storage.BackupCategory
import re.muwmix.yuma.storage.BackupRestoreViewModel
import re.muwmix.yuma.ui.component.BottomSheetMenu
import re.muwmix.yuma.ui.component.BottomSheetPage
import re.muwmix.yuma.ui.component.DownloadBatchSummaryPopup
import re.muwmix.yuma.ui.component.DownloadPopupState
import re.muwmix.yuma.ui.component.LocalBottomSheetPageState
import re.muwmix.yuma.ui.component.LocalMenuState
import re.muwmix.yuma.ui.component.MarkdownText
import re.muwmix.yuma.ui.component.NetworkStatusBanner
import re.muwmix.yuma.ui.component.SineWaveLine
import re.muwmix.yuma.ui.component.ZeroLogo
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.ui.menu.YouTubeSongMenu
import re.muwmix.yuma.ui.utils.sendRemoveDownloads
import re.muwmix.yuma.utils.UpdateNotificationManager
import re.muwmix.yuma.utils.Updater
import kotlin.time.Duration.Companion.days

private const val BATCH_GRACE_MS = 5_000L

@Composable
fun BoxScope.GlobalDialogsHost(
    navController: NavController,
    networkBannerState: NetworkBannerUiState,
    pendingBackupRestoreUri: Uri?,
    onDismissBackupRestore: () -> Unit,
    splashDone: Boolean,
    shouldShowTopBar: Boolean = false,
    topInset: Dp = WindowInsets.systemBars.asPaddingValues().calculateTopPadding(),
    updateChannel: UpdateChannel = defaultUpdateChannel,
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
    onExpandPlayer: () -> Unit = {},
    onCollapsePlayer: () -> Unit = {},
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val downloadUtil = LocalDownloadUtil.current
    val downloads by downloadUtil.downloads.collectAsStateWithLifecycle()
    val downloadProgress by downloadUtil.downloadProgress.collectAsStateWithLifecycle()
    val batchSummary by downloadUtil.batchSummary.collectAsStateWithLifecycle()
    val downloadDestination by DownloadDestinationTracker.current.collectAsStateWithLifecycle()
    val coordinatorJobs by PlaylistDownloadCoordinator.jobs.collectAsStateWithLifecycle()
    val qobuzWorkInfos by remember(context) {
        WorkManager.getInstance(context.applicationContext)
            .getWorkInfosByTagFlow(FlacDownloader.TAG)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    var batchTrackedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var qobuzTrackedIds by remember { mutableStateOf<Set<UUID>>(emptySet()) }
    var qobuzSummary by remember { mutableStateOf<DownloadBatchSummary?>(null) }
    var activeSessionDismissed by remember { mutableStateOf(false) }

    val activeDownloadIds =
        remember(downloads) {
            downloads.filterValues { it.isActiveDownload() }.keys
        }
    val activeQobuzIds =
        remember(qobuzWorkInfos) {
            qobuzWorkInfos
                .asSequence()
                .filter { !it.state.isFinished }
                .map { it.id }
                .toSet()
        }
    val identifyingJobs =
        remember(coordinatorJobs) {
            coordinatorJobs.values.filter { it.phase == PlaylistDownloadPhase.IDENTIFYING }
        }
    val hasAnyActiveWork = activeDownloadIds.isNotEmpty() || activeQobuzIds.isNotEmpty() || identifyingJobs.isNotEmpty()

    // O destino registrado é o do último pedido com nome; downloads que não registram nada (fila do
    // player, por exemplo) herdavam o título e o formato dele: "Baixando FLAC · Boléro" numa playlist
    // inteira do YouTube. Só vale enquanto a faixa ou a playlist registrada está de fato na fila.
    val activeQobuzSongIds =
        remember(qobuzWorkInfos) {
            qobuzWorkInfos
                .asSequence()
                .filter { !it.state.isFinished }
                .flatMap { info -> info.tags.asSequence() }
                .filter { it.startsWith(FlacDownloader.SONG_TAG_PREFIX) }
                .map { it.removePrefix(FlacDownloader.SONG_TAG_PREFIX) }
                .toSet()
        }
    var shownDestination by remember { mutableStateOf<DownloadDestination?>(null) }
    LaunchedEffect(downloadDestination, activeDownloadIds, activeQobuzSongIds, coordinatorJobs, hasAnyActiveWork) {
        val destination = downloadDestination
        val isCurrent =
            when (destination) {
                is DownloadDestination.SingleTrack ->
                    destination.songId in activeDownloadIds || destination.songId in activeQobuzSongIds
                is DownloadDestination.Collection ->
                    coordinatorJobs[destination.jobId]?.let { job ->
                        job.phase == PlaylistDownloadPhase.IDENTIFYING ||
                            job.trackedIds.any { it in activeDownloadIds || it in activeQobuzSongIds }
                    } == true
                null -> false
            }
        when {
            isCurrent -> shownDestination = destination
            // Fila ativa de outra origem: sem título em vez do título de outro pedido.
            hasAnyActiveWork -> shownDestination = null
            // Lote terminou: mantém o último destino válido para o resumo e o "Abrir".
        }
    }

    LaunchedEffect(activeDownloadIds) {
        if (activeDownloadIds.isEmpty()) {
            // Playlists entram na fila uma faixa por vez: espera um pouco antes de zerar o lote,
            // senão o aviso recomeça em "0 de 1" a cada faixa.
            delay(BATCH_GRACE_MS)
            batchTrackedIds = emptySet()
            if (activeQobuzIds.isEmpty() && identifyingJobs.isEmpty()) {
                activeSessionDismissed = false
            }
        } else {
            if (batchTrackedIds.isEmpty() && qobuzTrackedIds.isEmpty()) {
                activeSessionDismissed = false
                downloadUtil.dismissBatchSummary()
                qobuzSummary = null
            }
            batchTrackedIds = batchTrackedIds + activeDownloadIds
        }
    }

    LaunchedEffect(activeQobuzIds, qobuzWorkInfos, identifyingJobs.size) {
        if (activeQobuzIds.isNotEmpty()) {
            if (qobuzTrackedIds.isEmpty() && batchTrackedIds.isEmpty()) {
                activeSessionDismissed = false
                downloadUtil.dismissBatchSummary()
                qobuzSummary = null
            }
            qobuzTrackedIds = qobuzTrackedIds + activeQobuzIds
        } else if (qobuzTrackedIds.isNotEmpty() && identifyingJobs.isEmpty()) {
            val trackedSnapshot = qobuzTrackedIds
            val byId = qobuzWorkInfos.associateBy { it.id }
            var completed = 0
            var failed = 0
            var cancelled = 0
            var hiRes24Bit = 0
            var cd16Bit = 0
            var youtubeFallback = 0
            for (id in trackedSnapshot) {
                val info = byId[id] ?: continue
                when (info.state) {
                    WorkInfo.State.SUCCEEDED -> {
                        completed++
                        val ext = info.outputData.getString(FlacDownloader.OUT_EXT).orEmpty()
                        val bits = info.outputData.getInt(FlacDownloader.OUT_BITS_PER_SAMPLE, 16)
                        val fallbackSrc = info.outputData.getString(FlacDownloader.OUT_FALLBACK_SOURCE)
                        when {
                            fallbackSrc == FlacDownloader.FALLBACK_SOURCE_YOUTUBE -> youtubeFallback++
                            ext.equals("flac", ignoreCase = true) && bits >= 24 -> hiRes24Bit++
                            ext.equals("flac", ignoreCase = true) -> cd16Bit++
                        }
                    }
                    WorkInfo.State.FAILED -> {
                        val fallbackSrc = info.outputData.getString(FlacDownloader.OUT_FALLBACK_SOURCE)
                        if (fallbackSrc == FlacDownloader.FALLBACK_SOURCE_YOUTUBE) {
                            youtubeFallback++
                        } else {
                            failed++
                        }
                    }
                    WorkInfo.State.CANCELLED -> cancelled++
                    else -> Unit
                }
            }
            if (completed + failed + youtubeFallback > 0 && cancelled < trackedSnapshot.size) {
                qobuzSummary =
                    DownloadBatchSummary(
                        completed = completed,
                        failed = failed,
                        timestampMs = System.currentTimeMillis(),
                        hiRes24Bit = hiRes24Bit,
                        cd16Bit = cd16Bit,
                        youtubeFallback = youtubeFallback,
                    )
            }
            qobuzTrackedIds = emptySet()
            if (activeDownloadIds.isEmpty()) {
                activeSessionDismissed = false
            }
        }
    }

    val effectiveSummary =
        remember(batchSummary, qobuzSummary) {
            when {
                batchSummary != null && qobuzSummary != null ->
                    if (qobuzSummary!!.timestampMs >= batchSummary!!.timestampMs) qobuzSummary else batchSummary
                else -> batchSummary ?: qobuzSummary
            }
        }

    val downloadPopupState =
        remember(
            downloads,
            downloadProgress,
            activeDownloadIds,
            batchTrackedIds,
            qobuzWorkInfos,
            activeQobuzIds,
            qobuzTrackedIds,
            identifyingJobs,
            activeSessionDismissed,
            effectiveSummary,
            shownDestination,
        ) {
            val contextLabel = shownDestination?.title?.takeIf(String::isNotBlank)
            val formatLabel =
                shownDestination?.formatLabel?.takeIf(String::isNotBlank)
                    ?: when {
                        activeQobuzIds.isNotEmpty() -> "FLAC"
                        activeDownloadIds.isNotEmpty() -> "YouTube"
                        else -> null
                    }
            val ytActiveOrGrace = activeDownloadIds.isNotEmpty() || (batchTrackedIds.isNotEmpty() && batchSummary == null)
            val qobuzActive = activeQobuzIds.isNotEmpty()
            val identifyingActive = identifyingJobs.isNotEmpty()

            when {
                !activeSessionDismissed && (ytActiveOrGrace || qobuzActive || identifyingActive) -> {
                    val ytTrackedIds = batchTrackedIds + activeDownloadIds
                    val qobuzTracked = qobuzTrackedIds + activeQobuzIds
                    val qobuzById = if (qobuzTracked.isNotEmpty()) qobuzWorkInfos.associateBy { it.id } else emptyMap()

                    var totalCount = ytTrackedIds.size + qobuzTracked.size
                    var finishedCount = 0
                    var progressSum = 0f

                    ytTrackedIds.forEach { id ->
                        val download = downloads[id]
                        when (download?.state) {
                            Download.STATE_COMPLETED,
                            Download.STATE_FAILED,
                            -> {
                                finishedCount++
                                progressSum += 1f
                            }

                            Download.STATE_QUEUED,
                            Download.STATE_DOWNLOADING,
                            Download.STATE_RESTARTING,
                            -> {
                                val itemProgress =
                                    (downloadProgress[id] ?: download.percentDownloaded)
                                        .takeIf { it >= 0f }
                                        ?.div(100f)
                                        ?: 0f
                                progressSum += itemProgress.coerceIn(0f, 1f)
                            }

                            else -> Unit
                        }
                    }

                    qobuzTracked.forEach { id ->
                        val info = qobuzById[id]
                        when (info?.state) {
                            WorkInfo.State.SUCCEEDED,
                            WorkInfo.State.FAILED,
                            WorkInfo.State.CANCELLED,
                            -> {
                                finishedCount++
                                progressSum += 1f
                            }

                            WorkInfo.State.RUNNING -> {
                                val p = info.progress.getInt("progress", 0).coerceIn(0, 100) / 100f
                                progressSum += p
                            }

                            else -> Unit
                        }
                    }

                    // Se o coordenador ainda está identificando faixas da playlist, usa o total real da playlist.
                    if (identifyingActive) {
                        val idTotal = identifyingJobs.sumOf { it.total }
                        val idProcessed = identifyingJobs.sumOf { it.processed }
                        if (idTotal > totalCount) {
                            totalCount = idTotal
                        }
                        if (ytTrackedIds.isEmpty() && qobuzTracked.isEmpty() && idTotal > 0) {
                            progressSum = (idProcessed.toFloat() / idTotal.toFloat()) * 0.2f
                        }
                    }

                    val safeTotal = totalCount.coerceAtLeast(1)
                    DownloadPopupState.Active(
                        activeCount = (activeDownloadIds.size + activeQobuzIds.size + identifyingJobs.size).coerceAtLeast(1),
                        finishedCount = finishedCount.coerceAtMost(safeTotal),
                        totalCount = safeTotal,
                        progress = (progressSum / safeTotal).coerceIn(0f, 1f),
                        contextLabel = contextLabel,
                        formatLabel = formatLabel,
                    )
                }

                !hasAnyActiveWork && effectiveSummary != null -> {
                    DownloadPopupState.Summary(
                        summary = effectiveSummary,
                        contextLabel = contextLabel,
                        formatLabel = formatLabel,
                    )
                }

                else -> null
            }
        }
    val bottomSheetPageState = LocalBottomSheetPageState.current
    val menuState = LocalMenuState.current
    val uriHandler = LocalUriHandler.current

    var latestVersionName by remember { mutableStateOf(BuildConfig.VERSION_NAME) }
    var latestUpdateChannel by remember { mutableStateOf(defaultUpdateChannel) }
    var latestImageUrl by remember { mutableStateOf<String?>(null) }
    var releaseNotes by remember { mutableStateOf<String?>(null) }

    val updateSheetContent: @Composable ColumnScope.() -> Unit = {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ZeroLogo(
                modifier = Modifier
                    .fillMaxWidth(0.44f)
                    .widthIn(min = 130.dp, max = 180.dp)
                    .aspectRatio(1f),
            )
            Spacer(Modifier.height(8.dp))
            SineWaveLine(
                modifier = Modifier.fillMaxWidth().height(26.dp).padding(horizontal = 8.dp),
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f),
                alpha = 0.95f,
                strokeWidth = 4.dp,
                amplitude = 4.dp,
                waves = 7.6f,
                animate = true,
                animationDurationMillis = 2000,
                samples = 400,
            )
        }
        latestImageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            AsyncImage(
                model = ImageRequest.Builder(context).data(url).crossfade(true).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(16.dp)),
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
        ) {
            val notes = releaseNotes
            if (!notes.isNullOrBlank()) {
                MarkdownText(
                    markdown = notes,
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                Text(
                    text = stringResource(R.string.release_notes_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        androidx.compose.material3.Button(
            onClick = {
                bottomSheetPageState.dismiss()
                if (BuildConfig.UPDATER_AVAILABLE &&
                    (BuildConfig.DISTRIBUTION.equals("gms", ignoreCase = true) || BuildConfig.DISTRIBUTION.equals("foss", ignoreCase = true))
                ) {
                    navController.navigate(SettingsRoutes.UPDATE_AUTOSTART) {
                        launchSingleTop = true
                    }
                } else {
                    val releaseUrl =
                        if (latestUpdateChannel == UpdateChannel.DAILY_NIGHTLY) {
                            Updater.getLatestCanaryDownloadUrl().ifBlank {
                                "https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/latest"
                            }
                        } else {
                            Updater.getLatestDownloadUrl().ifBlank {
                                "https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/latest"
                            }
                        }
                    try {
                        uriHandler.openUri(releaseUrl)
                    } catch (_: Exception) {
                        if (BuildConfig.UPDATER_AVAILABLE) {
                            navController.navigate(SettingsRoutes.UPDATE) {
                                launchSingleTop = true
                            }
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp),
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(text = stringResource(R.string.update_text))
        }
    }

    var hasCheckedUpdates by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(playerConnection != null) {
        if (playerConnection == null || hasCheckedUpdates) return@LaunchedEffect
        SplashGate.awaitSplashDone(5000L)
        delay(2000L)
        hasCheckedUpdates = true
        if (
            System.currentTimeMillis() - Updater.lastCheckTime > 1.days.inWholeMilliseconds
        ) {
            val isCanary =
                BuildConfig.VERSION_NAME.startsWith("canary.") ||
                    BuildConfig.NIGHTLY_BUILD_HASH.isNotBlank()
            val targetChannel = if (isCanary) UpdateChannel.DAILY_NIGHTLY else UpdateChannel.STABLE
            val releaseResult =
                if (targetChannel == UpdateChannel.DAILY_NIGHTLY) {
                    Updater.getLatestCanaryReleaseInfo()
                } else {
                    Updater.getLatestReleaseInfo()
                }
            releaseResult.onSuccess { release ->
                val versionName =
                    if (targetChannel == UpdateChannel.DAILY_NIGHTLY) {
                        Updater.getCanaryReleaseVersionName(release)
                    } else {
                        Updater.getReleaseVersionName(release)
                    }
                if (Updater.isUpdateAvailable(versionName, BuildConfig.VERSION_NAME)) {
                    latestUpdateChannel = targetChannel
                    latestImageUrl = release.imageUrl
                    releaseNotes = release.body
                    latestVersionName = versionName
                }
            }
        }
        UpdateNotificationManager.checkForUpdates(context)
    }

    LaunchedEffect(latestVersionName, latestUpdateChannel, updateChannel, splashDone) {
        val isCanary =
            BuildConfig.VERSION_NAME.startsWith("canary.") ||
                BuildConfig.NIGHTLY_BUILD_HASH.isNotBlank()
        val expectedChannel = if (isCanary) UpdateChannel.DAILY_NIGHTLY else UpdateChannel.STABLE
        if (
            splashDone &&
            latestUpdateChannel == expectedChannel &&
            Updater.isUpdateAvailable(latestVersionName, BuildConfig.VERSION_NAME)
        ) {
            bottomSheetPageState.show(updateSheetContent)
        }
    }

    BottomSheetMenu(
        state = menuState,
        modifier = Modifier.fillMaxSize(),
    )

    BottomSheetPage(
        state = bottomSheetPageState,
        modifier = Modifier.align(Alignment.BottomCenter),
    )

    var sharedSong by remember { mutableStateOf<SongItem?>(null) }

    sharedSong?.let { song ->
        playerConnection?.let {
            Dialog(
                onDismissRequest = { sharedSong = null },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Surface(
                    modifier = Modifier.padding(24.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = AlertDialogDefaults.containerColor,
                    tonalElevation = AlertDialogDefaults.TonalElevation,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        YouTubeSongMenu(
                            song = song,
                            navController = navController,
                            onDismiss = { sharedSong = null },
                        )
                    }
                }
            }
        }
    }

    NetworkStatusBanner(
        state = networkBannerState,
        modifier =
            Modifier
                .align(Alignment.TopCenter)
                .padding(
                    top = if (shouldShowTopBar) topInset + AppBarHeight + 8.dp else topInset + 8.dp,
                    start = 16.dp,
                    end = 16.dp,
                ).zIndex(10f),
    )

    var lastDownloadPopupClickAtMs by remember { mutableLongStateOf(0L) }

    // Em Downloads a fila já está na tela; o aviso por cima dela só esconderia o título e a busca.
    val visibleEntry by navController.currentBackStackEntryAsState()
    val visibleRoute =
        resolveConcreteNavRoute(visibleEntry?.destination?.route) { argKey -> visibleEntry?.arguments?.getString(argKey) }
    val isOnDownloads = isSameDownloadDestinationRoute(visibleRoute, "auto_playlist/downloaded")

    DownloadBatchSummaryPopup(
        state = downloadPopupState.takeUnless { isOnDownloads && it is DownloadPopupState.Active },
        onOpenDownloads = {
            val nowMs = android.os.SystemClock.elapsedRealtime()
            if (nowMs - lastDownloadPopupClickAtMs < 400L) return@DownloadBatchSummaryPopup
            lastDownloadPopupClickAtMs = nowMs

            val currentState = downloadPopupState
            if (currentState is DownloadPopupState.Summary) {
                downloadUtil.dismissBatchSummary()
                qobuzSummary = null
            }
            val action =
                resolveDownloadPopupAction(
                    isActive = currentState is DownloadPopupState.Active,
                    hasFailures = currentState is DownloadPopupState.Summary && currentState.summary.failed > 0,
                    destination = shownDestination,
                )
            when (action) {
                is DownloadPopupClickAction.Navigate -> {
                    action.downloadsTab?.let(DownloadLibraryTabBus::requestTab)
                    onCollapsePlayer()
                    val currentEntry = navController.currentBackStackEntry
                    val currentConcreteRoute =
                        resolveConcreteNavRoute(currentEntry?.destination?.route) { argKey ->
                            currentEntry?.arguments?.getString(argKey)
                        }
                    if (!isSameDownloadDestinationRoute(currentConcreteRoute, action.route)) {
                        navController.navigate(action.route) {
                            launchSingleTop = true
                        }
                    }
                }

                is DownloadPopupClickAction.PlaySingleTrack -> {
                    val conn = playerConnection
                    if (conn == null) {
                        DownloadLibraryTabBus.requestTab(DownloadLibraryTab.DOWNLOADED)
                        onCollapsePlayer()
                        val currentEntry = navController.currentBackStackEntry
                        val currentConcreteRoute =
                            resolveConcreteNavRoute(currentEntry?.destination?.route) { argKey ->
                                currentEntry?.arguments?.getString(argKey)
                            }
                        if (!isSameDownloadDestinationRoute(currentConcreteRoute, "auto_playlist/downloaded")) {
                            navController.navigate("auto_playlist/downloaded") {
                                launchSingleTop = true
                            }
                        }
                    } else {
                        val track = action.track
                        coroutineScope.launch {
                            val metadata =
                                withContext(Dispatchers.IO) {
                                    runCatching { database.getSongsByIds(listOf(track.songId)).firstOrNull()?.toMediaMetadata() }
                                        .getOrNull()
                                        ?: MediaMetadata(
                                            id = track.songId,
                                            title = track.title.ifBlank { track.songId },
                                            artists =
                                                listOfNotNull(track.artist.takeIf(String::isNotBlank))
                                                    .map { MediaMetadata.Artist(id = null, name = it) },
                                            duration = -1,
                                            thumbnailUrl = track.thumbnailUrl,
                                        )
                                }
                            conn.playQueue(
                                ListQueue(
                                    title = metadata.title,
                                    items = listOf(metadata.toMediaItem()),
                                    startIndex = 0,
                                ),
                            )
                            onExpandPlayer()
                        }
                    }
                }
            }
        },
        onCancelDownloads = {
            activeSessionDismissed = true
            val idsToCancel = activeDownloadIds.toList()
            if (idsToCancel.isNotEmpty()) {
                PlaylistDownloadCoordinator.cancelYouTubeRequests(
                    context = context,
                    songIds = idsToCancel.toSet(),
                    completedYoutubeIds = downloadUtil.completedDownloadIds.value,
                )
                sendRemoveDownloads(context, idsToCancel)
            }
            if (activeQobuzIds.isNotEmpty() || identifyingJobs.isNotEmpty()) {
                val appContext = context.applicationContext
                val finishedQobuzSongIds =
                    qobuzWorkInfos
                        .asSequence()
                        .filter { it.state == WorkInfo.State.SUCCEEDED }
                        .flatMap { info ->
                            info.tags.mapNotNull { tag ->
                                tag.removePrefix(FlacDownloader.SONG_TAG_PREFIX).takeIf { it != tag }
                            }
                        }.toSet()
                coroutineScope.launch(Dispatchers.IO) {
                    PlaylistDownloadCoordinator.stopIdentifying(appContext)
                    WorkManager.getInstance(appContext).cancelAllWorkByTag(FlacDownloader.TAG)
                    PlaylistDownloadCoordinator.onQobuzQueueCancelled(appContext, finishedQobuzSongIds)
                }
            }
        },
        onDismiss = {
            when (downloadPopupState) {
                is DownloadPopupState.Active -> activeSessionDismissed = true
                is DownloadPopupState.Summary -> {
                    downloadUtil.dismissBatchSummary()
                    qobuzSummary = null
                }
                null -> Unit
            }
        },
        onRetryFailed = {
            downloadUtil.dismissBatchSummary()
            qobuzSummary = null
            coroutineScope.launch(Dispatchers.IO) {
                FlacDownloader.retryAllFailed(context)
            }
        },
        modifier =
            Modifier
                .align(Alignment.TopCenter)
                .zIndex(11f),
    )

    pendingBackupRestoreUri?.let { uri ->
        BackupRestoreFromIntentDialog(
            uri = uri,
            onDismiss = onDismissBackupRestore,
        )
    }
}

@Composable
private fun BackupRestoreFromIntentDialog(
    uri: Uri,
    onDismiss: () -> Unit,
    viewModel: BackupRestoreViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(BackupCategory.entries.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.restore), null) },
        title = { Text(stringResource(R.string.restore_options_title)) },
        text = {
            Column {
                BackupCategory.entries.forEach { category ->
                    val isChecked = category in selected
                    val labelRes =
                        when (category) {
                            BackupCategory.LIBRARY -> R.string.backup_category_library
                            BackupCategory.ACCOUNT -> R.string.backup_category_account
                            BackupCategory.SETTINGS -> R.string.backup_category_settings
                        }
                    val descRes =
                        when (category) {
                            BackupCategory.LIBRARY -> R.string.backup_category_library_desc
                            BackupCategory.ACCOUNT -> R.string.backup_category_account_desc
                            BackupCategory.SETTINGS -> R.string.backup_category_settings_desc
                        }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = Color.Transparent,
                        onClick = {
                            selected = if (isChecked) selected - category else selected + category
                        },
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 72.dp)
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + category else selected - category
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    viewModel.restore(context, uri, selected)
                },
                enabled = selected.isNotEmpty(),
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.action_restore))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

internal fun Download.isActiveDownload(): Boolean =
    state == Download.STATE_QUEUED ||
        state == Download.STATE_DOWNLOADING ||
        state == Download.STATE_RESTARTING
