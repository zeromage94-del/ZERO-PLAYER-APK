/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.library.local

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.download.CleanupFile
import moe.rukamori.archivetune.download.DownloadCleaner
import moe.rukamori.archivetune.download.FlacDownloaderEntryPoint
import moe.rukamori.archivetune.download.InferiorCopies
import moe.rukamori.archivetune.download.OfflineConsistencyAuditor
import moe.rukamori.archivetune.playback.resolvers.LocalAudioIndex
import moe.rukamori.archivetune.ui.main.LocalDownloadUtil
import moe.rukamori.archivetune.ui.screens.settings.InferiorCopiesConfirmDialog
import moe.rukamori.archivetune.ui.screens.settings.redirectsFor
import moe.rukamori.archivetune.ui.screens.settings.resultText
import timber.log.Timber

/**
 * Botão "Excluir duplicatas" de Arquivos locais: procura a mesma música em TODAS as pastas de música do
 * aparelho, mostra o que fica e o que sai e só apaga depois da confirmação. [onFinished] varre de novo.
 */
@Composable
fun LocalDuplicatesAction(onFinished: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadUtil = LocalDownloadUtil.current
    val cleaner = remember(context) { DownloadCleaner(context) }
    var busy by remember { mutableStateOf(false) }
    var copies by remember { mutableStateOf<List<InferiorCopies>?>(null) }
    var deleting by remember { mutableStateOf<List<CleanupFile>>(emptyList()) }

    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag("LocalDuplicates").w(e, "Duplicate cleanup failed")
                Toast.makeText(context, R.string.cleanup_failed, Toast.LENGTH_LONG).show()
                busy = false
            }
        }
    }

    suspend fun finish(files: List<CleanupFile>) {
        val left = cleaner.remaining(files, allFolders = true)
        val gone = files - left.toSet()
        val database =
            EntryPointAccessors
                .fromApplication(context.applicationContext, FlacDownloaderEntryPoint::class.java)
                .database()
        // Tira a marca de "baixada" de quem ficou sem arquivo.
        OfflineConsistencyAuditor.auditAndRepair(context, database, downloadUtil.completedDownloadIds.value)
        busy = false
        Toast.makeText(context, resultText(context, gone, left), Toast.LENGTH_LONG).show()
        if (gone.isNotEmpty()) onFinished()
    }

    val systemDelete =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) Timber.tag("LocalDuplicates").i("System delete request refused")
            val files = deleting
            work { finish(files) }
        }

    IconButton(
        enabled = !busy,
        onClick = {
            work {
                val found = cleaner.localDuplicates()
                busy = false
                if (found.isEmpty()) {
                    Toast.makeText(context, R.string.cleanup_copies_none, Toast.LENGTH_SHORT).show()
                } else {
                    copies = found
                }
            }
        },
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                painter = painterResource(R.drawable.manage_search),
                contentDescription = stringResource(R.string.cleanup_copies),
            )
        }
    }

    copies?.let { groups ->
        InferiorCopiesConfirmDialog(
            groups = groups,
            showFolder = true,
            onDismiss = { copies = null },
            onConfirm = {
                copies = null
                // Antes de apagar: a música continua achando o arquivo que fica.
                LocalAudioIndex.redirect(context, redirectsFor(groups))
                val extras = groups.flatMap { it.extras }
                work {
                    deleting = extras
                    val request = cleaner.systemRequest(cleaner.delete(extras, allFolders = true))
                    if (request != null) systemDelete.launch(IntentSenderRequest.Builder(request).build()) else finish(extras)
                }
            },
        )
    }
}
