/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package re.muwmix.yuma.ui.screens.settings

import androidx.compose.ui.semantics.Role
import re.muwmix.yuma.utils.mergeLogEntries
import re.muwmix.yuma.utils.PerformanceTelemetry
import re.muwmix.yuma.utils.LogcatLineParser
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Process
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.component.YumaDropdownMenu
import re.muwmix.yuma.ui.component.YumaDropdownMenuItem
import re.muwmix.yuma.ui.component.ZeroLogo
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.media3.common.Player
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import re.muwmix.yuma.LocalPlayerAwareWindowInsets
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.component.IconButton
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.ui.utils.backToMain
import re.muwmix.yuma.utils.GlobalLog
import re.muwmix.yuma.utils.LogEntry
import re.muwmix.yuma.utils.makeTimeString
import re.muwmix.yuma.utils.rememberPreference
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.floor
import kotlin.math.roundToInt
import re.muwmix.yuma.ui.settings.SettingsDimensions
import re.muwmix.yuma.ui.theme.zeroShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugSettings(navController: NavController) {
    val (showNerdStats, onShowNerdStatsChange) =
        rememberPreference(
            key = booleanPreferencesKey("dev_show_nerd_stats"),
            defaultValue = false,
        )

    val playerConnection = LocalPlayerConnection.current

    YumaSettingsScaffold(
        title = {
            Column {
                Text(
                    text = stringResource(R.string.experiment_settings),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        PreferenceGroup(title = stringResource(R.string.experimental_features)) {
                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.show_nerd_stats)) },
                        description = stringResource(R.string.description_show_nerd_stats),
                        icon = { Icon(painterResource(R.drawable.stats), null) },
                        checked = showNerdStats,
                        onCheckedChange = onShowNerdStatsChange,
                    )
                }
            }

            AnimatedVisibility(
                visible = showNerdStats && playerConnection != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    NerdStatsSection(playerConnection = playerConnection)
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                LogViewerPanel()
            }

            Spacer(modifier = Modifier.height(SettingsDimensions.ScreenBottomPadding))
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogViewerPanel() {
    val allLogs by GlobalLog.logs.collectAsStateWithLifecycle()
    var logcatEntries by remember { mutableStateOf<List<LogEntry>>(emptyList()) }
    var clearTimestamp by remember { mutableLongStateOf(0L) }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val clipboard = LocalClipboardManager.current
    val exportInProgress = remember { AtomicBoolean(false) }

    var filterMode by remember { mutableIntStateOf(1) }
    var selectedLevels by remember {
        mutableStateOf(setOf(Log.INFO, Log.WARN, Log.ERROR))
    }
    var levelsMenuExpanded by remember { mutableStateOf(false) }

    val performance by PerformanceTelemetry.history.collectAsStateWithLifecycle()
    val measureNow: () -> Unit = {
        coroutineScope.launch {
            try {
                PerformanceTelemetry.measure(context)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                timber.log.Timber.tag("DebugSettings").w(e, "Unable to measure performance")
            }
        }
    }

    LaunchedEffect(Unit) {
        PerformanceTelemetry.start(context)
        measureNow()
        while (isActive) {
            logcatEntries = readLogcatEntries()
            delay(2000L)
        }
    }

    val allEntries =
        remember(allLogs, logcatEntries, performance, clearTimestamp) {
            mergeLogEntries(allLogs, logcatEntries, performance, clearTimestamp)
        }

    val filtered =
        remember(allEntries, filterMode, selectedLevels) {
            allEntries.filter { entry ->
                val tagMatch =
                    when (filterMode) {
                        0 -> {
                            val t = entry.tag.orEmpty()
                            val m = entry.message
                            t.contains("PerfTelemetry", true) || t.contains("HWUI", true) ||
                                t.contains("Choreographer", true) || t.contains("Battery", true) ||
                                m.contains("CPU=", true) || m.contains("GPU/FPS=", true) ||
                                m.contains("RAM=", true) || m.contains("BAT=", true)
                        }

                        2 -> {
                            val t = entry.tag.orEmpty()
                            val m = entry.message
                            t.contains("Download", true) || t.contains("Flac", true) ||
                                t.contains("CommunityLossless", true) || t.contains("Monochrome", true) ||
                                t.contains("Qobuz", true) || t.contains("AggregatorRateLimiter", true) ||
                                t.contains("WorkManager", true) || t.startsWith("WM-", true) ||
                                t.contains("ExoDownload", true) ||
                                m.contains("download", true) || m.contains("flac", true) ||
                                m.contains("lossless", true) || m.contains("monochrome", true) ||
                                m.contains("jukebox", true) || m.contains("WorkSpec", true) ||
                                m.contains("Worker result", true)
                        }

                        3 -> {
                            val t = entry.tag.orEmpty()
                            val m = entry.message
                            t.contains("MusicService", true) || t.contains("Player", true) ||
                                t.contains("Audio", true) || t.contains("ExoPlayer", true) ||
                                t.contains("Crossmix", true) || m.contains("playback", true)
                        }

                        4 -> {
                            val t = entry.tag.orEmpty()
                            val m = entry.message
                            t.contains("Auth", true) || t.contains("Spotify", true) ||
                                t.contains("Login", true) || t.contains("Credential", true) ||
                                m.contains("auth", true) || m.contains("login", true)
                        }

                        5 -> {
                            val t = entry.tag.orEmpty()
                            val m = entry.message
                            t.contains("Qobuz", true) || t.contains("Qbdlx", true) ||
                                t.contains("FlacCore", true) || t.contains("CommunityLossless", true) ||
                                t.contains("Monochrome", true) || t.contains("AggregatorRateLimiter", true) ||
                                t.contains("InnerTube", true) || t.contains("YouTube", true) ||
                                t.contains("Lyrics", true) || t.contains("Unison", true) ||
                                t.contains("YouLyPlus", true) ||
                                m.contains("qobuz", true) || m.contains("innertube", true) ||
                                m.contains("monochrome", true) || m.contains("jukebox", true)
                        }

                        6 -> {
                            entry.level == Log.ERROR || entry.level == Log.WARN
                        }

                        else -> {
                            true
                        }
                    }
                val levelMatch = selectedLevels.contains(entry.level)
                tagMatch && levelMatch
            }
        }

    // O desempenho vai junto no compartilhamento, qualquer que seja o filtro da lista.
    val sharedEntries =
        remember(filtered, performance, clearTimestamp) {
            mergeLogEntries(filtered, emptyList(), performance, clearTimestamp)
        }

    val listState = rememberLazyListState()
    var isLogAutoScrollPaused by remember { mutableStateOf(false) }
    val isLogAtBottom by remember(filtered.size) {
        derivedStateOf {
            if (filtered.isEmpty()) {
                true
            } else {
                listState.layoutInfo.visibleItemsInfo
                    .lastOrNull()
                    ?.index == filtered.lastIndex
            }
        }
    }
    val logUserScrollConnection =
        remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput && (consumed.y != 0f || available.y != 0f)) {
                        isLogAutoScrollPaused = true
                    }
                    return Offset.Zero
                }

                override suspend fun onPostFling(
                    consumed: Velocity,
                    available: Velocity,
                ): Velocity {
                    isLogAutoScrollPaused = true
                    return Velocity.Zero
                }
            }
        }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = zeroShape(24.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.manage_search),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.debug_logs),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Surface(
                        shape = zeroShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "${filtered.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }

                Box {
                    FilledTonalIconButton(
                        onClick = { levelsMenuExpanded = true },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.filter_alt),
                            contentDescription = stringResource(R.string.filter_levels),
                        )
                    }

                    YumaDropdownMenu(
                        expanded = levelsMenuExpanded,
                        onDismissRequest = { levelsMenuExpanded = false },
                    ) {
                        LogLevelMenuItem(
                            label = stringResource(R.string.log_level_verbose),
                            level = Log.VERBOSE,
                            selectedLevels = selectedLevels,
                            onToggle = { level ->
                                selectedLevels =
                                    if (selectedLevels.contains(level)) {
                                        selectedLevels - level
                                    } else {
                                        selectedLevels + level
                                    }
                            },
                        )
                        LogLevelMenuItem(
                            label = stringResource(R.string.log_level_debug),
                            level = Log.DEBUG,
                            selectedLevels = selectedLevels,
                            onToggle = { level ->
                                selectedLevels =
                                    if (selectedLevels.contains(level)) {
                                        selectedLevels - level
                                    } else {
                                        selectedLevels + level
                                    }
                            },
                        )
                        LogLevelMenuItem(
                            label = stringResource(R.string.log_level_info),
                            level = Log.INFO,
                            selectedLevels = selectedLevels,
                            onToggle = { level ->
                                selectedLevels =
                                    if (selectedLevels.contains(level)) {
                                        selectedLevels - level
                                    } else {
                                        selectedLevels + level
                                    }
                            },
                        )
                        LogLevelMenuItem(
                            label = stringResource(R.string.log_level_warning),
                            level = Log.WARN,
                            selectedLevels = selectedLevels,
                            onToggle = { level ->
                                selectedLevels =
                                    if (selectedLevels.contains(level)) {
                                        selectedLevels - level
                                    } else {
                                        selectedLevels + level
                                    }
                            },
                        )
                        LogLevelMenuItem(
                            label = stringResource(R.string.log_level_error),
                            level = Log.ERROR,
                            selectedLevels = selectedLevels,
                            onToggle = { level ->
                                selectedLevels =
                                    if (selectedLevels.contains(level)) {
                                        selectedLevels - level
                                    } else {
                                        selectedLevels + level
                                    }
                            },
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        YumaDropdownMenuItem(
                            text = stringResource(R.string.reset_to_default_levels),
                            selected = false,
                            onClick = {
                                selectedLevels = setOf(Log.INFO, Log.WARN, Log.ERROR)
                                levelsMenuExpanded = false
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YumaChip(
                    label = stringResource(R.string.filter_all_logs),
                    selected = filterMode == 1,
                    onClick = { filterMode = 1 },
                )
                YumaChip(
                    label = stringResource(R.string.debug_filter_performance),
                    selected = filterMode == 0,
                    onClick = {
                        filterMode = 0
                        measureNow()
                    },
                )
                YumaChip(
                    label = stringResource(R.string.debug_filter_downloads),
                    selected = filterMode == 2,
                    onClick = { filterMode = 2 },
                )
                YumaChip(
                    label = stringResource(R.string.debug_filter_playback),
                    selected = filterMode == 3,
                    onClick = { filterMode = 3 },
                )
                YumaChip(
                    label = stringResource(R.string.debug_filter_auth),
                    selected = filterMode == 4,
                    onClick = { filterMode = 4 },
                )
                YumaChip(
                    label = stringResource(R.string.debug_filter_providers),
                    selected = filterMode == 5,
                    onClick = { filterMode = 5 },
                )
                YumaChip(
                    label = stringResource(R.string.debug_filter_errors),
                    selected = filterMode == 6,
                    onClick = { filterMode = 6 },
                )
            }

            if (filterMode == 0) PerformanceLiveCard(onMeasure = measureNow)

            Surface(
                shape = zeroShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 400.dp),
            ) {
                if (filtered.isEmpty()) {
                    EmptyLogPlaceholder()
                } else {
                    LazyColumn(
                        state = listState,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .nestedScroll(logUserScrollConnection)
                                .nestedScroll(rememberNestedScrollInteropConnection())
                                .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(
                            items = filtered,
                            key = { _, entry -> "${entry.time}_${entry.level}_${entry.tag}_${entry.message.hashCode()}" },
                            contentType = { _, _ -> "log_entry" },
                        ) { _, entry ->
                            LogEntryItem(
                                entry = entry,
                                clipboard = clipboard,
                                coroutineScope = coroutineScope,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YumaChip(
                    label = stringResource(R.string.clear),
                    selected = false,
                    onClick = {
                        if (filtered.isEmpty()) return@YumaChip
                        GlobalLog.clear()
                        clearTimestamp = System.currentTimeMillis()
                    },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.clear_all),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )

                YumaChip(
                    label = stringResource(R.string.share),
                    selected = false,
                    onClick = {
                        if (sharedEntries.isEmpty()) return@YumaChip
                        val sb = StringBuilder()
                        sharedEntries.forEach { sb.appendLine(GlobalLog.format(it)) }
                        val send =
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, sb.toString())
                            }
                        context.startActivity(Intent.createChooser(send, resources.getString(R.string.share_logs)))
                    },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_share),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )

                YumaChip(
                    label = stringResource(R.string.export),
                    selected = sharedEntries.isNotEmpty(),
                    onClick = {
                        if (sharedEntries.isEmpty() || !exportInProgress.compareAndSet(false, true)) {
                            return@YumaChip
                        }
                        coroutineScope.launch {
                            try {
                                exportAndShareLogs(context, sharedEntries)
                            } catch (exception: Exception) {
                                if (exception is kotlinx.coroutines.CancellationException) throw exception
                                timber.log.Timber.tag("DebugSettings").e(exception, "Unable to export logs")
                                GlobalLog.append(
                                    Log.ERROR,
                                    "DebugSettings",
                                    "Unable to export logs: ${exception.message.orEmpty()}",
                                )
                            } finally {
                                exportInProgress.set(false)
                            }
                        }
                    },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.download),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    LaunchedEffect(filtered.size) {
        if (filtered.isNotEmpty() && !isLogAutoScrollPaused) {
            listState.animateScrollToItem(filtered.size - 1)
        }
    }

    LaunchedEffect(isLogAtBottom, filtered.size) {
        if (isLogAtBottom) {
            isLogAutoScrollPaused = false
        }
    }
}

private suspend fun exportAndShareLogs(
    context: Context,
    entries: List<LogEntry>,
) {
    val logFile =
        withContext(Dispatchers.IO) {
            val sharedLogsDirectory = File(context.cacheDir, "shared_logs").apply { mkdirs() }
            File(sharedLogsDirectory, "log.txt").apply {
                bufferedWriter().use { writer ->
                    entries.forEach { entry ->
                        writer.appendLine(GlobalLog.format(entry))
                    }
                }
            }
        }
    val logUri =
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.FileProvider",
            logFile,
        )
    val shareIntent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newRawUri(logFile.name, logUri)
            putExtra(Intent.EXTRA_STREAM, logUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_logs)))
}

