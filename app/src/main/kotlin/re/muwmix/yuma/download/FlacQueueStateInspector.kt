/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.content.Context
import android.os.SystemClock
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Inspeciona o estado da fila FLAC no WorkManager usando [WorkQuery] filtrado por estado,
 * evitando carregar centenas de [WorkInfo] históricos (`SUCCEEDED`/`CANCELLED`) em playlists grandes.
 */
internal object FlacQueueStateInspector {
    private val ACTIVE_WORK_QUERY: WorkQuery =
        WorkQuery.Builder
            .fromTags(listOf(FlacDownloader.TAG))
            .addStates(listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED))
            .build()

    private val FAILED_WORK_QUERY: WorkQuery =
        WorkQuery.Builder
            .fromTags(listOf(FlacDownloader.TAG))
            .addStates(listOf(WorkInfo.State.FAILED))
            .build()

    private const val QUEUE_CACHE_TTL_MS = 2_000L

    @Volatile private var lastQueueCountAtMs: Long = 0L
    @Volatile private var cachedQueueCount: Int = 0

    /** Quantos outros downloads FLAC estão ativos (com cache curto de 2 s para evitar consultas repetidas). */
    suspend fun countQueuedOthers(
        context: Context,
        excludeWorkId: UUID,
    ): Int {
        val now = SystemClock.elapsedRealtime()
        if (now - lastQueueCountAtMs < QUEUE_CACHE_TTL_MS) return cachedQueueCount
        val count = countQueuedOthersFresh(context, excludeWorkId)
        cachedQueueCount = count
        lastQueueCountAtMs = now
        return count
    }

    /** Consulta direta filtrada por estado ativo (sem carregar histórico). */
    suspend fun countQueuedOthersFresh(
        context: Context,
        excludeWorkId: UUID,
    ): Int =
        runCatching {
            WorkManager.getInstance(context).getWorkInfos(ACTIVE_WORK_QUERY).await()
                .count { it.id != excludeWorkId && !it.state.isFinished }
        }.getOrDefault(0)

    /** Quantas faixas FLAC estão atualmente em estado FAILED no WorkManager. */
    suspend fun countFailed(context: Context): Int =
        runCatching {
            WorkManager.getInstance(context).getWorkInfos(FAILED_WORK_QUERY).await().size
        }.getOrDefault(0)

    /** true quando o trabalho foi cancelado explicitamente pelo usuário (não por restrição de rede nem pausa da fila). */
    suspend fun wasCancelledByUser(
        context: Context,
        workId: UUID,
        songId: String?,
    ): Boolean =
        withContext(NonCancellable) {
            if (FlacQueueState.isPausedFor(songId)) {
                return@withContext false
            }
            runCatching {
                WorkManager.getInstance(context).getWorkInfoById(workId).await()?.state == WorkInfo.State.CANCELLED
            }.getOrDefault(false)
        }
}
