/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.playlist.spotify

import android.content.Context
import android.net.Uri
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.download.DownloadTrackSeed
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.download.PlaylistDownloadFormat
import moe.rukamori.archivetune.models.MediaMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** P0-9: the worker reads the song from the database, so its row must be committed before it is queued. */
class SpotifyPlaylistDownloadOrderTest {
    private val context = mockk<Context>(relaxed = true) { every { applicationContext } returns this@mockk }
    private val steps = mutableListOf<String>()
    private val database =
        mockk<MusicDatabase>(relaxed = true) {
            coEvery { withTransaction<Any?>(any()) } coAnswers {
                steps += "begin"
                delay(50)
                steps += "commit"
                Unit
            }
        }
    private val seed = DownloadTrackSeed.Resolved(MediaMetadata("track", "Song", emptyList(), 180))

    @Before
    fun setUp() {
        mockkStatic(Uri::class, DownloadService::class)
        mockkObject(WorkManager.Companion)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
        every { WorkManager.getInstance(any()) } throws IllegalStateException("not initialized")
        every { DownloadService.sendAddDownload(any(), any(), any(), any<Boolean>()) } answers { steps += "enqueue" }
        mockkObject(FlacDownloader)
        every { FlacDownloader.safManager(any()) } returns mockk()
        every {
            FlacDownloader.downloadFlac(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } answers { steps += "enqueue" }
    }

    @After
    fun tearDown() = unmockkAll()

    private fun start(format: PlaylistDownloadFormat) =
        runBlocking { SpotifyPlaylistDownload.startSeeds(context, database, listOf(seed), format = format) }

    @Test
    fun qobuzDownloadIsQueuedAfterTheRowIsCommitted() {
        coEvery { FlacDownloader.hasHealthyLocalFile(any(), any(), any(), any(), any(), any(), any(), any()) } returns false

        assertEquals(1, start(PlaylistDownloadFormat.FLAC).queued)
        assertEquals(listOf("begin", "commit", "enqueue"), steps)
    }

    @Test
    fun youtubeDownloadIsQueuedAfterTheRowIsCommitted() {
        assertEquals(1, start(PlaylistDownloadFormat.YOUTUBE).queued)
        assertEquals(listOf("begin", "commit", "enqueue"), steps)
    }

    @Test
    fun aTrackQueuedInAnotherFormatIsNotTakenAsAlreadyQueued() {
        fun work(id: String, workState: WorkInfo.State, vararg extra: String) =
            mockk<WorkInfo> {
                every { state } returns workState
                every { tags } returns setOf(FlacDownloader.TAG, FlacDownloader.SONG_TAG_PREFIX + id) + extra
            }
        val queue =
            listOf(
                work("flac", WorkInfo.State.ENQUEUED),
                work("mp3", WorkInfo.State.ENQUEUED, FlacDownloader.MP3_TAG),
                work("finished", WorkInfo.State.SUCCEEDED, FlacDownloader.MP3_TAG),
            )

        val forFlac = SpotifyPlaylistDownload.pendingQobuzOf(queue, wantsMp3 = false)
        assertEquals(setOf("flac"), forFlac.sameFormat)
        assertEquals(setOf("mp3"), forFlac.otherFormat)

        val forMp3 = SpotifyPlaylistDownload.pendingQobuzOf(queue, wantsMp3 = true)
        assertEquals(setOf("mp3"), forMp3.sameFormat)
        assertEquals(setOf("flac"), forMp3.otherFormat)
    }
}
