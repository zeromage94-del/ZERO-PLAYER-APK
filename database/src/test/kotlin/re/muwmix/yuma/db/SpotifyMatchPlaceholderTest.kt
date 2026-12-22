package re.muwmix.yuma.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import re.muwmix.yuma.db.entities.SpotifyMatchEntity
import re.muwmix.yuma.models.MediaMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A `spotify:<id>` song saved as its own YouTube match made playback recurse until StackOverflowError. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpotifyMatchPlaceholderTest {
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

    private fun metadata(id: String) =
        MediaMetadata(
            id = id,
            title = "Song",
            artists = listOf(MediaMetadata.Artist("artist", "Artist")),
            duration = 180,
            spotifyTrackId = SPOTIFY_ID,
        )

    @Test
    fun theVersionTheUserChoseSurvivesAutomaticMatches() =
        runBlocking(Dispatchers.IO) {
            val chosen = SpotifyMatchEntity(SPOTIFY_ID, "chosen", "Song (Live)", "Artist", 1.0, isManualOverride = true)
            database.insert(chosen)

            database.insert(chosen.copy(youtubeId = "found", isManualOverride = false))
            database.withTransaction { insert(metadata("playedEarlier")) }
            assertEquals("chosen", database.getSpotifyMatch(SPOTIFY_ID)?.youtubeId)

            database.insert(chosen.copy(youtubeId = "other"))
            assertEquals("other", database.getSpotifyMatch(SPOTIFY_ID)?.youtubeId)

            database.forgetSpotifyMatch(SPOTIFY_ID)
            database.insert(chosen.copy(youtubeId = "found", isManualOverride = false))
            assertEquals("found", database.getSpotifyMatch(SPOTIFY_ID)?.youtubeId)
        }

    @Test
    fun savingAPlaceholderSongDoesNotCreateAMatch() =
        runBlocking(Dispatchers.IO) {
            val placeholder = metadata("spotify:$SPOTIFY_ID")

            database.withTransaction { insert(placeholder) }
            val song = database.getSongByIdBlocking(placeholder.id)
            assertNotNull(song)
            assertNull(database.getSpotifyMatch(SPOTIFY_ID))

            database.update(song!!, placeholder)
            assertNull(database.getSpotifyMatch(SPOTIFY_ID))
        }

    @Test
    fun savingAYouTubeSongStillCreatesTheMatch() =
        runBlocking(Dispatchers.IO) {
            database.withTransaction { insert(metadata("dQw4w9WgXcQ")) }

            assertEquals("dQw4w9WgXcQ", database.getSpotifyMatch(SPOTIFY_ID)?.youtubeId)
        }

    @Test
    fun openingTheDatabaseRemovesOnlyMatchesThatPointToPlaceholders() =
        runBlocking(Dispatchers.IO) {
            database.insert(match(SPOTIFY_ID, "spotify:$SPOTIFY_ID"))
            database.insert(match("good", "dQw4w9WgXcQ"))
            assertNotNull(database.getSpotifyMatch(SPOTIFY_ID))

            database.close()
            database = InternalDatabase.newInstance(context)

            assertNull(database.getSpotifyMatch(SPOTIFY_ID))
            assertEquals("dQw4w9WgXcQ", database.getSpotifyMatch("good")?.youtubeId)
        }

    private fun match(
        spotifyId: String,
        youtubeId: String,
    ) = SpotifyMatchEntity(spotifyId = spotifyId, youtubeId = youtubeId, title = "Song", artist = "Artist", matchScore = 1.0)

    private companion object {
        const val SPOTIFY_ID = "4uLU6hMCjMI75M1A2tKUQC"
    }
}
