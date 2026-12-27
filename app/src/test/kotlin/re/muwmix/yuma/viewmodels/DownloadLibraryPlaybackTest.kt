/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.viewmodels

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Playlist
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.download.QobuzDownloadLibrary
import re.muwmix.yuma.download.QobuzDownloadedItem
import re.muwmix.yuma.downloads.DownloadEntryUiModel
import re.muwmix.yuma.downloads.DownloadMediaType
import re.muwmix.yuma.downloads.DownloadRepository
import re.muwmix.yuma.downloads.DownloadRepositorySnapshot
import re.muwmix.yuma.downloads.ManageDownloadsUseCase
import re.muwmix.yuma.downloads.QobuzQueueUiModel

/** Tapping a downloaded track on the Downloads screen must play it. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadLibraryPlaybackTest {
    private val database = mockk<MusicDatabase>()
    private val repository = mockk<DownloadRepository>(relaxed = true)
    private val screen = CoroutineScope(Dispatchers.Unconfined + Job())
    private val viewModels = mutableListOf<DownloadLibraryViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } returns 1_000L
        coEvery { database.getSongsByIds(any()) } returns emptyList()
        youtube(songs = emptyList(), playlists = emptyList(), maps = emptyList())
    }

    @After
    fun tearDown() {
        screen.cancel()
        // Their flows stop five seconds after the screen closes, on a Main that would no longer be there.
        runBlocking { viewModels.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun youtube(songs: List<Song>, playlists: List<Playlist>, maps: List<PlaylistSongMap>) {
        val downloads =
            songs.associate { song ->
                val request = DownloadRequest.Builder(song.song.id, mockk<Uri>(relaxed = true)).setData(song.song.title.toByteArray()).build()
                song.song.id to Download(request, Download.STATE_COMPLETED, 0L, 1L, 1L, 0, Download.FAILURE_REASON_NONE)
            }
        every { repository.observeDownloads() } returns
            flowOf(DownloadRepositorySnapshot(songs, emptyList(), playlists, maps, downloads))
    }

    private fun qobuz(id: String, title: String) =
        QobuzDownloadedItem(id, title, "Artist", "Album", "https://img.example/$title.jpg", "FLAC 24-bit", 1_000L)

    private fun song(id: String, title: String, artist: String = "Artist") =
        Song(SongEntity(id = id, title = title, duration = 200), listOf(ArtistEntity(id = artist, name = artist)))

    /** The ViewModel with its screen open, so the list of downloads is loaded as on the device. */
    private suspend fun openScreen(vararg items: QobuzDownloadedItem): DownloadLibraryViewModel {
        val library = mockk<QobuzDownloadLibrary> { every { observe() } returns flowOf(items.toList()) }
        val viewModel =
            DownloadLibraryViewModel(ManageDownloadsUseCase(repository), mockk(relaxed = true), library, database, mockk(relaxed = true))
        viewModels += viewModel
        screen.launch { viewModel.screenState.collect {} }
        screen.launch { viewModel.qobuzDownloads.collect {} }
        withTimeout(5_000) {
            viewModel.screenState.first { it !is DownloadLibraryScreenState.Loading }
            viewModel.qobuzDownloads.first { it.size == items.size }
        }
        return viewModel
    }

    private suspend fun DownloadLibraryViewModel.nextPlay() =
        withTimeout(5_000) { events.first() } as DownloadLibraryEvent.PlaySong

    @Test
    fun qobuzTrackPlaysWithTheWholeSectionAsQueueWhenThereIsNoYouTubeDownload() = runBlocking {
        val items = arrayOf(qobuz("yt1", "First"), qobuz("spotify:abc", "Second"), qobuz("yt3", "Third"))
        coEvery { database.getSongsByIds(any()) } returns listOf(song("spotify:abc", "Second", artist = "Full Artist"))
        val viewModel = openScreen(*items)
        assertTrue(viewModel.screenState.value is DownloadLibraryScreenState.Empty)

        viewModel.playQobuz(items[1])
        val event = viewModel.nextPlay()

        assertEquals(1, event.startIndex)
        // The spotify:<id> is kept: it is the key the player uses to find the local file.
        assertEquals(listOf("yt1", "spotify:abc", "yt3"), event.queue.map { it.id })
        assertEquals("spotify:abc", event.metadata.id)
        assertEquals("Full Artist", event.metadata.artists.single().name)
        assertEquals(200, event.metadata.duration)
        // Not in the database any more: the names shown on the card are used.
        assertEquals("First", event.queue[0].title)
        assertEquals("Artist", event.queue[0].artists.single().name)
    }

    @Test
    fun qobuzTrackStillPlaysWhenTheDatabaseFails() = runBlocking {
        coEvery { database.getSongsByIds(any()) } throws IllegalStateException("closed")
        val item = qobuz("spotify:abc", "Song")
        val viewModel = openScreen(item)

        viewModel.playQobuz(item)

        assertEquals(listOf("spotify:abc"), viewModel.nextPlay().queue.map { it.id })
    }

    @Test
    fun youTubeTrackPlaysFromTheSongListAndFromInsideAnExpandedPlaylist() = runBlocking {
        val playlist = Playlist(PlaylistEntity(id = "LP1", name = "Mix"), songCount = 2, songThumbnails = emptyList())
        youtube(
            songs = listOf(song("a", "A"), song("b", "B")),
            playlists = listOf(playlist),
            maps = listOf(PlaylistSongMap(playlistId = "LP1", songId = "a"), PlaylistSongMap(playlistId = "LP1", songId = "b")),
        )
        val viewModel = openScreen()
        val sections = (viewModel.screenState.value as DownloadLibraryScreenState.Success).library.downloadedSections
        val loose = sections.single { it.mediaType == DownloadMediaType.SONG }.entries.first { it.songIds == listOf("b") }
        val child = sections.single { it.mediaType == DownloadMediaType.PLAYLIST }.entries.single().children.first { it.songIds == listOf("a") }

        for ((entry, id) in listOf(loose to "b", child to "a")) {
            viewModel.open(entry)
            val event = viewModel.nextPlay()
            assertEquals(id, event.metadata.id)
            assertEquals(id, event.queue[event.startIndex].id)
            assertEquals(setOf("a", "b"), event.queue.map { it.id }.toSet())
        }
    }

    @Test
    fun playAllAndShuffleQueueEveryListedSongOfBothSources() = runBlocking {
        youtube(songs = listOf(song("a", "A"), song("b", "B")), playlists = emptyList(), maps = emptyList())
        // The YouTube downloads finished at 1: one file is newer and the other is older than both.
        val viewModel = openScreen(qobuz("q1", "One").copy(downloadedAtMs = 2L), qobuz("q2", "Two").copy(downloadedAtMs = 0L))

        viewModel.playAll(shuffle = false)
        val inOrder = viewModel.nextPlay()
        assertEquals("q1", inOrder.queue.first().id)
        assertEquals("q2", inOrder.queue.last().id)
        assertEquals(setOf("q1", "q2", "a", "b"), inOrder.queue.map { it.id }.toSet())
        assertEquals(0, inOrder.startIndex)

        viewModel.playAll(shuffle = true)
        val shuffled = viewModel.nextPlay()
        assertEquals(inOrder.queue.map { it.id }.toSet(), shuffled.queue.map { it.id }.toSet())
        assertEquals(shuffled.queue.first().id, shuffled.metadata.id)
    }

    @Test
    fun aFilePlaysWithTheYouTubeDownloadsAroundItInTheQueue() = runBlocking {
        youtube(songs = listOf(song("a", "A")), playlists = emptyList(), maps = emptyList())
        val file = qobuz("q1", "One").copy(downloadedAtMs = 0L)
        val viewModel = openScreen(file)

        viewModel.play(DownloadedItem.File(file))
        val event = viewModel.nextPlay()

        assertEquals(listOf("a", "q1"), event.queue.map { it.id })
        assertEquals(1, event.startIndex)
    }

    @Test
    fun theSortOrderAppliesToBothSourcesTogether() = runBlocking {
        youtube(songs = listOf(song("a", "banana"), song("b", "Damson")), playlists = emptyList(), maps = emptyList())
        val viewModel = openScreen(qobuz("q1", "Cherry"), qobuz("q2", "apple"))
        screen.launch { viewModel.downloadedItems.collect {} }

        viewModel.selectSort(DownloadLibrarySort(DownloadLibrarySortField.NAME, DownloadLibrarySortOrder.ASCENDING))
        withTimeout(5_000) {
            viewModel.downloadedItems.first { items -> items.map { it.title } == listOf("apple", "banana", "Cherry", "Damson") }
        }

        viewModel.selectSort(DownloadLibrarySort(DownloadLibrarySortField.NAME, DownloadLibrarySortOrder.DESCENDING))
        withTimeout(5_000) {
            viewModel.downloadedItems.first { items -> items.map { it.title } == listOf("Damson", "Cherry", "banana", "apple") }
        }
        Unit
    }

    @Test
    fun theYouTubeFormatIsReadUnderTheIdOfTheSource() = runBlocking {
        youtube(songs = listOf(song("a", "A"), song("b", "B")), playlists = emptyList(), maps = emptyList())
        coEvery { database.formatsByIds(match { it.toSet() == setOf("a_YT_MUSIC", "b_YT_MUSIC") }) } returns
            listOf(
                FormatEntity(
                    id = "a_YT_MUSIC",
                    itag = 251,
                    mimeType = "audio/webm",
                    codecs = "opus",
                    bitrate = 142_602,
                    sampleRate = 48_000,
                    contentLength = 1L,
                    loudnessDb = null,
                    playbackUrl = null,
                ),
            )
        val viewModel = openScreen()
        screen.launch { viewModel.youtubeQualities.collect {} }

        val qualities = withTimeout(5_000) { viewModel.youtubeQualities.first { it.isNotEmpty() } }

        assertEquals(setOf("a"), qualities.keys)
        assertEquals("Opus", qualities.getValue("a").codec)
    }

    @Test
    fun pauseAllStopsOnlyTheQueuesThatHaveSomething() = runBlocking {
        val queue = QobuzQueueUiModel(count = 3, progress = 0.5f, speedBytesPerSecond = 10L)
        every { repository.observeQobuzQueue() } returns flowOf(queue)
        val viewModel = openScreen()
        screen.launch { viewModel.qobuzQueue.collect {} }
        withTimeout(5_000) { viewModel.qobuzQueue.first { it == queue } }

        viewModel.pauseAll()

        coVerify(timeout = 5_000, exactly = 1) { repository.pauseQobuzQueue() }
        coVerify(exactly = 0) { repository.pause(any()) }
    }

    @Test
    fun theFormatFilterChangesTheListAndWhatPlayAllPlays() = runBlocking {
        youtube(songs = listOf(song("a", "A")), playlists = emptyList(), maps = emptyList())
        val mp3 = qobuz("q2", "Two").copy(badge = "MP3 320")
        val viewModel = openScreen(qobuz("q1", "One"), mp3)

        for ((format, ids) in listOf(
            DownloadFormatFilter.FLAC to setOf("q1"),
            DownloadFormatFilter.MP3 to setOf("q2"),
            DownloadFormatFilter.YOUTUBE to setOf("a"),
            DownloadFormatFilter.ALL to setOf("q1", "q2", "a"),
        )) {
            viewModel.selectFormat(format)
            val youtubeListed = "a" in ids
            withTimeout(5_000) {
                viewModel.qobuzDownloads.first { items -> items.map { it.songId }.toSet() == ids - "a" }
                viewModel.screenState.first {
                    (it as? DownloadLibraryScreenState.Success)?.library?.downloadedSections?.isNotEmpty() == youtubeListed
                }
            }
            viewModel.playAll(shuffle = false)
            assertEquals(ids, viewModel.nextPlay().queue.map { it.id }.toSet())
        }
    }

    @Test
    fun summaryCountsEachSongOnceAndAddsTheSizes() = runBlocking {
        val playlist = Playlist(PlaylistEntity(id = "LP1", name = "Mix"), songCount = 2, songThumbnails = emptyList())
        youtube(
            songs = listOf(song("a", "A"), song("b", "B")),
            playlists = listOf(playlist),
            maps = listOf(PlaylistSongMap(playlistId = "LP1", songId = "a"), PlaylistSongMap(playlistId = "LP1", songId = "b")),
        )
        val viewModel = openScreen(qobuz("q1", "One"))
        val sections =
            (viewModel.screenState.value as DownloadLibraryScreenState.Success).library.downloadedSections.map { section ->
                section.copy(entries = section.entries.map { it.copy(sizeBytes = 10L) })
            }

        assertEquals(
            DownloadedSummary(
                songCount = 3,
                sizeBytes = 1_020L,
                flacCount = 1,
                youtubeCount = 2,
                flacBytes = 1_000L,
                youtubeBytes = 20L,
            ),
            downloadedSummaryOf(sections, viewModel.qobuzDownloads.value),
        )
    }

    @Test
    fun retryAllFailedCoversBothSources() = runBlocking {
        val viewModel = openScreen()

        viewModel.retryAllFailed(listOf("a"))

        coVerify(timeout = 5_000, exactly = 1) { repository.retryFailed(listOf("a")) }
        coVerify(timeout = 5_000, exactly = 1) { repository.retryFailedQobuz() }
    }

    @Test
    fun cancelAllReachesEverySourceEvenWithoutYouTubeDownloads() = runBlocking {
        val queue = QobuzQueueUiModel(count = 3, progress = 0.5f, speedBytesPerSecond = 10L)
        every { repository.observeQobuzQueue() } returns flowOf(queue)
        val viewModel = openScreen()
        screen.launch { viewModel.qobuzQueue.collect {} }
        withTimeout(5_000) { viewModel.qobuzQueue.first { it == queue } }

        viewModel.cancelAll()

        coVerify(timeout = 5_000, exactly = 1) { repository.cancelAll() }
    }

    @Test
    fun cancellingACollectionInProgressIsNotARemovalOfTheWholeCollection() = runBlocking {
        val viewModel = openScreen()
        val entry = mockk<DownloadEntryUiModel> {
            every { id } returns "playlist"
            every { songIds } returns listOf("done", "queued")
        }

        viewModel.cancel(entry)

        coVerify(timeout = 5_000, exactly = 1) { repository.cancel(listOf("done", "queued")) }
        coVerify(exactly = 0) { repository.remove(any()) }
    }

    @Test
    fun fallbackUpgradeExcludesSongsAlreadyDownloadedInQobuzAndQueuesRemaining() = runBlocking {
        youtube(songs = listOf(song("fb1", "Fallback 1"), song("fb2", "Fallback 2"), song("normal", "Normal")), playlists = emptyList(), maps = emptyList())
        every { repository.observeFallbackBadgeIds() } returns flowOf(setOf("fb1", "fb2"))
        every { repository.observeQobuzUnavailableIds() } returns flowOf(emptySet())
        coEvery { repository.upgradeFallbackToFlac(any()) } returns 1
        // fb1 já ganhou FLAC no Qobuz; só fb2 precisa de upgrade.
        val viewModel = openScreen(qobuz("fb1", "Fallback 1"))
        screen.launch { viewModel.fallbackUpgradeIds.collect {} }
        withTimeout(5_000) {
            viewModel.fallbackUpgradeIds.first { it == listOf("fb2") }
        }

        viewModel.upgradeFallbackToFlac()

        coVerify(timeout = 5_000, exactly = 1) { repository.upgradeFallbackToFlac(listOf("fb2")) }
    }

    @Test
    fun fallbackUpgradeSkipsSongsTheQobuzCatalogDoesNotHave(): Unit = runBlocking {
        youtube(songs = listOf(song("fb1", "Fallback 1"), song("fb2", "Fallback 2")), playlists = emptyList(), maps = emptyList())
        every { repository.observeFallbackBadgeIds() } returns flowOf(setOf("fb1", "fb2"))
        // fb1 já foi tentada e o Qobuz não tem: o botão só oferece fb2.
        every { repository.observeQobuzUnavailableIds() } returns flowOf(setOf("fb1"))
        val viewModel = openScreen()
        screen.launch { viewModel.fallbackUpgradeIds.collect {} }
        withTimeout(5_000) {
            viewModel.fallbackUpgradeIds.first { it == listOf("fb2") }
        }
    }
}
