/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback

import android.content.ContentResolver
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.constants.PlaybackSource
import moe.rukamori.archivetune.constants.PlayerStreamClient
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.db.entities.SpotifyMatchEntity
import moe.rukamori.archivetune.download.FlacDownloader
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.engine.localFileAwareFactory
import moe.rukamori.archivetune.playback.resolvers.LocalAudioIndex
import moe.rukamori.archivetune.playback.resolvers.resolveYtPlaybackResponse
import moe.rukamori.archivetune.playback.service.resolvePlaybackDataSpec
import moe.rukamori.archivetune.spotify.SpotifyPlaceholders
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.utils.StreamUrlCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

class LocalFirstPlaybackTest {
    private val service = mockk<MusicService>(relaxed = true)
    private val database = mockk<MusicDatabase>(relaxed = true)
    private val connectivityManager = mockk<ConnectivityManager>(relaxed = true)
    private val stored = ConcurrentHashMap<String, String>()
    private val savedFormats = mutableListOf<FormatEntity>()
    private val localUri = "content://media/external_primary/audio/media/42"

    @Before
    fun setUp() {
        mockkStatic(Uri::class, SystemClock::class)
        every { SystemClock.elapsedRealtime() } returns 1_000L
        every { SystemClock.elapsedRealtimeNanos() } returns 1_000L
        every { Uri.parse(any()) } answers { uri(firstArg()) }
        mockkStatic("moe.rukamori.archivetune.playback.resolvers.YtPlaybackResolverKt")
        mockkObject(FlacDownloader, SpotifyPlaybackResolver, YouTube)
        every { YouTube.currentPlaybackAuthState() } returns mockk { every { fingerprint } returns "auth_fp" }
        coEvery { FlacDownloader.findHealthyLocalAudio(any(), any(), any(), any()) } returns null
        StreamUrlCache.clearPlaybackAuthCaches()

        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putString(any(), any()) } answers {
            stored[firstArg()] = secondArg()
            editor
        }
        val preferences = mockk<SharedPreferences>(relaxed = true)
        every { preferences.edit() } returns editor
        every { preferences.getString(any(), any()) } answers { stored[firstArg()] }
        every { preferences.all } answers { stored.toMap() }
        every { service.applicationContext } returns
            mockk<Context>(relaxed = true) { every { getSharedPreferences(any(), any()) } returns preferences }
        every { service.contentResolver } returns
            mockk<ContentResolver> { every { openFileDescriptor(any(), "r") } returns mockk(relaxed = true) }

