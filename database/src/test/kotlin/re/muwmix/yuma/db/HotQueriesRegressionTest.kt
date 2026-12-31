package re.muwmix.yuma.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Event
import re.muwmix.yuma.db.entities.RelatedSongMap
import re.muwmix.yuma.db.entities.SongArtistMap
import re.muwmix.yuma.db.entities.SongEntity
import java.time.LocalDateTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HotQueriesRegressionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: MusicDatabase

    @Before
    fun setUp() {
        context.deleteDatabase(InternalDatabase.DB_NAME)
        database = InternalDatabase.newInstance(context)
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(InternalDatabase.DB_NAME)
    }

    @Test
    fun allArtistsByPlayTimeAvoidsCartesianProductAndOrdersPlayedBeforeBookmarked() =
        runBlocking(Dispatchers.IO) {
            val now = LocalDateTime.of(2026, 6, 1, 12, 0)
            database.insert(ArtistEntity(id = "a1", name = "Most Played"))
            database.insert(ArtistEntity(id = "a2", name = "Second Played"))
            database.insert(ArtistEntity(id = "a3", name = "Bookmarked Only", bookmarkedAt = now))
            database.insert(ArtistEntity(id = "a4", name = "Unplayed"))

            database.insert(SongEntity(id = "s1", title = "Track 1"))
            database.insert(SongEntity(id = "s2", title = "Track 2"))
            database.insert(SongArtistMap(songId = "s1", artistId = "a1", position = 0))
            database.insert(SongArtistMap(songId = "s2", artistId = "a2", position = 0))
            database.insert(Event(songId = "s1", timestamp = now, playTime = 50_000L))
            database.insert(Event(songId = "s2", timestamp = now, playTime = 10_000L))

            val artists = database.allArtistsByPlayTime().first().map { it.artist.id }
            assertEquals(listOf("a1", "a2", "a3", "a4"), artists)
        }

    @Test
    fun mostPlayedSongsAndArtistsRespectLimitWhenBlockedArtistHasHighestPlayTime() =
        runBlocking(Dispatchers.IO) {
            val now = LocalDateTime.of(2026, 6, 1, 12, 0)
            val fromMs = now.minusDays(1).toInstant(ZoneOffset.UTC).toEpochMilli()
            val toMs = now.plusDays(1).toInstant(ZoneOffset.UTC).toEpochMilli()

            database.insert(ArtistEntity(id = "blocked", name = "Blocked", blockedAt = now))
            database.insert(ArtistEntity(id = "ok1", name = "Allowed 1"))
            database.insert(ArtistEntity(id = "ok2", name = "Allowed 2"))

            database.insert(SongEntity(id = "s_blocked", title = "Blocked Song"))
            database.insert(SongEntity(id = "s_ok1", title = "Allowed Song 1"))
            database.insert(SongEntity(id = "s_ok2", title = "Allowed Song 2"))

            database.insert(SongArtistMap(songId = "s_blocked", artistId = "blocked", position = 0))
            database.insert(SongArtistMap(songId = "s_ok1", artistId = "ok1", position = 0))
            database.insert(SongArtistMap(songId = "s_ok2", artistId = "ok2", position = 0))

            database.insert(Event(songId = "s_blocked", timestamp = now, playTime = 900_000L))
            database.insert(Event(songId = "s_ok1", timestamp = now, playTime = 300_000L))
            database.insert(Event(songId = "s_ok2", timestamp = now, playTime = 100_000L))

            val topSongs = database.mostPlayedSongs(fromTimeStamp = fromMs, limit = 2, offset = 0, toTimeStamp = toMs).first()
            assertEquals(listOf("s_ok1", "s_ok2"), topSongs.map { it.id })

            val topStats = database.mostPlayedSongsStats(fromTimeStamp = fromMs, limit = 2, offset = 0, toTimeStamp = toMs).first()
            assertEquals(listOf("s_ok1", "s_ok2"), topStats.map { it.id })

            val topArtists = database.mostPlayedArtists(fromTimeStamp = fromMs, limit = 2, offset = 0, toTimeStamp = toMs).first()
            assertEquals(listOf("ok1", "ok2"), topArtists.map { it.artist.id })
        }

    @Test
    fun relatedSongsReturnsDistinctMatchesWithoutDuplicateRows() =
        runBlocking(Dispatchers.IO) {
            database.insert(SongEntity(id = "seed", title = "Seed"))
            database.insert(SongEntity(id = "rel1", title = "Rel 1"))
            database.insert(SongEntity(id = "rel2", title = "Rel 2"))
            database.insert(RelatedSongMap(songId = "seed", relatedSongId = "rel1"))
            database.insert(RelatedSongMap(songId = "seed", relatedSongId = "rel1"))
            database.insert(RelatedSongMap(songId = "seed", relatedSongId = "rel2"))

            val flowResult = database.getRelatedSongs("seed").first().map { it.id }.toSet()
            val listResult = database.relatedSongs("seed").map { it.id }
            assertEquals(setOf("rel1", "rel2"), flowResult)
            assertEquals(2, listResult.size)
            assertEquals(setOf("rel1", "rel2"), listResult.toSet())
        }

    @Test
    fun incrementPlayCountIsAtomicAndOfflineProjectionClearsTargetedDownloads() =
        runBlocking(Dispatchers.IO) {
            val now = LocalDateTime.of(2026, 6, 1, 12, 0)
            database.insert(SongEntity(id = "s1", title = "Track 1", dateDownload = now, isLocal = false))
            database.insert(SongEntity(id = "s2", title = "Track 2", dateDownload = now, isLocal = true))

            database.incrementPlayCount("s1")
            database.incrementPlayCount("s1")
            assertEquals(2, database.getLifetimePlayCount("s1").first())

            val before = database.allSongsOfflineProjection().associateBy { it.id }
            assertEquals(now, before.getValue("s1").dateDownload)
            assertEquals(true, before.getValue("s2").isLocal)

            database.clearDateDownloadByIds(listOf("s1"))
            val after = database.allSongsOfflineProjection().associateBy { it.id }
            assertNull(after.getValue("s1").dateDownload)
            assertEquals(now, after.getValue("s2").dateDownload)
        }
}
