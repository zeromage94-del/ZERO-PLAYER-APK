/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import re.muwmix.yuma.R
import re.muwmix.yuma.viewmodels.DownloadLibraryTab
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * Centraliza todas as notificações do motor FLAC:
 * - Progresso foreground agregado com limite global de frequência (evita shedding do Android);
 * - Resumo consolidado de lote (incluindo ação "Tentar falhas" quando há erros);
 * - Notificação clicável em todos os estados via [createDownloadsPendingIntent].
 */
internal object FlacNotificationPresenter {
    const val CHANNEL_ID = "download"
    const val GROUP_ACTIVE = "zero_flac_active"
    const val FAILED_SUMMARY_ID = 0x5A_F1AC
    const val FLAC_DOWNLOAD_NOTIFICATION_ID = 0x5A_F1AD
    const val BATCH_SUMMARY_NOTIFICATION_ID = 0x5A_F1AE

    private const val FOREGROUND_GLOBAL_INTERVAL_NS = 1_200_000_000L
    internal val lastForegroundNotifyNs = AtomicLong(Long.MIN_VALUE)

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.downloading),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }

    /** Reserva o intervalo global de notificações para evitar descarte por rate-limit do sistema. */
    suspend fun awaitNotificationSlot() {
        while (true) {
            val now = System.nanoTime()
            val last = lastForegroundNotifyNs.get()
            val waitNs = if (last == Long.MIN_VALUE) 0L else last + FOREGROUND_GLOBAL_INTERVAL_NS - now
            if (waitNs <= 0L) {
                if (lastForegroundNotifyNs.compareAndSet(last, now)) return
            } else {
                delay((waitNs / 1_000_000L).coerceAtLeast(10L))
            }
        }
    }

    fun tryAcquireForegroundSlot(nowNs: Long, lastWorkerAtNs: Long): Boolean {
        val lastGlobal = lastForegroundNotifyNs.get()
        return shouldEmitForegroundUpdate(nowNs, lastWorkerAtNs, lastGlobal) &&
            lastForegroundNotifyNs.compareAndSet(lastGlobal, nowNs)
    }

    fun createForegroundInfo(
        context: Context,
        title: String,
        queuedOthers: Int,
        done: Long = 0L,
        total: Long = -1L,
        bytesPerSec: Long = 0L,
    ): ForegroundInfo {
        val cancel =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, FlacCancelAllReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val builder =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(context.getString(R.string.downloading))
                .setContentText(title)
                .setSmallIcon(R.drawable.download)
                .setContentIntent(createDownloadsPendingIntent(context, DownloadLibraryTab.PROGRESS))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setGroup(GROUP_ACTIVE)
                .addAction(R.drawable.close, context.getString(R.string.flac_notif_cancel), cancel)
        if (total > 0L) {
            val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
            builder.setProgress(100, pct, false)
            builder.setSubText(
                context.getString(R.string.flac_notif_progress, mb(done), mb(total), mb(bytesPerSec)),
            )
        } else {
            builder.setProgress(0, 0, true)
            if (queuedOthers > 0) builder.setSubText(context.getString(R.string.flac_notif_queue, queuedOthers))
        }
        if (total > 0L && queuedOthers > 0) {
            builder.setContentText("$title — " + context.getString(R.string.flac_notif_queue, queuedOthers))
        }
        val notification = builder.build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                FLAC_DOWNLOAD_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(FLAC_DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun maybeShowBatchSummary(
        context: Context,
        excludeWorkId: UUID,
    ): Boolean {
        val remaining = FlacQueueStateInspector.countQueuedOthersFresh(context, excludeWorkId)
        val summary = FlacBatchSummaryTracker.consumeIfBatchFinished(remaining) ?: return false
        createNotificationChannel(context)
        val nm = NotificationManagerCompat.from(context)
        runCatching { nm.cancel(FLAC_DOWNLOAD_NOTIFICATION_ID) }
        // Consolida falha final + resumo do lote em uma única notificação coerente.
        runCatching { nm.cancel(FAILED_SUMMARY_ID) }
        if (!nm.areNotificationsEnabled()) return true
        val detail =
            FlacBatchSummaryTracker.formatLine(
                summary = summary,
                flacLabel = { n -> context.getString(R.string.flac_batch_summary_flac, n) },
                mp3Label = { n -> context.getString(R.string.flac_batch_summary_mp3, n) },
                fallbackLabel = { n -> context.getString(R.string.flac_batch_summary_youtube_fallback, n) },
                failedLabel = { n -> context.getString(R.string.flac_batch_summary_failed, n) },
            )
        val targetTab = if (summary.failedCount > 0) DownloadLibraryTab.PROGRESS else DownloadLibraryTab.DOWNLOADED
        val iconRes =
            if (summary.failedCount > 0 && summary.flacCount == 0 && summary.fallbackYoutubeCount == 0) {
                R.drawable.error
            } else {
                R.drawable.download
            }
        val builder =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(context.getString(R.string.flac_batch_summary_title))
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setSmallIcon(iconRes)
                .setContentIntent(createDownloadsPendingIntent(context, targetTab))
                .setAutoCancel(true)
        if (summary.failedCount > 0) {
            val retryIntent =
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, FlacRetryReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            builder.addAction(R.drawable.download, context.getString(R.string.flac_notif_retry_failed), retryIntent)
        }
        awaitNotificationSlot()
        nm.notify(BATCH_SUMMARY_NOTIFICATION_ID, builder.build())
        return true
    }

    @SuppressLint("MissingPermission")
    suspend fun showDownloadError(
        context: Context,
        excludeWorkId: UUID,
    ) {
        createNotificationChannel(context)
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return
        FlacBatchSummaryTracker.recordFailure()
        if (maybeShowBatchSummary(context, excludeWorkId)) return
        val failed = FlacQueueStateInspector.countFailed(context) + 1
        val retryIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, FlacRetryReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val summary =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(context.getString(R.string.flac_notif_failed_summary_title))
                .setContentText(context.getString(R.string.flac_notif_failed_summary_text, failed))
                .setSmallIcon(R.drawable.error)
                .setContentIntent(createDownloadsPendingIntent(context, DownloadLibraryTab.PROGRESS))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .addAction(R.drawable.download, context.getString(R.string.flac_notif_retry_failed), retryIntent)
                .build()
        awaitNotificationSlot()
        nm.notify(FAILED_SUMMARY_ID, summary)
    }

    @SuppressLint("MissingPermission")
    suspend fun notifyFallbackIfForegroundBlocked(
        context: Context,
        info: ForegroundInfo,
        isBlocked: () -> Boolean,
        markBlocked: () -> Unit,
        setForegroundFn: suspend (ForegroundInfo) -> Unit,
    ) {
        if (!isBlocked()) {
            try {
                setForegroundFn(info)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                markBlocked()
            }
        }
        runCatching {
            val nm = NotificationManagerCompat.from(context)
            if (nm.areNotificationsEnabled()) nm.notify(FLAC_DOWNLOAD_NOTIFICATION_ID, info.notification)
        }
    }

    private fun mb(bytes: Long): String = String.format(Locale.getDefault(), "%.1f MB", bytes / 1_048_576.0)
}