        every { service.database } returns database
        every { service.connectivityManager } returns connectivityManager
        every { service.queueMetadataSnapshot } returns ConcurrentHashMap()
        every { service.currentPlaybackSource } returns PlaybackSource.YT_MUSIC
        every { service.isNetworkConnected } returns MutableStateFlow(false)
        every { service.audioNormalizationFactorCache } returns ConcurrentHashMap()
        every { service.contentLengthCache } returns ConcurrentHashMap()
        every { service.preferredStreamClient } returns PlayerStreamClient.ANDROID_VR
        every { database.getSpotifyMatch(any()) } returns null
        every { database.getSpotifyMatchesByYouTubeIds(any()) } returns emptyList()
        every { database.getSongByIdBlocking(any()) } returns null
        every { database.transaction(any()) } answers {
            val scope = mockk<MusicDatabase>(relaxed = true)
            every { scope.upsert(any<FormatEntity>()) } answers { savedFormats.add(firstArg()) }
            firstArg<MusicDatabase.() -> Unit>().invoke(scope)
        }
        SpotifyPlaceholders.isOnline = { false }
    }

    @After
    fun tearDown() {
        SpotifyPlaceholders.isOnline = { true }
        StreamUrlCache.clearPlaybackAuthCaches()
        unmockkAll()
    }

    private fun uri(value: String): Uri =
        mockk(relaxed = true) {
            every { this@mockk.toString() } returns value
            every { scheme } returns value.substringBefore("://", "").ifEmpty { null }
        }

    private fun offline() = every { connectivityManager.activeNetwork } returns null

    private fun online() = every { connectivityManager.activeNetwork } returns mockk<Network>()

    private fun localFile(title: String, artist: String, album: String) =
        coEvery { FlacDownloader.findHealthyLocalAudio(any(), title, artist, album) } returns
            FlacDownloader.LocalAudioMatch(uri(localUri), "flac", 24, 96_000, 50_000_000L)

    private fun song(id: String, title: String, artist: String, album: String, downloaded: Boolean) =
        Song(
            song = SongEntity(id = id, title = title, albumName = album, dateDownload = LocalDateTime.now().takeIf { downloaded }),
            artists = listOf(ArtistEntity(id = artist, name = artist)),
        )

    private fun match(spotifyId: String, youtubeId: String) =
        SpotifyMatchEntity(spotifyId = spotifyId, youtubeId = youtubeId, title = "Song", artist = "Artist", matchScore = 1.0)

    private fun resolve(id: String): DataSpec =
        service.resolvePlaybackDataSpec(DataSpec.Builder().setUri(id).setKey(id).build(), allowCacheShortCircuit = true)

    @Test
    fun unmatchedSpotifyTrackPlaysItsLocalFlacWhileOffline() {
        offline()
        val id = "spotify:offlineUnmatched"
        SpotifyPlaceholders.register(
            listOf(
                MediaMetadata(
                    id = id,
                    title = "Song",
                    artists = listOf(MediaMetadata.Artist(id = null, name = "Artist")),
                    duration = 180,
                    album = MediaMetadata.Album(id = "a", title = "Album"),
                ),
            ),
        )
        localFile("Song", "Artist", "Album")

        assertEquals(localUri, resolve(id).uri.toString())

        verify { service.setActualPlaybackSource(id, PlaybackSource.FLAC) }
        assertEquals("local_offline", savedFormats.single { it.id == "${id}_FLAC" }.playbackUrl)
        coVerify(exactly = 0) { SpotifyPlaybackResolver.resolveToMetadata(any(), any(), any(), any()) }
    }

    /** After a restart nothing is in memory: the placeholder row written by the download has to be enough. */
    @Test
    fun spotifyTrackRestoredFromTheDatabasePlaysItsLocalFlacWhileOffline() {
        offline()
        val id = "spotify:offlineFromDb"
        every { database.getSongByIdBlocking(id) } returns song(id, "Song", "Artist", "Album", downloaded = true)
        localFile("Song", "Artist", "Album")

        assertEquals(localUri, resolve(id).uri.toString())
    }

    @Test
    fun matchedSpotifyTrackPrefersTheLocalFlacOverTheYouTubeStream() {
        online()
        val youtubeId = "ytPreferLocal"
        every { database.getSongByIdBlocking(youtubeId) } returns song(youtubeId, "Song", "Artist", "Album", downloaded = true)
        localFile("Song", "Artist", "Album")
        StreamUrlCache.putCachedStreamUrl(youtubeId, "https://yt.example/a.webm", 251, 3_600, "auth_fp")

        assertEquals(localUri, resolve(youtubeId).uri.toString())
        verify { service.setActualPlaybackSource(youtubeId, PlaybackSource.FLAC) }
    }

    @Test
    fun fileDownloadedAsYouTubeIdPlaysForItsSpotifyPlaceholder() {
        offline()
        val youtubeId = "ytDownloaded"
        every { database.getSpotifyMatch("placeholderOfYt") } returns match("placeholderOfYt", youtubeId)
        every { database.getSongByIdBlocking(youtubeId) } returns song(youtubeId, "Song", "Artist", "Album", downloaded = true)
        localFile("Song", "Artist", "Album")

        assertEquals(localUri, resolve("spotify:placeholderOfYt").uri.toString())
        // The player looks the format up by the matched id, so the offline badge needs both rows.
        assertEquals(setOf("spotify:placeholderOfYt_FLAC", "${youtubeId}_FLAC"), savedFormats.map { it.id }.toSet())
    }

    @Test
    fun fileDownloadedAsPlaceholderPlaysAfterTheTrackGetsAYouTubeMatch() {
        online()
        val youtubeId = "ytMatchedLater"
        every { database.getSpotifyMatchesByYouTubeIds(listOf(youtubeId)) } returns listOf(match("matchedLater", youtubeId))
        every { database.getSongByIdBlocking(youtubeId) } returns song(youtubeId, "Song (Official Audio)", "Channel", "", downloaded = false)
        every { database.getSongByIdBlocking("spotify:matchedLater") } returns
            song("spotify:matchedLater", "Song", "Artist", "Album", downloaded = true)
        localFile("Song", "Artist", "Album")

        assertEquals(localUri, resolve(youtubeId).uri.toString())
    }

    /** The folder has the Spotify names while the library row kept the YouTube ones. */
    @Test
    fun rememberedDownloadPlaysEvenWhenTheLibraryRowHasOtherNames() {
        offline()
        val youtubeId = "ytOtherNames"
        every { database.getSongByIdBlocking(youtubeId) } returns song(youtubeId, "Song (Official Audio)", "Channel", "", downloaded = true)
        localFile("Song", "Artist", "Album")

        runBlocking { LocalAudioIndex.remember(service, youtubeId, "Song", "Artist", "Album") }

        assertEquals(localUri, resolve(youtubeId).uri.toString())
        assertEquals(localUri, LocalAudioIndex.decode(stored[youtubeId])?.uri.toString())
        assertEquals(24, LocalAudioIndex.decode(stored[youtubeId])?.bitsPerSample)
    }

    /** The register points at the 16-bit file of the first download; a 24-bit one came later. */
    @Test
    fun betterCopyInTheSameFolderReplacesTheRegisteredOne() {
        offline()
        val id = "ytTwoCopies"
        val betterUri = "content://media/external_primary/audio/media/43"
        stored[id] = "flac|16|44100|20553361|$localUri"
        every { FlacDownloader.betterCopyBeside(any(), match { it.uri.toString() == localUri }) } returns
            FlacDownloader.LocalAudioMatch(uri(betterUri), "flac", 24, 96_000, 63_351_688L)

        assertEquals(betterUri, resolve(id).uri.toString())
        assertEquals(betterUri, LocalAudioIndex.decode(stored[id])?.uri.toString())
        assertEquals(24, savedFormats.single { it.id == "${id}_FLAC" }.bitsPerSample)
    }

    @Test
    fun registeredFilePlaysWhenTheFolderCannotBeRead() {
        offline()
        val id = "ytFolderUnreadable"
        stored[id] = "flac|16|44100|20553361|$localUri"
        every { FlacDownloader.betterCopyBeside(any(), any()) } throws SecurityException("no access")

        assertEquals(localUri, resolve(id).uri.toString())
    }

    @Test
    fun songsOfADeletedCopyMoveToTheOneThatStays() {
        offline()
        val keptUri = "content://media/external_primary/audio/media/43"
        stored["ytCopyDeleted"] = "flac|16|44100|20553361|$localUri"
        stored["ytOtherSong"] = "flac|16|44100|10000000|content://media/external_primary/audio/media/7"

        LocalAudioIndex.redirect(service, mapOf(localUri to FlacDownloader.LocalAudioMatch(uri(keptUri), "flac", 24, 96_000, 63_351_688L)))

        assertEquals(keptUri, resolve("ytCopyDeleted").uri.toString())
        assertEquals("content://media/external_primary/audio/media/7", resolve("ytOtherSong").uri.toString())
    }

    @Test
    fun rejectedLocalFileIsNotOfferedAgainRightAway() {
        offline()
        val youtubeId = "ytRejected"
        every { database.getSongByIdBlocking(youtubeId) } returns song(youtubeId, "Song", "Artist", "Album", downloaded = true)
        localFile("Song", "Artist", "Album")
        runBlocking { LocalAudioIndex.remember(service, youtubeId, "Song", "Artist", "Album") }

        LocalAudioIndex.reject(youtubeId)

        assertNull(LocalAudioIndex.known(service, youtubeId))
    }

    @Test
    fun spotifyTrackWithoutFileOrMatchStillFailsInsteadOfRecursing() {
        offline()
        val id = "spotify:nothingLocal"
        SpotifyPlaceholders.register(listOf(MediaMetadata(id = id, title = "Song", artists = emptyList(), duration = 180)))
        coEvery { SpotifyPlaybackResolver.resolveToMetadata(any(), any(), any(), any()) } returns
            MediaMetadata(id = id, title = "Song", artists = emptyList(), duration = 180)

        assertThrows(PlaybackException::class.java) { resolve(id) }
    }

    @Test
    fun streamingATrackThatWasNeverDownloadedDoesNotScanFolders() {
        online()
        val youtubeId = "ytNeverDownloaded"
        every { database.getSongByIdBlocking(youtubeId) } returns song(youtubeId, "Song", "Artist", "Album", downloaded = false)
        every { service.resolveYtPlaybackResponse(any(), any(), any()) } throws IllegalStateException("streaming")

        assertThrows(IllegalStateException::class.java) { resolve(youtubeId) }
        coVerify(exactly = 0) { FlacDownloader.findHealthyLocalAudio(any(), any(), any(), any()) }
    }

    /** Under the same cache key there may be YouTube bytes: the file has to be opened directly. */
    @Test
    fun localFileIsReadDirectlyInsteadOfThroughTheCache() {
        val cached = mockk<DataSource>(relaxed = true)
        val direct = mockk<DataSource>(relaxed = true)
        every { direct.open(any()) } returns 7L
        val factory = localFileAwareFactory({ cached }, { direct })

        val opened = factory.createDataSource().open(DataSpec.Builder().setUri(uri(localUri)).setKey("ytSameKey").build())

        assertEquals(7L, opened)
        verify(exactly = 0) { cached.open(any()) }
        factory.createDataSource().open(DataSpec.Builder().setUri(uri("https://yt.example/a")).setKey("ytSameKey").build())
        verify(exactly = 1) { cached.open(any()) }
    }
}