@Composable
private fun LogLevelMenuItem(
    label: String,
    level: Int,
    selectedLevels: Set<Int>,
    onToggle: (Int) -> Unit,
) {
    YumaDropdownMenuItem(
        text = label,
        selected = selectedLevels.contains(level),
        onClick = { onToggle(level) },
    )
}

@Composable
private fun EmptyLogPlaceholder() {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 400)),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            ZeroLogo(modifier = Modifier.size(120.dp))
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.no_logs),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.logs_empty_message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LogEntryItem(
    entry: LogEntry,
    clipboard: androidx.compose.ui.platform.ClipboardManager,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
) {
    var isExpanded by remember { mutableStateOf(false) }
    val copiedMessage = stringResource(R.string.copied_to_clipboard)
    val levelColor =
        when (entry.level) {
            Log.ERROR -> MaterialTheme.colorScheme.error
            Log.WARN -> MaterialTheme.colorScheme.tertiary
            Log.INFO -> MaterialTheme.colorScheme.primary
            Log.DEBUG -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.outline
        }

    Surface(
        shape = zeroShape(12.dp),
        color = levelColor.copy(alpha = 0.08f),
        modifier =
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = Role.Button,
                    onClick = { isExpanded = !isExpanded },
                    onLongClick = {
                        clipboard.setText(AnnotatedString(entry.message))
                        coroutineScope.launch {
                            GlobalLog.append(Log.INFO, "DebugSettings", copiedMessage)
                        }
                    },
                ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LogLevelBadge(level = entry.level)
                    Text(
                        text = DateFormat.format("HH:mm:ss", entry.time).toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!entry.tag.isNullOrBlank()) {
                    Surface(
                        shape = zeroShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = entry.tag,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Text(
                text = if (isExpanded) entry.message else entry.message.lines().firstOrNull() ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = levelColor,
                maxLines = if (isExpanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun LogLevelBadge(
    level: Int,
    compact: Boolean = false,
) {
    val (color, label) =
        when (level) {
            Log.VERBOSE -> MaterialTheme.colorScheme.outline to "V"
            Log.DEBUG -> MaterialTheme.colorScheme.secondary to "D"
            Log.INFO -> MaterialTheme.colorScheme.primary to "I"
            Log.WARN -> MaterialTheme.colorScheme.tertiary to "W"
            Log.ERROR -> MaterialTheme.colorScheme.error to "E"
            else -> MaterialTheme.colorScheme.outline to "?"
        }

    Surface(
        shape = zeroShape(6.dp),
        color = color,
        modifier = Modifier.size(if (compact) 20.dp else 24.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.surface,
                fontSize = if (compact) 10.sp else 12.sp,
            )
        }
    }
}

@Composable
private fun NerdStatsSection(playerConnection: re.muwmix.yuma.playback.PlayerConnection?) {
    if (playerConnection == null) return

    val currentFormat by playerConnection.currentFormat.collectAsStateWithLifecycle(initialValue = null)
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val player = playerConnection.player

    var bufferPercentage by remember { mutableIntStateOf(0) }
    var bufferedPosition by remember { mutableLongStateOf(0L) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    LaunchedEffect(Unit) {
        while (isActive) {
            bufferPercentage = player.bufferedPercentage
            bufferedPosition = player.bufferedPosition
            currentPosition = player.currentPosition
            playbackSpeed = player.playbackParameters.speed
            delay(500)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = zeroShape(24.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.graphic_eq),
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Column {
                    Text(
                        text = stringResource(R.string.nerd_stats),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.real_time_playback_stats),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (mediaMetadata != null) {
                NerdStatCard(
                    icon = R.drawable.music_note,
                    label = stringResource(R.string.track_label),
                    value = mediaMetadata?.title ?: stringResource(R.string.no_track_playing),
                    accentColor = MaterialTheme.colorScheme.primary,
                )

                if (currentFormat != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        NerdStatChip(
                            icon = R.drawable.graphic_eq,
                            label = stringResource(R.string.codec_label),
                            value =
                                currentFormat?.mimeType?.substringAfter("/")?.uppercase()
                                    ?: stringResource(R.string.unknown_codec),
                            modifier = Modifier.weight(1f),
                        )

                        val bitrateKbps = currentFormat?.bitrate?.let { it / 1000 } ?: 0
                        NerdStatChip(
                            icon = R.drawable.speed,
                            label = stringResource(R.string.bitrate_label),
                            value = if (bitrateKbps > 0) "$bitrateKbps kbps" else stringResource(R.string.unknown_bitrate),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val sampleRateKhz = currentFormat?.sampleRate?.let { (it / 1000.0).roundToInt() } ?: 0
                        NerdStatChip(
                            icon = R.drawable.waves,
                            label = stringResource(R.string.sample_rate_label),
                            value = if (sampleRateKhz > 0) "$sampleRateKhz kHz" else stringResource(R.string.unknown_sample_rate),
                            modifier = Modifier.weight(1f),
                        )

                        NerdStatChip(
                            icon = R.drawable.storage,
                            label = stringResource(R.string.content_length_label),
                            value =
                                currentFormat?.contentLength?.let {
                                    if (it > 0) {
                                        "${String.format(java.util.Locale.getDefault(), "%.2f", it / 1024.0 / 1024.0)} MB"
                                    } else {
                                        stringResource(R.string.unknown_content_length)
                                    }
                                } ?: stringResource(R.string.unknown_content_length),
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Surface(
                        shape = zeroShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LinearWavyProgressIndicator(
                                modifier = Modifier.size(24.dp),
                            )
                            Text(
                                text = stringResource(R.string.loading_format),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val bufferDuration = ((bufferedPosition - currentPosition) / 1000.0).roundToInt()
                val bufferProgress by animateFloatAsState(
                    targetValue = bufferPercentage / 100f,
                    animationSpec = tween(300),
                    label = "buffer",
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.buffer_health_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.debug_buffer_ahead_format, bufferPercentage, bufferDuration),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    LinearWavyProgressIndicator(
                        progress = { bufferProgress },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(zeroShape(4.dp)),
                        color =
                            when {
                                bufferPercentage > 70 -> Color(0xFF43B581)
                                bufferPercentage > 30 -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.error
                            },
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val playbackStateText =
                        when (player.playbackState) {
                            Player.STATE_IDLE -> stringResource(R.string.playback_state_idle)
                            Player.STATE_BUFFERING -> stringResource(R.string.playback_state_buffering)
                            Player.STATE_READY -> stringResource(R.string.playback_state_ready)
                            Player.STATE_ENDED -> stringResource(R.string.playback_state_ended)
                            else -> stringResource(R.string.playback_state_unknown)
                        }

                    val stateColor =
                        when (player.playbackState) {
                            Player.STATE_READY -> Color(0xFF43B581)
                            Player.STATE_BUFFERING -> MaterialTheme.colorScheme.tertiary
                            Player.STATE_IDLE -> MaterialTheme.colorScheme.outline
                            else -> MaterialTheme.colorScheme.error
                        }

                    NerdStatChip(
                        icon = R.drawable.status,
                        label = stringResource(R.string.state_label),
                        value = playbackStateText,
                        modifier = Modifier.weight(1f),
                        valueColor = stateColor,
                    )

                    NerdStatChip(
                        icon = R.drawable.slow_motion_video,
                        label = stringResource(R.string.playback_speed_label),
                        value = "${playbackSpeed}x",
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = zeroShape(12.dp),
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.token),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(R.string.media_id_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = mediaMetadata?.id?.take(16)?.plus("...") ?: "N/A",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                        )
                    }
                }
            } else {
                Surface(
                    shape = zeroShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.music_note),
                            contentDescription = null,
                            modifier =
                                Modifier
                                    .size(48.dp)
                                    .alpha(0.5f),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.no_track_playing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NerdStatCard(
    icon: Int,
    label: String,
    value: String,
    accentColor: Color,
) {
    Surface(
        shape = zeroShape(12.dp),
        color = accentColor.copy(alpha = 0.1f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.2f),
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = accentColor,
                    )
                }
            }
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun NerdStatChip(
    icon: Int,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(
        shape = zeroShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private suspend fun readLogcatEntries(): List<LogEntry> =
    withContext(Dispatchers.IO) {
        val result = mutableListOf<LogEntry>()
        try {
            val pid = Process.myPid()
            val currentYear = Calendar.getInstance().get(Calendar.YEAR)
            val process =
                ProcessBuilder("logcat", "--pid=$pid", "-v", "time", "-t", "1500")
                    .redirectErrorStream(true)
                    .start()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                reader.forEachLine { line ->
                    val entry = LogcatLineParser.parse(line, currentYear) ?: return@forEachLine
                    if (!LogcatLineParser.isFrameworkNoise(entry)) {
                        result.add(entry)
                    }
                }
            }
            process.waitFor()
        } catch (_: Exception) {
        }
        result
    }
