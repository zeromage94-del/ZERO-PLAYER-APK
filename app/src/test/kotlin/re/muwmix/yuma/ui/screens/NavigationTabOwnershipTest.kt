package re.muwmix.yuma.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.ui.navigation.selectedTab
import re.muwmix.yuma.ui.navigation.showsNavigationBar

class NavigationTabOwnershipTest {
    private val tabs = Screens.MainScreens

    @Test
    fun mainScreens_areHomeSearchLibraryAndDownloads() {
        assertEquals(listOf("home", "search", "library", "downloads"), tabs.map { it.route })
    }

    @Test
    fun tabRoute_selectsItsOwnTab() {
        tabs.forEach { tab -> assertEquals(tab, selectedTab(tab.route, Screens.Home.route, tabs)) }
    }

    @Test
    fun innerPage_keepsTheTabItWasOpenedFrom() {
        assertEquals(Screens.Search, selectedTab("album/{albumId}", Screens.Search.route, tabs))
        assertEquals(Screens.Library, selectedTab("spotify_playlist/{playlistId}", Screens.Library.route, tabs))
        assertEquals(Screens.Home, selectedTab("history", Screens.Home.route, tabs))
    }

    @Test
    fun unknownLastTab_fallsBackToTheFirst() {
        assertEquals(Screens.Home, selectedTab("album/{albumId}", "removed_tab", tabs))
    }

    @Test
    fun navigationBar_staysOnMusicPages() {
        val routes =
            listOf(
                null,
                "home",
                "downloads",
                "album/{albumId}",
                "artist/{artistId}",
                "artist/{artistId}/items?browseId={browseId}&params={params}&title={title}",
                "local_playlist/{playlistId}",
                "online_playlist/{playlistId}",
                "spotify_playlist/{playlistId}",
                "spotify_album/{albumId}",
                "auto_playlist/{playlist}?tab={tab}",
                "spotify_liked_songs",
                "youtube_browse/{browseId}?params={params}",
                "search/{encodedQuery}",
                "history",
            )
        routes.forEach { route -> assertTrue("$route", showsNavigationBar(route, tabs)) }
    }

    @Test
    fun navigationBar_leavesSettingsAccountAndLogin() {
        listOf("settings", "settings/appearance", "account", "login?url={url}", "news").forEach { route ->
            assertFalse(route, showsNavigationBar(route, tabs))
        }
    }
}
