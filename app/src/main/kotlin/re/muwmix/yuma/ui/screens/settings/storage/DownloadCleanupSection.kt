/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import android.app.Activity
import android.content.Context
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import re.muwmix.yuma.R
import re.muwmix.yuma.download.CleanupFile
import re.muwmix.yuma.download.DownloadCleaner
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.FlacDownloaderEntryPoint
import re.muwmix.yuma.download.InferiorCopies
import re.muwmix.yuma.download.OfflineConsistencyAuditor
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.ui.component.ActionPromptDialog
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.utils.formatFileSize
import timber.log.Timber

private const val ListedGroups = 50

/** Apagar cópias inferiores e apagar todos os FLAC/MP3 baixados, sempre com confirmação. */
@Composable
fun DownloadCleanupSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadUtil = LocalDownloadUtil.current
    val cleaner = remember(context) { DownloadCleaner(context) }
    var busy by remember { mutableStateOf(false) }
    var copies by remember { mutableStateOf<List<InferiorCopies>?>(null) }
    var everything by remember { mutableStateOf<List<CleanupFile>?>(null) }
    var deleting by remember { mutableStateOf<List<CleanupFile>>(emptyList()) }

    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("DownloadCleanup").w(e, "Cleanup failed")
                Toast.makeText(context, R.string.cleanup_failed, Toast.LENGTH_LONG).show()
                busy = false
            }
        }
    }

    suspend fun finish(files: List<CleanupFile>) {
        val left = cleaner.remaining(files)
        val gone = files - left.toSet()
        // Tira a marca de "baixada" de quem ficou sem arquivo.
        val database =
            EntryPointAccessors
                .fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
                .database()
        OfflineConsistencyAuditor.auditAndRepair(context, database, downloadUtil.completedDownloadIds.value)
        busy = false
        Toast.makeText(context, resultText(context, gone, left), Toast.LENGTH_LONG).show()
    }

    val systemDelete =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) Timber.tag("DownloadCleanup").i("System delete request refused")
            val files = deleting
            work { finish(files) }
        }

    fun delete(files: List<CleanupFile>) =
        work {
            deleting = files
            val request = cleaner.systemRequest(cleaner.delete(files))
            if (request != null) systemDelete.launch(IntentSenderRequest.Builder(request).build()) else finish(files)
        }

    PreferenceGroup(title = stringResource(R.string.cleanup_title)) {
        item {
            PreferenceEntry(
                title = { Text(stringResource(if (busy) R.string.cleanup_working else R.string.cleanup_copies)) },
                description = stringResource(R.string.cleanup_copies_desc),
                icon = { Icon(painterResource(R.drawable.manage_search), contentDescription = null) },
                isEnabled = !busy,
                onClick = {
                    work {
                        val found = cleaner.inferiorCopies()
                        busy = false
                        if (found.isEmpty()) {
                            Toast.makeText(context, R.string.cleanup_copies_none, Toast.LENGTH_SHORT).show()
                        } else {
                            copies = found
                        }
                    }
                },
            )
        }
        item {
            PreferenceEntry(
                title = { Text(stringResource(if (busy) R.string.cleanup_working else R.string.cleanup_all)) },
                description = stringResource(R.string.cleanup_all_desc),
                icon = { Icon(painterResource(R.drawable.delete), contentDescription = null) },
                isEnabled = !busy,
                onClick = {
                    work {
                        val found = cleaner.allFiles()
                        busy = false
                        if (found.isEmpty()) {
                            Toast.makeText(context, R.string.cleanup_all_none, Toast.LENGTH_SHORT).show()
                        } else {
                            everything = found
                        }
                    }
                },
            )
        }
    }

    copies?.let { groups ->
        InferiorCopiesConfirmDialog(
            groups = groups,
            onDismiss = { copies = null },
            onConfirm = {
                copies = null
                // Antes de apagar: a música continua achando o arquivo que fica.
                LocalAudioIndex.redirect(context, redirectsFor(groups))
                delete(groups.flatMap { it.extras })
            },
        )
    }

    everything?.let { files ->
        ActionPromptDialog(
            title = stringResource(R.string.cleanup_all),
            onDismiss = { everything = null },
            onCancel = { everything = null },
            onConfirm = {
                everything = null
                delete(files)
            },
            content = {
                Text(stringResource(R.string.cleanup_all_confirm, files.size, formatFileSize(files.sumOf { it.size })))
            },
        )
    }
}

/** Lista o que fica e o que sai, com o total, e pede confirmação (não dá para desfazer). */
@Composable
internal fun InferiorCopiesConfirmDialog(
    groups: List<InferiorCopies>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    showFolder: Boolean = false,
    /** Gravações ao vivo/acústicas que saem sem cópia que fique no lugar. */
    versions: List<CleanupFile> = emptyList(),
) {
    val extras = groups.flatMap { it.extras } + versions
    ActionPromptDialog(
        title = stringResource(R.string.cleanup_copies),
        onDismiss = onDismiss,
        onCancel = onDismiss,
        onConfirm = onConfirm,
        content = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.cleanup_copies_confirm, extras.size, formatFileSize(extras.sumOf { it.size })),
                    style = MaterialTheme.typography.titleSmall,
                )
                groups.take(ListedGroups).forEach { group ->
                    Text(
                        stringResource(R.string.cleanup_keep, describe(group.keep, showFolder)),
                        modifier = Modifier.heightIn(min = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    group.extras.forEach {
                        Text(stringResource(R.string.cleanup_delete, describe(it, showFolder)), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (groups.size > ListedGroups) {
                    Text(stringResource(R.string.cleanup_more, groups.size - ListedGroups), style = MaterialTheme.typography.bodySmall)
                }
                if (versions.isNotEmpty()) {
                    Text(
                        stringResource(R.string.cleanup_live_versions, versions.size),
                        modifier = Modifier.heightIn(min = 32.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    versions.take(ListedGroups).forEach {
                        Text(stringResource(R.string.cleanup_delete, describe(it, showFolder)), style = MaterialTheme.typography.bodySmall)
                    }
                    if (versions.size > ListedGroups) {
                        Text(stringResource(R.string.cleanup_more, versions.size - ListedGroups), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
    )
}

/** Cada cópia apagada passa a apontar para o arquivo que fica (a música continua tocando). */
internal fun redirectsFor(groups: List<InferiorCopies>): Map<String, FlacDownloader.LocalAudioMatch> =
    groups.flatMap { group -> group.extras.map { it.uri.toString() to group.keep.toMatch() } }.toMap()

private fun describe(
    file: CleanupFile,
    showFolder: Boolean = false,
): String {
    val quality = if (file.isFlac) file.info?.label ?: "FLAC" else file.name.substringAfterLast('.').uppercase()
    val name = if (showFolder) file.folder + file.name else file.name
    return "$name ($quality, ${formatFileSize(file.size)})"
}

private fun CleanupFile.toMatch() =
    FlacDownloader.LocalAudioMatch(
        uri,
        name.substringAfterLast('.').lowercase(),
        info?.bitsPerSample,
        info?.sampleRate ?: 44100,
        size,
    )

internal fun resultText(
    context: Context,
    gone: List<CleanupFile>,
    left: List<CleanupFile>,
): String {
    val done = context.getString(R.string.cleanup_done, gone.size, formatFileSize(gone.sumOf { it.size }))
    return if (left.isEmpty()) done else done + " " + context.getString(R.string.cleanup_left, left.size)
}
