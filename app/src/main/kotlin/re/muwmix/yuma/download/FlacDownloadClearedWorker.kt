/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * Ocupa o nome único `flac_download_<id>` depois que o usuário apaga o FLAC, para o menu da faixa
 * deixar de mostrar "Remover download". Termina como falha, sem tag: não entra na fila Qobuz nem na
 * lista de erros. Antes disso `pruneWork()` apagava o histórico de todos os downloads.
 */
class FlacDownloadClearedWorker(
    context: Context,
    params: WorkerParameters,
) : Worker(context, params) {
    override fun doWork(): Result = Result.failure()
}
