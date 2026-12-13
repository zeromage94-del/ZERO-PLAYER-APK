/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.navigation

import android.net.Uri
import androidx.navigation.NavController

/**
 * Opens [route] unless that same screen is already showing.
 *
 * `launchSingleTop` must not be used for screens with an id in the route. From one playlist to
 * another it keeps the screen and only swaps the arguments: the shared-element layer of the screen
 * changes its key while on display, ends up drawing itself, and Android kills the app with a stack
 * overflow in the RenderThread.
 */
internal fun NavController.openRoute(route: String) {
    val entry = currentBackStackEntry
    val showing =
        entry?.destination?.route?.let { pattern ->
            filledRoute(pattern) { name -> entry.arguments?.getString(name) }
        }
    if (showing != null && showing == Uri.decode(route)) return
    navigate(route)
}

private val ROUTE_ARGUMENT = Regex("""\{([^}]+)\}""")

/** The route a pattern such as `album/{albumId}` stands for, or null if an argument is missing. */
internal fun filledRoute(
    pattern: String,
    argument: (String) -> String?,
): String? {
    var missing = false
    val filled =
        ROUTE_ARGUMENT.replace(pattern) { match ->
            argument(match.groupValues[1]) ?: "".also { missing = true }
        }
    return filled.takeUnless { missing }
}
