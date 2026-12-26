/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import com.google.common.util.concurrent.Futures
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test

class FlacFailureNotificationTest {
    private val context = mockk<Context>(relaxed = true)
    private val notifications = mockk<NotificationManagerCompat>(relaxed = true)

    @Before
    fun setUp() {
        FlacBatchSummaryTracker.resetForTest()
        mockkStatic(NotificationManagerCompat::class, PendingIntent::class)
        mockkObject(WorkManager.Companion)
        mockkConstructor(NotificationCompat.Builder::class, Intent::class, NotificationCompat.BigTextStyle::class)
        every { NotificationManagerCompat.from(any()) } returns notifications
        every { notifications.areNotificationsEnabled() } returns true
        every { PendingIntent.getBroadcast(any(), any(), any(), any()) } returns mockk()
        every { PendingIntent.getActivity(any(), any(), any(), any()) } returns mockk()
        every { anyConstructed<Intent>().setAction(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().addCategory(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().setFlags(any()) } answers { self as Intent }
        every { anyConstructed<Intent>().putExtra(any<String>(), any<String>()) } answers { self as Intent }
        every { WorkManager.getInstance(any()) } returns
            mockk {
                every { getWorkInfos(any<WorkQuery>()) } returns Futures.immediateFuture(emptyList<WorkInfo>())
            }
        every { anyConstructed<NotificationCompat.BigTextStyle>().bigText(any()) } answers {
            self as NotificationCompat.BigTextStyle
        }
        every { anyConstructed<NotificationCompat.Builder>().setContentTitle(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setContentText(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setStyle(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setSmallIcon(any<Int>()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setContentIntent(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setOnlyAlertOnce(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setAutoCancel(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().addAction(any<Int>(), any(), any()) } answers {
            self as NotificationCompat.Builder
        }
        every { anyConstructed<NotificationCompat.Builder>().build() } returns mockk<Notification>()
    }

    @After
    fun tearDown() {
        FlacBatchSummaryTracker.resetForTest()
        unmockkAll()
    }

    @Test
    fun severalFailuresShareOneDismissibleNotification() = runBlocking {
        repeat(3) { FlacDownloadWorker(context, mockk(relaxed = true)).showDownloadError() }

        verify(exactly = 3) { notifications.notify(FlacDownloadWorker.FAILED_SUMMARY_ID, any()) }
        verify(exactly = 3) { notifications.notify(any<Int>(), any()) }
        verify(exactly = 3) { anyConstructed<NotificationCompat.Builder>().setContentIntent(any()) }
        verify(exactly = 3) { anyConstructed<NotificationCompat.Builder>().setAutoCancel(true) }
    }

    @Test
    fun finalBatchFailureEmitsSingleConsolidatedBatchSummaryWithRetryAction() = runBlocking {
        FlacBatchSummaryTracker.recordFlac(25_000_000L)
        FlacDownloadWorker(context, mockk(relaxed = true)).showDownloadError()

        verify(exactly = 1) { notifications.notify(FlacDownloadWorker.BATCH_SUMMARY_NOTIFICATION_ID, any()) }
        verify(exactly = 0) { notifications.notify(FlacDownloadWorker.FAILED_SUMMARY_ID, any()) }
        verify(exactly = 1) { notifications.cancel(FlacDownloadWorker.FAILED_SUMMARY_ID) }
        verify(exactly = 1) { anyConstructed<NotificationCompat.Builder>().setContentIntent(any()) }
        verify(exactly = 1) { anyConstructed<NotificationCompat.Builder>().addAction(any<Int>(), any(), any()) }
    }
}
