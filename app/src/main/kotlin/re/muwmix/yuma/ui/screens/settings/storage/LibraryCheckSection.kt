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
                    "${pending.totalHandled} arquivo(s) movido(s) para \"_Revisar (Zero Player)\"" +
                        if (pending.failed > 0) " (${pending.failed} falha(s))" else ""
                } else {
                    "${pending.moved} movido(s); ${pending.copiedPendingDelete} copiado(s) para revisão mantendo o original"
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
                title = { Text("Baixar letra sincronizada (.lrc) junto") },
                description = "Busca e salva a letra automaticamente com cada FLAC para uso 100% offline.",
                icon = { Icon(painterResource(R.drawable.lyrics), contentDescription = null) },
                checked = autoLyrics,
                onCheckedChange = onAutoLyrics,
            )
        }
        item {
            SwitchPreference(
                title = { Text("Remover cópia YouTube após upgrade FLAC") },
                description = "Ao baixar em FLAC, apaga automaticamente cópias antigas do YouTube, MP3 e FLAC 16-bit substituídas por 24-bit.",
                icon = { Icon(painterResource(R.drawable.delete), contentDescription = null) },
                checked = removeYtAfterUpgrade,
                onCheckedChange = onRemoveYtAfterUpgrade,
            )
        }
        item {
            SwitchPreference(
                title = { Text("Manter FLAC 16-bit já baixado") },
                description = "No modo Hi-Res, pula faixas que já estão em FLAC 16-bit sem rebaixar para 24-bit.",
                icon = { Icon(painterResource(R.drawable.offline), contentDescription = null) },
                checked = keep16BitFlac,
                onCheckedChange = onKeep16BitFlac,
            )
        }
    }

    PreferenceGroup(title = "Verificação da biblioteca") {
        item {
            PreferenceEntry(
                title = { Text(if (running) "Verificando…" else "Verificar biblioteca") },
                description = "Procura faixas repetidas, arquivos vazios ou corrompidos e mostra a qualidade real de cada FLAC. Nada é apagado.",
                icon = { Icon(painterResource(R.drawable.manage_search), contentDescription = null) },
                isEnabled = !running,
                onClick = {
                    running = true
                    scope.launch {
                        report = runCatchingCancellable { scanner.scan() }.getOrNull()
                        running = false
                        if (report == null) {
                            Toast.makeText(context, "Não foi possível ler a pasta de downloads", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }
        item {
            PreferenceEntry(
                title = { Text(if (running) "Verificando…" else "Auditar consistência offline") },
                description = "Confere se todas as músicas marcadas como baixadas têm arquivo íntegro no aparelho e corrige registros órfãos no banco.",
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
                            Toast.makeText(context, "Não foi possível auditar o banco offline", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }
    }

    auditReport?.let { currentAudit ->
        ActionPromptDialog(
            title = "Consistência offline",
            onDismiss = { auditReport = null },
            onCancel = { auditReport = null },
            onConfirm = { auditReport = null },
            content = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text("${currentAudit.checked} faixas marcadas como offline verificadas", style = MaterialTheme.typography.titleSmall)
                    Text("• Íntegras: ${currentAudit.valid}")
                    Text("• Registros órfãos corrigidos: ${currentAudit.repaired}")
                    if (currentAudit.stalePartFilesRemoved > 0) {
                        Text("• Temporários (.part) antigos removidos: ${currentAudit.stalePartFilesRemoved}")
                    }
                    if (currentAudit.orphanedTitles.isNotEmpty()) {
                        Text(" ")
                        Text("Corrigidas (sem arquivo válido no disco):", style = MaterialTheme.typography.titleSmall)
                        currentAudit.orphanedTitles.take(30).forEach { title -> Text("• $title") }
                    } else {
                        Text(" ")
                        Text("Banco 100% consistente com os arquivos baixados.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
        )
    }

    val current = report ?: return
    val review = current.toReview
    ActionPromptDialog(
        title = "Resultado da verificação",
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
                            append("${result.moved} arquivo(s) movido(s) para \"_Revisar (Zero Player)\"")
                            if (result.copiedPendingDelete > 0) {
                                append(" · ${result.copiedPendingDelete} copiado(s) (original mantido)")
                            }
                            if (result.failed > 0) {
                                append(" · ${result.failed} falha(s)")
                            }
                        }
                        Toast.makeText(context, details, Toast.LENGTH_LONG).show()
                    }
                }
            }
        },
        content = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("${current.tracks.size} faixas FLAC verificadas", style = MaterialTheme.typography.titleSmall)
                current.qualitySummary.forEach { (label, n) -> Text("• $label: $n") }
                Text(" ")
                Text("Repetidas: ${current.duplicateDecisions.size} grupo(s)", style = MaterialTheme.typography.titleSmall)
                if (current.reclaimableBytes > 0L) {
                    val mb = current.reclaimableBytes / (1024.0 * 1024.0)
                    Text(
                        "Espaço liberado ao mover extras/quebrados para revisão: ${"%.1f".format(mb)} MB (nenhuma cópia única é removida)",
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
                    Text("• Manter: $keepName [$keepQual · $keepMb]")
                    Text("  Mover p/ revisão: $extrasText — ${dec.reason}", style = MaterialTheme.typography.bodySmall)
                }
                Text(" ")
                Text("Com problema: ${current.broken.size}", style = MaterialTheme.typography.titleSmall)
                current.broken.take(30).forEach { Text("• ${it.path} — ${problemLabel(it.problem)}") }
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
                                "${brokenTracks.size} faixa(s) corrompida(s) reenfileirada(s) para rebaixar em FLAC",
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                    ) {
                        Text("Rebaixar ${current.broken.size} corrompido(s) em FLAC")
                    }
                }
                if (current.spectralChecked > 0) {
                    Text(" ")
                    Text("Possível FLAC falso: ${current.suspicious.size} de ${current.spectralChecked}", style = MaterialTheme.typography.titleSmall)
                    current.suspicious.take(30).forEach { (t, r) -> Text("• ${t.path.substringAfterLast('/')} — ${r.verdict}") }
                }
                Text(" ")
                Text(
                    if (review.isEmpty()) "Tudo certo, nada para revisar."
                    else "Confirmar move ${review.size} arquivo(s) para a pasta \"_Revisar (Zero Player)\" (mantém a melhor cópia de cada repetida).",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
    )
}

private fun problemLabel(p: re.muwmix.yuma.download.LibraryCheck.Problem): String = when (p) {
    re.muwmix.yuma.download.LibraryCheck.Problem.EMPTY -> "vazio"
    re.muwmix.yuma.download.LibraryCheck.Problem.TOO_SMALL -> "pequeno demais (download interrompido?)"
    re.muwmix.yuma.download.LibraryCheck.Problem.NOT_FLAC -> "não é FLAC de verdade"
    re.muwmix.yuma.download.LibraryCheck.Problem.BAD_STREAMINFO -> "cabeçalho FLAC inválido"
    re.muwmix.yuma.download.LibraryCheck.Problem.TRUNCATED -> "truncado / incompleto (arquivo menor que a duração)"
    re.muwmix.yuma.download.LibraryCheck.Problem.OK -> "ok"
}
