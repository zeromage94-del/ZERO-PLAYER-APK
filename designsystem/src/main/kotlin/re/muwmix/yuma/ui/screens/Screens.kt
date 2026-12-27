/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import re.muwmix.yuma.designsystem.R

@Immutable
sealed class Screens(
    @StringRes val titleId: Int,
    @DrawableRes val iconIdInactive: Int,
    @DrawableRes val iconIdActive: Int,
    val route: String,
) {
    object Home : Screens(
        titleId = R.string.home,
        iconIdInactive = R.drawable.ic_home_outline,
        iconIdActive = R.drawable.ic_home,
        route = "home",
    )

    object Search : Screens(
        titleId = R.string.search,
        iconIdInactive = R.drawable.ic_search,
        iconIdActive = R.drawable.ic_search_active,
        route = "search",
    )

    object Library : Screens(
        titleId = R.string.filter_library,
        iconIdInactive = R.drawable.ic_library_outline,
        iconIdActive = R.drawable.ic_library,
        route = "library",
    )

    object Downloads : Screens(
        titleId = R.string.downloads,
        iconIdInactive = R.drawable.ic_downloads_outline,
        iconIdActive = R.drawable.ic_downloads,
        route = "downloads",
    )

    object MoodAndGenres : Screens(
        titleId = R.string.mood_and_genres,
        iconIdInactive = R.drawable.style,
        iconIdActive = R.drawable.style,
        route = "mood_and_genres",
    )

    companion object {
        // `lazy`: se a primeira tela usada for uma destas, a lista pronta na carga da classe guardaria nulo no lugar dela.
        val MainScreens: List<Screens> by lazy { listOf(Home, Search, Library, Downloads) }
        val TvMainScreens: List<Screens> by lazy { listOf(Home, Search, Library, Downloads) }
    }
}
