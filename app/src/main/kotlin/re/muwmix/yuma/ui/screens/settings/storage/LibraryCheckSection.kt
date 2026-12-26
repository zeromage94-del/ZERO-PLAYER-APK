package re.muwmix.yuma.ui.screens.settings

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.download.FlacDownloaderEntryPoint
import re.muwmix.yuma.download.LibraryReport
import re.muwmix.yuma.download.LibraryScanner
import re.muwmix.yuma.download.OfflineAuditReport
import re.muwmix.yuma.download.OfflineConsistencyAuditor
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.component.ActionPromptDialog
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.SwitchPreference
import re.muwmix.yuma.constants.AutoDownloadLyricsWithFlacKey
import re.muwmix.yuma.constants.FlacDownloadChargingOnlyKey
import re.muwmix.yuma.constants.FlacDownloadWifiOnlyKey
import re.muwmix.yuma.constants.KeepExisting16BitFlacKey
import re.muwmix.yuma.constants.RemoveYoutubeCopyAfterFlacUpgradeKey
import re.muwmix.yuma.utils.rememberPreference
import re.muwmix.yuma.utils.runCatchingCancellable

/** "Verificar biblioteca": duplicatas, arquivos quebrados e resumo de qualidade dos FLAC baixados. */
@Composable
fun LibraryCheckSection() {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val scanner = remember(context) { LibraryScanner(context.applicationContext) }
    val downloadUtil = LocalDownloadUtil.current
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<LibraryReport?>(null) }
    var auditReport by remember { mutableStateOf<OfflineAuditReport?>(null) }
    var progress by remember { mutableStateOf("") }
    var pendingQuarantineResult by remember { mutableStateOf<re.muwmix.yuma.download.QuarantineResult?>(null) }

    val quarantineDeleteLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { activityResult ->
            val pending = pendingQuarantineResult
            pendingQuarantineResult = null
            if (pending != null) {
                val msg = if (activityResult.resultCode == Activity.RESULT_OK) {
                    if (pending.failed > 0) {
                        resources.getString(R.string.settings_library_check_quarantine_ok_with_fail, pending.totalHandled, pending.failed)
                    } else {
                        resources.getString(R.string.settings_library_check_quarantine_ok, pending.totalHandled)
                    }
                } else {
                    resources.getString(R.string.settings_library_check_quarantine_partial, pending.moved, pending.copiedPendingDelete)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }

    val (wifiOnly, onWifiOnly) = rememberPreference(FlacDownloadWifiOnlyKey, false)
    val (chargingOnly, onChargingOnly) = rememberPreference(FlacDownloadChargingOnlyKey, false)
    val (autoLyrics, onAutoLyrics) = rememberPreference(AutoDownloadLyricsWithFlacKey, true)
    val (removeYtAfterUpgrade, onRemoveYtAfterUpgrade) = rememberPreference(RemoveYoutubeCopyAfterFlacUpgradeKey, true)
    val (keep16BitFlac, onKeep16BitFlac) = rememberPreference(KeepExisting16BitFlacKey, true)
    PreferenceGroup(title = stringResource(R.string.settings_downloads_group_title)) {
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.settings_download_wifi_only_title)) },
                description = stringResource(R.string.settings_download_wifi_only_desc),
                icon = { Icon(painterResource(R.drawable.download), contentDescription = null) },
                checked = wifiOnly,
                onCheckedChange = onWifiOnly,
            )
        }
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.settings_download_charging_only_title)) },
                description = stringResource(R.string.settings_download_charging_only_desc),
                icon = { Icon(painterResource(R.drawable.download), contentDescription = null) },
                checked = chargingOnly,
                onCheckedChange = onChargingOnly,
            )
        }
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.settings_auto_lyrics_flac_title)) },
                description = stringResource(R.string.settings_auto_lyrics_flac_desc),
                icon = { Icon(painterResource(R.drawable.lyrics), contentDescription = null) },
                checked = autoLyrics,
                onCheckedChange = onAutoLyrics,
            )
        }
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.settings_remove_yt_after_flac_title)) },
                description = stringResource(R.string.settings_remove_yt_after_flac_desc),
                icon = { Icon(painterResource(R.drawable.delete), contentDescription = null) },
                checked = removeYtAfterUpgrade,
                onCheckedChange = onRemoveYtAfterUpgrade,
            )
        }
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.settings_keep_16bit_flac_title)) },
                description = stringResource(R.string.settings_keep_16bit_flac_desc),
                icon = { Icon(painterResource(R.drawable.offline), contentDescription = null) },
                checked = keep16BitFlac,
                onCheckedChange = onKeep16BitFlac,
            )
        }
    }

    PreferenceGroup(title = stringResource(R.string.settings_library_check_group)) {
        item {
            PreferenceEntry(
                title = {
                    Text(
                        stringResource(
                            if (running) R.string.settings_library_check_running else R.string.settings_library_check_title,
                        ),
                    )
                },
                description = stringResource(R.string.settings_library_check_desc),
                icon = { Icon(painterResource(R.drawable.manage_search), contentDescription = null) },
                isEnabled = !running,
                onClick = {
                    running = true
                    scope.launch {
                        report = runCatchingCancellable { scanner.scan() }.getOrNull()
                        running = false
                        if (report == null) {
                            Toast.makeText(context, resources.getString(R.string.settings_library_check_error), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }
        item {
            PreferenceEntry(
                title = {
                    Text(
                        stringResource(
                            if (running) R.string.settings_library_check_running else R.string.settings_offline_audit_title,
                        ),
                    )
                },
                description = stringResource(R.string.settings_offline_audit_desc),
                icon = { Icon(painterResource(R.drawable.offline), contentDescription = null) },
                isEnabled = !running,
                onClick = {
                    running = true
                    scope.launch {
                        val db = runCatching {
                            EntryPointAccessors.fromApplication(
                                context.applicationContext,
                                FlacDownloaderEntryPoint::class.java,
                            ).database()
                        }.getOrNull()
                        auditReport = if (db != null) {
                            runCatchingCancellable {
                                OfflineConsistencyAuditor.auditAndRepair(
                                    context = context.applicationContext,
                                    database = db,
                                    completedYoutubeIds = downloadUtil.completedDownloadIds.value,
                                )
                            }.getOrNull()
                        } else {
                            null
                        }
                        running = false
                        if (auditReport == null) {
                            Toast.makeText(context, resources.getString(R.string.settings_offline_audit_error), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }
    }

    auditReport?.let { currentAudit ->
        ActionPromptDialog(
            title = stringResource(R.string.settings_offline_audit_dialog_title),
            onDismiss = { auditReport = null },
            onCancel = { auditReport = null },
            onConfirm = { auditReport = null },
            content = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(R.string.settings_offline_audit_checked, currentAudit.checked),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(stringResource(R.string.settings_offline_audit_valid, currentAudit.valid))
                    Text(stringResource(R.string.settings_offline_audit_repaired, currentAudit.repaired))
                    if (currentAudit.stalePartFilesRemoved > 0) {
                        Text(stringResource(R.string.settings_offline_audit_parts_removed, currentAudit.stalePartFilesRemoved))
                    }
                    if (currentAudit.orphanedTitles.isNotEmpty()) {
                        Text(" ")
                        Text(stringResource(R.string.settings_offline_audit_repaired_header), style = MaterialTheme.typography.titleSmall)
                        currentAudit.orphanedTitles.take(30).forEach { title -> Text("• $title") }
                    } else {
                        Text(" ")
                        Text(stringResource(R.string.settings_offline_audit_all_good), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
        )
    }

    val current = report ?: return
    val review = current.toReview
    ActionPromptDialog(
        title = stringResource(R.string.settings_library_check_result_title),
        onDismiss = { report = null },
        onCancel = { report = null },
        onConfirm = {
            if (review.isEmpty()) {
                report = null
            } else {
                scope.launch {
                    val result = scanner.quarantine(review)
                    report = null
                    val sender = if (result.hasPendingSystemDelete) {
                        scanner.createDeleteRequest(result.pendingDeleteUris)
                    } else {
                        null
                    }
                    if (sender != null) {
                        pendingQuarantineResult = result
                        quarantineDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    } else {
                        val details = buildString {
                            append(resources.getString(R.string.settings_library_check_quarantine_ok, result.moved))
                            if (result.copiedPendingDelete > 0) {
                                append(resources.getString(R.string.settings_library_check_quarantine_copied, result.copiedPendingDelete))
                            }
                            if (result.failed > 0) {
                                append(resources.getString(R.string.settings_library_check_quarantine_failed_suffix, result.failed))
                            }
                        }
                        Toast.makeText(context, details, Toast.LENGTH_LONG).show()
                    }
                }
            }
        },
        content = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.settings_library_check_tracks_checked, current.tracks.size),
                    style = MaterialTheme.typography.titleSmall,
                )
                current.qualitySummary.forEach { (label, n) -> Text("• $label: $n") }
                Text(" ")
                Text(
                    stringResource(R.string.settings_library_check_duplicates_count, current.duplicateDecisions.size),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (current.reclaimableBytes > 0L) {
                    val mb = "%.1f".format(current.reclaimableBytes / (1024.0 * 1024.0))
                    Text(
                        stringResource(R.string.settings_library_check_reclaimable, mb),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                current.duplicateDecisions.take(30).forEach { dec ->
                    val keepName = dec.keep.path.substringAfterLast('/')
                    val keepQual = dec.keep.info?.label ?: "FLAC"
                    val keepMb = "%.1f MB".format(dec.keep.size / (1024.0 * 1024.0))
                    val extrasText = dec.extras.joinToString(", ") { extra ->
                        val exMb = "%.1f MB".format(extra.size / (1024.0 * 1024.0))
                        "${extra.path.substringAfterLast('/')} ($exMb)"
                    }
                    Text(stringResource(R.string.settings_library_check_keep, keepName, keepQual, keepMb))
                    Text(
                        stringResource(R.string.settings_library_check_move_review, extrasText, dec.reason),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(" ")
                Text(
                    stringResource(R.string.settings_library_check_broken_count, current.broken.size),
                    style = MaterialTheme.typography.titleSmall,
                )
                current.broken.take(30).forEach { Text("• ${it.path} — ${stringResource(problemLabelRes(it.problem))}") }
                if (current.broken.isNotEmpty()) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = {
                            val brokenTracks = current.broken
                            brokenTracks.forEach { track ->
                                val parts = track.path.split('/').filter(String::isNotBlank)
                                val fileTitle = parts.lastOrNull()?.substringBeforeLast('.')?.trim().orEmpty()
                                val folderAlbum = if (parts.size >= 2) parts[parts.size - 2].trim() else ""
                                val folderArtist = if (parts.size >= 3) parts[parts.size - 3].trim() else ""
                                if (fileTitle.isNotBlank()) {
                                    re.muwmix.yuma.download.FlacDownloader.downloadFlac(
                                        context = context,
                                        songId = "repair_${re.muwmix.yuma.download.LibraryCheck.normalizedKey("$folderArtist $fileTitle")}",
                                        title = fileTitle,
                                        artist = folderArtist,
                                        album = folderAlbum,
                                        replacePending = true,
                                        allowFallback = false,
                                    )
                                }
                            }
                            Toast.makeText(
                                context,
                                resources.getString(R.string.settings_library_check_redownload_toast, brokenTracks.size),
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                    ) {
                        Text(stringResource(R.string.settings_library_check_redownload_broken, current.broken.size))
                    }
                }
                if (current.spectralChecked > 0) {
                    Text(" ")
                    Text(
                        stringResource(R.string.settings_library_check_suspicious, current.suspicious.size, current.spectralChecked),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    current.suspicious.take(30).forEach { (t, r) -> Text("• ${t.path.substringAfterLast('/')} — ${r.verdict}") }
                }
                Text(" ")
                Text(
                    if (review.isEmpty()) {
                        stringResource(R.string.settings_library_check_all_ok)
                    } else {
                        stringResource(R.string.settings_library_check_confirm_move, review.size)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
    )
}

@androidx.annotation.StringRes
private fun problemLabelRes(p: re.muwmix.yuma.download.LibraryCheck.Problem): Int = when (p) {
    re.muwmix.yuma.download.LibraryCheck.Problem.EMPTY -> R.string.library_problem_empty
    re.muwmix.yuma.download.LibraryCheck.Problem.TOO_SMALL -> R.string.library_problem_too_small
    re.muwmix.yuma.download.LibraryCheck.Problem.NOT_FLAC -> R.string.library_problem_not_flac
    re.muwmix.yuma.download.LibraryCheck.Problem.BAD_STREAMINFO -> R.string.library_problem_bad_streaminfo
    re.muwmix.yuma.download.LibraryCheck.Problem.TRUNCATED -> R.string.library_problem_truncated
    re.muwmix.yuma.download.LibraryCheck.Problem.OK -> R.string.library_problem_ok
}
