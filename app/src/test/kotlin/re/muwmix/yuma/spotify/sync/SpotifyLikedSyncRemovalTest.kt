/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.spotify.sync

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.db.entities.SpotifyMatchEntity
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.spotify.Spotify
import re.muwmix.yuma.spotify.SpotifyAccountSession
import re.muwmix.yuma.spotify.SpotifyLibraryRepository
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.spotify.models.SpotifyPaging
import re.muwmix.yuma.spotify.models.SpotifySavedTrack
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.SyncState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

/** The Spotify track "t1" is the YouTube song "yt1" in these tests. */
class SpotifyLikedSyncRemovalTest {
    private val database = mockk<MusicDatabase>(relaxed = true)
    private val repository = mockk<SpotifyLibraryRepository>(relaxed = true)
    private val state = mockk<SyncState>(relaxed = true)
    private val updated = mutableListOf<SongEntity>()
    private val withoutYoutubeVersion = mutableSetOf<String>()

    @Before
    fun setUp() {
        mockkObject(Spotify, SpotifyPlaybackResolver)
        every { state.database } returns database
        every { state.spotifyRepository } returns repository
        every { state.spotifyPlaylistSyncMutex } returns Mutex()
        every { state.syncGeneration } returns AtomicLong(0L)
        every { state.isSyncStillEnabled(any()) } returns true
        coEvery { repository.restoreSession() } returns SpotifyAccountSession(isAuthenticated = true)
        coEvery { database.withTransaction<Unit>(any()) } coAnswers {
            firstArg<suspend MusicDatabase.() -> Unit>().invoke(database)
        }
        every { database.update(any<SongEntity>()) } answers { updated += firstArg<SongEntity>() }
        coEvery { SpotifyPlaybackResolver.resolveToMetadata(any(), any(), any(), any()) } coAnswers {
            val track = firstArg<SpotifyTrack>()
            if (track.id in withoutYoutubeVersion) {
                null
            } else {
                MediaMetadata(id = "y${track.id}", title = track.id, artists = emptyList(), duration = 180)
            }
        }
    }

    @After
    fun tearDown() = unmockkAll()

    /** Announces [total] likes and delivers the first [served]; the [unreadable] ones bring no track. */
    private fun serveLikes(
        total: Int,
        served: Int = total,
        unreadable: Set<Int> = emptySet(),
    ) {
        coEvery { Spotify.likedSongs(any(), any()) } coAnswers {
            val limit = firstArg<Int>()
            val offset = secondArg<Int>()
            val page = (offset until minOf(served, offset + limit)).toList()
            val items = page.filterNot { it in unreadable }.map { SpotifySavedTrack(track = SpotifyTrack(id = "t$it", name = "t$it")) }
            Result.success(SpotifyPaging(items = items, total = total, offset = offset, rawItemCount = page.size))
        }
    }

    private fun likedLocally(spotifyIds: List<String>) {
        every { database.likedSongsByNameAsc(any()) } returns
            flowOf(
                spotifyIds.map { id ->
                    Song(SongEntity(id = "y$id", title = id, liked = true, likedSpotify = true), artists = emptyList())
                },
            )
        every { database.getSpotifyMatchesByYouTubeIds(any()) } answers {
            firstArg<List<String>>().map { match(spotifyId = it.removePrefix("y"), youtubeId = it) }
        }
    }

    private fun match(
        spotifyId: String,
        youtubeId: String,
    ) = SpotifyMatchEntity(spotifyId = spotifyId, youtubeId = youtubeId, title = "", artist = "", matchScore = 1.0)

    private suspend fun sync() = SpotifyLikedSync(state).syncSpotifyLikedSongs(authoritative = true)

    @Test
    fun onlyTheLikeRemovedOnSpotifyIsRemovedWhenOneTrackIsUnreadable() =
        runBlocking {
            serveLikes(total = 60, unreadable = setOf(5))
            likedLocally((0 until 60).filterNot { it == 5 }.map { "t$it" } + "gone")

            sync()

            assertEquals(listOf("ygone"), updated.map { it.id })
            assertFalse(updated.single().liked)
            assertFalse(updated.single().likedSpotify)
        }

    @Test
    fun aPageOfUnreadableTracksRemovesNoLike() =
        runBlocking {
            serveLikes(total = 120, unreadable = (50 until 100).toSet())
            likedLocally(((0 until 50) + (100 until 120)).map { "t$it" })

            sync()

            assertEquals(emptyList<SongEntity>(), updated)
        }

    @Test
    fun aListThatStopsBeforeTheTotalRemovesNoLike() =
        runBlocking {
            serveLikes(total = 60, served = 30)
            likedLocally((0 until 60).map { "t$it" })

            sync()

            assertEquals(emptyList<SongEntity>(), updated)
        }

    @Test
    fun aTrackReadFromSpotifyStaysLikedWhenItsYoutubeVersionIsNotFound() =
        runBlocking {
            serveLikes(total = 3)
            withoutYoutubeVersion += "t1"
            likedLocally(listOf("t0", "t1", "t2"))

            sync()

            assertEquals(emptyList<SongEntity>(), updated)
        }

    /** Two Spotify tracks can point to the same YouTube song: one of them still liked is enough. */
    @Test
    fun aSongStaysLikedWhileOneOfItsSpotifyTracksIsLiked() =
        runBlocking {
            serveLikes(total = 2)
            withoutYoutubeVersion += "t1"
            likedLocally(listOf("t0", "t1"))
            every { database.getSpotifyMatchesByYouTubeIds(any()) } returns
                listOf(match(spotifyId = "t1", youtubeId = "yt1"), match(spotifyId = "otherAlbum", youtubeId = "yt1"))

            sync()

            assertEquals(emptyList<SongEntity>(), updated)
        }
}
