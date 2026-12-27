/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.models.ArtistItem
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.ArtistPage
import re.muwmix.yuma.innertube.pages.ArtistSection
import re.muwmix.yuma.innertube.pages.ArtistSectionLayout

class PageCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val artistPage =
        ArtistPage(
            artist = ArtistItem(id = "UC1", title = "AC/DC", thumbnail = "https://x/a.jpg", shuffleEndpoint = null, radioEndpoint = null),
            sections =
                listOf(
                    ArtistSection(
                        title = "Top",
                        items =
                            listOf(
                                SongItem(id = "s1", title = "Back In Black", artists = listOf(Artist("AC/DC", "UC1")), thumbnail = "t"),
                                AlbumItem(browseId = "b1", playlistId = "p1", title = "Power Up", artists = null, thumbnail = "t"),
                            ),
                        moreEndpoint = null,
                        layout = ArtistSectionLayout.LIST,
                    ),
                ),
            description = "About",
        )

    @Test
    fun anArtistPageComesBackEqual() = runBlocking {
        val cache = PageCache(folder.root)
        cache.save(PageSource.YOUTUBE, "artist:UC1", ArtistPage.serializer(), artistPage)

        assertEquals(artistPage, PageCache(folder.root).load(PageSource.YOUTUBE, "artist:UC1", ArtistPage.serializer()))
    }

    @Test
    fun aPageInAnUnknownFormatCountsAsNone() = runBlocking {
        val cache = PageCache(folder.root)
        cache.saveText(PageSource.YOUTUBE, "artist:UC1", "{\"artist\":3}")

        assertNull(cache.load(PageSource.YOUTUBE, "artist:UC1", ArtistPage.serializer()))
    }

    @Test
    fun leavingOneAccountKeepsThePagesOfTheOther() = runBlocking {
        val cache = PageCache(folder.root)
        cache.save(PageSource.YOUTUBE, "a", String.serializer(), "youtube")
        cache.save(PageSource.SPOTIFY, "a", String.serializer(), "spotify")

        cache.clear(PageSource.SPOTIFY)

        assertEquals("youtube", cache.load(PageSource.YOUTUBE, "a", String.serializer()))
        assertNull(cache.load(PageSource.SPOTIFY, "a", String.serializer()))
    }

    @Test
    fun theMigrationMovesOnlyCopiesOfPages() = runBlocking {
        val releases = stringPreferencesKey("github_releases_json")
        val liked = stringPreferencesKey("spotify_liked_songs_cache")
        val login = stringPreferencesKey("innerTubeCookie")
        val setting = booleanPreferencesKey("pureSound")
        val before = preferencesOf(releases to "[1]", liked to "[\"song\"]", login to "cookie", setting to true)
        val migration = CachedTextsMigration(folder.root)

        assertTrue(migration.shouldMigrate(before))
        val after = migration.migrate(before)

        assertEquals(preferencesOf(login to "cookie", setting to true), after)
        assertFalse(migration.shouldMigrate(after))
        assertEquals("[1]", ReleasesCache(folder.root).read(isPreview = false))
        assertEquals(
            listOf("song"),
            PageCache(folder.root).load(PageSource.SPOTIFY, "liked-songs", ListSerializer(String.serializer())),
        )
    }
}
