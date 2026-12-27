/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.navigation

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.screens.account.AccountScreen
import re.muwmix.yuma.ui.screens.browse.BrowseScreen
import re.muwmix.yuma.ui.screens.charts.ChartsScreen
import re.muwmix.yuma.ui.screens.downloads.DownloadLibraryScreen
import re.muwmix.yuma.ui.screens.history.HistoryScreen
import re.muwmix.yuma.ui.screens.home.HomeTab
import re.muwmix.yuma.ui.screens.library.LibraryScreen
import re.muwmix.yuma.ui.screens.library.LocalSongScreen
import re.muwmix.yuma.ui.screens.moodandgenres.MoodAndGenresScreen
import re.muwmix.yuma.ui.screens.newrelease.NewReleaseScreen
import re.muwmix.yuma.ui.screens.news.NewsScreen
import re.muwmix.yuma.ui.screens.news.ViewNewsScreen
import re.muwmix.yuma.ui.screens.search.OnlineSearchResultArgument
import re.muwmix.yuma.ui.screens.search.OnlineSearchResultRoute
import re.muwmix.yuma.ui.screens.search.SearchResultsScreen
import re.muwmix.yuma.ui.screens.search.SearchScreen
import re.muwmix.yuma.ui.state.UpdateState

@OptIn(ExperimentalMaterial3Api::class)
fun NavGraphBuilder.navigationBuilder(
    navController: NavHostController,
    scrollBehavior: TopAppBarScrollBehavior,
    updateState: UpdateState,
    disableAnimations: Boolean = false,
    homeScrollConnection: NestedScrollConnection? = null,
    searchScrollConnection: NestedScrollConnection? = null,
) {
    yumaComposable(Screens.Home.route) {
        HomeTab(navController, homeScrollConnection)
    }

    yumaComposable(Screens.Library.route) { entry ->
        LibraryScreen(navController, entry.savedStateHandle, scrollBehavior = scrollBehavior)
    }
    yumaComposable(Screens.Search.route) {
        SearchScreen(
            navController = navController,
            onSearchClick = {
                navController.currentBackStackEntry
                    ?.savedStateHandle
                    ?.set("openSearch", true)
            },
            headerScrollConnection = searchScrollConnection,
        )
    }
    yumaComposable(Screens.Downloads.route) {
        DownloadLibraryScreen(navController, isTab = true)
    }
    yumaComposable("local_songs") {
        LocalSongScreen(navController)
    }
    yumaComposable("history") {
        HistoryScreen(navController)
    }
    yumaComposable("news") {
        NewsScreen(navController)
    }
    yumaComposable(
        route = "view_news/{newsId}",
        arguments =
            listOf(
                navArgument("newsId") { type = NavType.StringType },
            ),
    ) {
        ViewNewsScreen(navController)
    }
    yumaComposable(Screens.MoodAndGenres.route) {
        MoodAndGenresScreen(navController)
    }
    yumaComposable("account") {
        AccountScreen(navController, scrollBehavior)
    }
    yumaComposable("new_release") {
        NewReleaseScreen(navController)
    }
    yumaComposable("charts_screen") {
        ChartsScreen(navController)
    }
    yumaComposable(
        route = "browse/{browseId}?params={params}",
        arguments =
            listOf(
                navArgument("browseId") {
                    type = NavType.StringType
                },
                navArgument("params") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) {
        BrowseScreen(
            navController,
            scrollBehavior,
            it.arguments?.getString("browseId"),
        )
    }
    yumaComposable(
        route = OnlineSearchResultRoute,
        arguments =
            listOf(
                navArgument(OnlineSearchResultArgument) {
                    type = NavType.StringType
                },
            ),
    ) {
        SearchResultsScreen(navController)
    }

    mediaNavigationRoutes(navController, scrollBehavior)
    settingsNavigationRoutes(navController, updateState)
}
