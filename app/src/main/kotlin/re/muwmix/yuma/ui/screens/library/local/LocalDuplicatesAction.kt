/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library.local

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
import re.muwmix.yuma.R
import re.muwmix.yuma.download.CleanupFile
import re.muwmix.yuma.download.DownloadCleaner
import re.muwmix.yuma.download.FlacDownloaderEntryPoint
import re.muwmix.yuma.download.InferiorCopies
import re.muwmix.yuma.download.OfflineConsistencyAuditor
import re.muwmix.yuma.download.DownloadedTrackCatalogEntryPoint
import re.muwmix.yuma.download.InFlightDownloads
import re.muwmix.yuma.download.LibraryCheck
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.ui.main.LocalDownloadUtil
import re.muwmix.yuma.ui.screens.settings.InferiorCopiesConfirmDialog
import re.muwmix.yuma.ui.screens.settings.redirectsFor
import re.muwmix.yuma.ui.screens.settings.resultText
import timber.log.Timber

/**
 * Botão "Excluir duplicatas" de Arquivos locais: procura a mesma música em TODAS as pastas de música do
 * aparelho, mostra o que fica e o que sai e só apaga depois da confirmação. [onFinished] varre de novo.
 * [trigger] desenha o que inicia a busca; o padrão é um botão de ícone.
 */
@Composable
fun LocalDuplicatesAction(
    onFinished: () -> Unit,
    trigger: @Composable (isBusy: Boolean, onStart: () -> Unit) -> Unit = { isBusy, onStart ->
        DuplicatesIconButton(isBusy, onStart)
    },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadUtil = LocalDownloadUtil.current
    val cleaner = remember(context) { DownloadCleaner(context) }
    var busy by remember { mutableStateOf(false) }
    var copies by remember { mutableStateOf<List<InferiorCopies>?>(null) }
    var versions by remember { mutableStateOf<List<CleanupFile>>(emptyList()) }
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
        OfflineConsistencyAuditor.auditAndRepair(context, database, downloadUtil.completedIdsOnceLoaded())
        if (gone.isNotEmpty()) {
            // Downloads descarta na hora os arquivos lidos em cache (sem esperar o MediaStore avisar).
            InFlightDownloads.shared.clear()
            EntryPointAccessors
                .fromApplication(context.applicationContext, DownloadedTrackCatalogEntryPoint::class.java)
                .downloadedTrackCatalog()
                .refresh()
        }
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

    trigger(busy) {
        work {
            val found = cleaner.localDuplicates()
            // Ao vivo/acústicas das pastas do app saem também: fica só a gravação original.
            // external e external_primary apontam o mesmo arquivo: compara pela chave canônica.
            val inGroups = found.flatMap { it.extras }.mapTo(HashSet()) { LibraryCheck.canonicalMediaKey(it.uri.toString()) }
            val live = cleaner.liveOrAcousticVersions().filter { LibraryCheck.canonicalMediaKey(it.uri.toString()) !in inGroups }
            busy = false
            if (found.isEmpty() && live.isEmpty()) {
                Toast.makeText(context, R.string.cleanup_copies_none, Toast.LENGTH_SHORT).show()
            } else {
                versions = live
                copies = found
            }
        }
    }

    copies?.let { groups ->
        val live = versions
        InferiorCopiesConfirmDialog(
            groups = groups,
            showFolder = true,
            versions = live,
            onDismiss = { copies = null },
            onConfirm = {
                copies = null
                // Antes de apagar: a música continua achando o arquivo que fica (se ele mesmo não sair).
                val liveUris = live.mapTo(HashSet()) { it.uri }
                LocalAudioIndex.redirect(context, redirectsFor(groups.filter { it.keep.uri !in liveUris }))
                val extras = groups.flatMap { it.extras } + live
                work {
                    deleting = extras
                    val request = cleaner.systemRequest(cleaner.delete(extras, allFolders = true))
                    if (request != null) systemDelete.launch(IntentSenderRequest.Builder(request).build()) else finish(extras)
                }
            },
        )
    }
}

@Composable
private fun DuplicatesIconButton(isBusy: Boolean, onStart: () -> Unit) {
    IconButton(enabled = !isBusy, onClick = onStart) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                painter = painterResource(R.drawable.manage_search),
                contentDescription = stringResource(R.string.cleanup_copies),
            )
        }
    }
}
