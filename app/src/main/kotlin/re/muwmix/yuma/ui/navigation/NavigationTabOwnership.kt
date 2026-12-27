package re.muwmix.yuma.ui.navigation

import re.muwmix.yuma.ui.screens.Screens
import re.muwmix.yuma.ui.screens.search.OnlineSearchResultRoutePrefix

/** A aba acesa: a da rota ou, nas páginas abertas a partir de uma aba, a última aba visitada. */
internal fun selectedTab(
    route: String?,
    lastTabRoute: String,
    tabs: List<Screens>,
): Screens =
    tabs.firstOrNull { it.route == route }
        ?: tabs.firstOrNull { it.route == lastTabRoute }
        ?: tabs.first()

private val BrowseRoutes =
    setOf(
        "local_songs",
        "history",
        "charts_screen",
        "new_release",
        Screens.MoodAndGenres.route,
    )

private val BrowsePrefixes = listOf("browse/", "youtube_browse/", OnlineSearchResultRoutePrefix)

/** As abas e as páginas de música (álbum, playlist, artista, listas). Configurações, conta e login ficam sem barra. */
internal fun showsNavigationBar(
    route: String?,
    tabs: List<Screens>,
): Boolean =
    route == null ||
        tabs.any { it.route == route } ||
        isArtworkDetailRoute(route) ||
        route in BrowseRoutes ||
        BrowsePrefixes.any(route::startsWith)
