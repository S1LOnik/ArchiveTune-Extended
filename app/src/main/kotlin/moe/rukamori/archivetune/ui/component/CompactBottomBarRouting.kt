package moe.rukamori.archivetune.ui.component

import androidx.navigation.NavController
import moe.rukamori.archivetune.ui.screens.Screens

internal enum class CompactCircleNavigationAction {
    POP_TO_EXISTING_DESTINATION,
    NAVIGATE_FRESH_TOP_LEVEL,
}

private val COMPACT_IN_PAGE_SEARCH_ROUTES =
    setOf(
        "history",
        "local_songs",
        "library_spotify_playlists",
        "settings",
    )

private val COMPACT_SEARCH_HIDDEN_ROUTES =
    setOf(
        "settings/about",
        "settings/misc",
        "settings/update",
    )

/**
 * Shows the Library shortcut on Home so the left compact circle always toggles between Home and Library.
 */
internal fun compactLeftCircleIsLibrary(route: String?): Boolean = route == Screens.Home.route

internal fun compactLeftCircleTarget(route: String?): Screens =
    if (compactLeftCircleIsLibrary(route)) Screens.Library else Screens.Home

internal fun compactRouteHasInPageSearch(route: String?): Boolean = route in COMPACT_IN_PAGE_SEARCH_ROUTES

internal fun compactSearchCircleHidden(route: String?): Boolean = route in COMPACT_SEARCH_HIDDEN_ROUTES

internal fun compactSearchCircleVisible(route: String?): Boolean =
    route?.startsWith("artist/") != true && !compactSearchCircleHidden(route)

internal fun resolveCompactCircleNavigation(poppedExistingDestination: Boolean): CompactCircleNavigationAction =
    if (poppedExistingDestination) {
        CompactCircleNavigationAction.POP_TO_EXISTING_DESTINATION
    } else {
        CompactCircleNavigationAction.NAVIGATE_FRESH_TOP_LEVEL
    }

/**
 * Navigates cleanly from compact circle shortcuts without restoring stale child stacks as a no-op.
 */
internal fun NavController.navigateFromCompactCircle(targetRoute: String) {
    val action = resolveCompactCircleNavigation(popBackStack(targetRoute, inclusive = false))
    if (action == CompactCircleNavigationAction.NAVIGATE_FRESH_TOP_LEVEL) {
        navigate(targetRoute) {
            popUpTo(graph.startDestinationId) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = false
        }
    }
}
