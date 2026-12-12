/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test

class FlacFailureNotificationTest {
    private val context = mockk<Context>(relaxed = true)
    private val notifications = mockk<NotificationManagerCompat>(relaxed = true)

    @Before
    fun setUp() {
        mockkStatic(NotificationManagerCompat::class, PendingIntent::class)
        mockkObject(WorkManager.Companion)
        mockkConstructor(NotificationCompat.Builder::class, Intent::class)
        every { NotificationManagerCompat.from(any()) } returns notifications
        every { notifications.areNotificationsEnabled() } returns true
        every { PendingIntent.getBroadcast(any(), any(), any(), any()) } returns mockk()
        every { WorkManager.getInstance(any()) } returns
            mockk { every { getWorkInfosByTagFlow(any()) } returns flowOf(emptyList()) }
        every { anyConstructed<NotificationCompat.Builder>().setContentTitle(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setContentText(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setSmallIcon(any<Int>()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setOnlyAlertOnce(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().setAutoCancel(any()) } answers { self as NotificationCompat.Builder }
        every { anyConstructed<NotificationCompat.Builder>().addAction(any<Int>(), any(), any()) } answers {
            self as NotificationCompat.Builder
        }
        every { anyConstructed<NotificationCompat.Builder>().build() } returns mockk<Notification>()
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun severalFailuresShareOneDismissibleNotification() = runBlocking {
        repeat(3) { FlacDownloadWorker(context, mockk(relaxed = true)).showDownloadError() }

        verify(exactly = 3) { notifications.notify(FlacDownloadWorker.FAILED_SUMMARY_ID, any()) }
        verify(exactly = 3) { notifications.notify(any<Int>(), any()) }
        verify(exactly = 3) { anyConstructed<NotificationCompat.Builder>().setAutoCancel(true) }
    }
}
