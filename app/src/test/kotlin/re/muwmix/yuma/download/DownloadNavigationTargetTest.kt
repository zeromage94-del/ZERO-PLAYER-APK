package re.muwmix.yuma.download

import re.muwmix.yuma.viewmodels.DownloadLibraryTab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadNavigationTargetTest {
    @After
    fun tearDown() {
        DownloadDestinationTracker.clear()
    }

    @Test
    fun `resolveDownloadCollectionRoute maps every supported prefix accurately`() {
        assertEquals("online_playlist/VLPL123", resolveDownloadCollectionRoute("ytm_playlist:VLPL123"))
        assertEquals("album/MPREb_abc", resolveDownloadCollectionRoute("album:MPREb_abc"))
        assertEquals("spotify_album/4aawyAB9vmqN3uQ7FjRGTy", resolveDownloadCollectionRoute("spotify_album:4aawyAB9vmqN3uQ7FjRGTy"))
        assertEquals("spotify_playlist/37i9dQZF1DXcBWIGoYBM5M", resolveDownloadCollectionRoute("spotify_playlist:37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals("spotify_playlist/37i9dQZF1DXcBWIGoYBM5M", resolveDownloadCollectionRoute("37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals("local_playlist/local-1", resolveDownloadCollectionRoute("local_playlist:local-1"))
        assertEquals("auto_playlist/liked", resolveDownloadCollectionRoute("auto_playlist:liked"))
        assertEquals("top_playlist/50", resolveDownloadCollectionRoute("top_playlist:50"))
        assertEquals("spotify_liked_songs", resolveDownloadCollectionRoute("spotify_liked"))
        assertEquals("FLAC", PlaylistDownloadFormat.FLAC.shortBadgeLabel())
        assertEquals("MP3 320", PlaylistDownloadFormat.MP3_320.shortBadgeLabel())
        assertEquals("YouTube", PlaylistDownloadFormat.YOUTUBE.shortBadgeLabel())
        assertEquals("artist/UC123", resolveDownloadCollectionRoute("songs:artist:UC123"))
        assertEquals("artist/UC123", resolveDownloadCollectionRoute("songs:artist_top:UC123"))
        assertNull(resolveDownloadCollectionRoute("songs:list:history"))
        assertNull(resolveDownloadCollectionRoute("spotify_tracks:spotify_recently_played_tracks_0"))
        assertNull(resolveDownloadCollectionRoute("spotify_artist_top:artist123"))
        assertNull(resolveDownloadCollectionRoute("   "))
    }

    @Test
    fun `active playlist download click navigates directly to that playlist`() {
        val destination =
            DownloadDestination.Collection(
                jobId = "37i9dQZF1DXcBWIGoYBM5M",
                route = "spotify_playlist/37i9dQZF1DXcBWIGoYBM5M",
                title = "Today's Top Hits",
            )

        val action = resolveDownloadPopupAction(isActive = true, hasFailures = false, destination = destination)
        assertEquals(
            DownloadPopupClickAction.Navigate(route = "spotify_playlist/37i9dQZF1DXcBWIGoYBM5M", downloadsTab = null),
            action,
        )
    }

    @Test
    fun `completed playlist download Abrir navigates directly to that playlist`() {
        val destination =
            DownloadDestination.Collection(
                jobId = "ytm_playlist:PL999",
                route = "online_playlist/PL999",
                title = "Minha Playlist",
            )

        val action = resolveDownloadPopupAction(isActive = false, hasFailures = false, destination = destination)
        assertEquals(
            DownloadPopupClickAction.Navigate(route = "online_playlist/PL999", downloadsTab = null),
            action,
        )
    }

    @Test
    fun `completed single track Abrir plays track directly`() {
        val track =
            DownloadDestination.SingleTrack(
                songId = "spotify:abc123",
                title = "Bohemian Rhapsody",
                artist = "Queen",
                album = "A Night at the Opera",
            )

        val action = resolveDownloadPopupAction(isActive = false, hasFailures = false, destination = track)
        assertEquals(DownloadPopupClickAction.PlaySingleTrack(track), action)
    }

    @Test
    fun `active single track download click opens Downloads progress tab`() {
        val track = DownloadDestination.SingleTrack(songId = "vid1", title = "Song")

        val action = resolveDownloadPopupAction(isActive = true, hasFailures = false, destination = track)
        assertEquals(
            DownloadPopupClickAction.Navigate(
                route = "auto_playlist/downloaded?tab=progress",
                downloadsTab = DownloadLibraryTab.PROGRESS,
            ),
            action,
        )
    }

    @Test
    fun `summary with failures always opens Downloads progress tab so user can retry`() {
        val destination =
            DownloadDestination.Collection(
                jobId = "37i9dQZF1DXcBWIGoYBM5M",
                route = "spotify_playlist/37i9dQZF1DXcBWIGoYBM5M",
                title = "Hits",
            )

        val action = resolveDownloadPopupAction(isActive = false, hasFailures = true, destination = destination)
        assertEquals(
            DownloadPopupClickAction.Navigate(
                route = "auto_playlist/downloaded?tab=progress",
                downloadsTab = DownloadLibraryTab.PROGRESS,
            ),
            action,
        )
    }

    @Test
    fun `virtual home track section falls back cleanly to Downloads`() {
        DownloadDestinationTracker.recordCollection(
            jobId = "spotify_tracks:spotify_recently_played_tracks_0",
            title = "Tocadas recentemente",
        )
        val recorded = DownloadDestinationTracker.current.value as DownloadDestination.Collection
        assertEquals("auto_playlist/downloaded", recorded.route)

        val activeAction = resolveDownloadPopupAction(isActive = true, hasFailures = false, destination = recorded)
        assertEquals(
            DownloadPopupClickAction.Navigate(
                route = "auto_playlist/downloaded?tab=progress",
                downloadsTab = DownloadLibraryTab.PROGRESS,
            ),
            activeAction,
        )

        val doneAction = resolveDownloadPopupAction(isActive = false, hasFailures = false, destination = recorded)
        assertEquals(
            DownloadPopupClickAction.Navigate(
                route = "auto_playlist/downloaded",
                downloadsTab = DownloadLibraryTab.DOWNLOADED,
            ),
            doneAction,
        )
    }

    @Test
    fun `tab bus increments sequence and consumes matching request`() {
        DownloadLibraryTabBus.requestTab(DownloadLibraryTab.PROGRESS)
        val first = DownloadLibraryTabBus.request.value!!
        assertEquals(DownloadLibraryTab.PROGRESS, first.tab)

        DownloadLibraryTabBus.requestTab(DownloadLibraryTab.DOWNLOADED)
        val second = DownloadLibraryTabBus.request.value!!
        assertTrue(second.seq > first.seq)
        assertEquals(DownloadLibraryTab.DOWNLOADED, second.tab)

        DownloadLibraryTabBus.consume(first.seq)
        assertEquals(second, DownloadLibraryTabBus.request.value)

        DownloadLibraryTabBus.consume(second.seq)
        assertNull(DownloadLibraryTabBus.request.value)
    }

    @Test
    fun `resolveConcreteNavRoute and same-route detection avoid redundant navigation`() {
        val albumConcrete =
            resolveConcreteNavRoute("spotify_album/{albumId}") { key ->
                if (key == "albumId") "4aawyAB9vmqN3uQ7FjRGTy" else null
            }
        assertEquals("spotify_album/4aawyAB9vmqN3uQ7FjRGTy", albumConcrete)
        assertTrue(isSameDownloadDestinationRoute(albumConcrete, "spotify_album/4aawyAB9vmqN3uQ7FjRGTy"))
        assertTrue(!isSameDownloadDestinationRoute(albumConcrete, "spotify_album/otherId"))

        val downloadsConcrete =
            resolveConcreteNavRoute("auto_playlist/{playlist}?tab={tab}") { key ->
                if (key == "playlist") "downloaded" else null
            }
        assertEquals("auto_playlist/downloaded", downloadsConcrete)
        assertTrue(isSameDownloadDestinationRoute(downloadsConcrete, "auto_playlist/downloaded?tab=progress"))
        assertTrue(isSameDownloadDestinationRoute(downloadsConcrete, "auto_playlist/downloaded"))
        assertTrue(!isSameDownloadDestinationRoute(downloadsConcrete, "auto_playlist/liked"))
        assertTrue(isSameDownloadDestinationRoute("downloads", "auto_playlist/downloaded?tab=progress"))
        assertTrue(!isSameDownloadDestinationRoute("downloads", "auto_playlist/liked"))

        assertNull(resolveConcreteNavRoute("spotify_album/{albumId}") { null })
    }
}
