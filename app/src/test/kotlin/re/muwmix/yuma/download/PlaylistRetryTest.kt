package re.muwmix.yuma.download

import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.ui.screens.playlist.spotify.PlaylistTrackEvent
import re.muwmix.yuma.ui.screens.playlist.spotify.SpotifyPlaylistDownload

/** "Tentar de novo" no painel da playlist: o pedido volta igual ao original. */
class PlaylistRetryTest {
    @get:Rule
    val files = TemporaryFolder()

    private val context = mockk<Context>(relaxed = true)
    private val workManager = mockk<WorkManager>()

    @Before
    fun setUp() {
        mockkStatic(SystemClock::class, NotificationManagerCompat::class)
        mockkObject(WorkManager.Companion, SpotifyPlaylistDownload, FlacDownloader)
        every { SystemClock.elapsedRealtime() } returns 1_000L
        every { NotificationManagerCompat.from(any()) } returns mockk(relaxed = true)
        every { WorkManager.getInstance(any()) } returns workManager
        every { context.applicationContext } returns context
        every { context.filesDir } returns files.root
        every {
            FlacDownloader.downloadFlac(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } just Runs
    }

    @After
    fun tearDown() {
        PlaylistDownloadCoordinator.jobs.value.keys.forEach { PlaylistDownloadCoordinator.dismiss(it) }
        unmockkAll()
    }

    private fun failedWork(id: String, isrc: String, track: Int, formatId: Int) =
        mockk<WorkInfo> {
            every { state } returns WorkInfo.State.FAILED
            every { outputData } returns
                Data.Builder()
                    .putString("songId", id)
                    .putString("title", "Faixa $id")
                    .putString("artist", "Artista")
                    .putString("album", "Álbum")
                    .putString(FlacDownloader.KEY_ISRC, isrc)
                    .putInt(FlacDownloader.KEY_TRACK_NUMBER, track)
                    .putInt(FlacDownloader.KEY_FORMAT_ID, formatId)
                    .putBoolean(FlacDownloader.KEY_ALLOW_FALLBACK, false)
                    .build()
        }

    @Test
    fun `retry keeps the original request and only touches the asked songs`() = runBlocking {
        every { workManager.getWorkInfosByTagFlow(FlacDownloader.TAG) } returns
            flowOf(listOf(failedWork("a", "BRABC2500001", 7, 5), failedWork("other", "BRABC2500002", 8, 5)))
        coEvery { SpotifyPlaylistDownload.startSeeds(any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            val onEvent = arg<(PlaylistTrackEvent) -> Unit>(8)
            onEvent(PlaylistTrackEvent.Queued("a", "Faixa a", "Artista", "Álbum"))
            onEvent(PlaylistTrackEvent.Queued("gone", "Faixa gone", "Artista", "Álbum"))
            mockk(relaxed = true)
        }
        PlaylistDownloadCoordinator.startSeeds(context, mockk(), "p", emptyList(), emptySet(), PlaylistDownloadFormat.FLAC)
        withTimeout(5_000) { PlaylistDownloadCoordinator.jobs.first { it["p"]?.phase == PlaylistDownloadPhase.QUEUED } }

        PlaylistDownloadCoordinator.retryFailed(context, "p", listOf("a", "gone"))

        verify(timeout = 5_000, exactly = 1) {
            FlacDownloader.downloadFlac(
                context, "a", "Faixa a", "Artista", "Álbum",
                formatId = 5, trackNumber = 7, discNumber = null, replacePending = false,
                allowFallback = false, fromBatch = true, isrc = "BRABC2500001", requireWifi = false,
            )
        }
        // Sem o registro da falha: vai com os dados do painel, ainda como parte da playlist.
        verify(timeout = 5_000, exactly = 1) {
            FlacDownloader.downloadFlac(
                context, "gone", "Faixa gone", "Artista", "Álbum",
                formatId = null, trackNumber = null, discNumber = null, replacePending = true,
                allowFallback = true, fromBatch = true, isrc = null, requireWifi = false,
            )
        }
        verify(exactly = 0) {
            FlacDownloader.downloadFlac(any(), "other", any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }
}
