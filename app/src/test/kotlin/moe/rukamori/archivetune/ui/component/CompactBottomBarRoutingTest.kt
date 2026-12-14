package moe.rukamori.archivetune.ui.component

import moe.rukamori.archivetune.ui.screens.Screens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactBottomBarRoutingTest {
    @Test
    fun `home route uses library left circle and search right circle`() {
        assertTrue(compactLeftCircleIsLibrary("home"))
        assertEquals(Screens.Library, compactLeftCircleTarget("home"))
        assertTrue(compactSearchCircleVisible("home"))
    }

    @Test
    fun `liked and library child routes show symmetric home and search circles`() {
        val childRoutes =
            listOf(
                "library",
                "auto_playlist/{playlist}?tab={tab}",
                "local_playlist/{playlistId}",
                "cache_playlist/{playlist}",
                "spotify_playlist/{playlistId}",
                "online_playlist/{playlistId}",
                "top_playlist/{top}",
                "library_playlists",
                "library_spotify_playlists",
                "library_artists",
                "local_songs",
                "history",
                "settings",
            )

        childRoutes.forEach { route ->
            assertFalse("Expected Home on left circle for $route", compactLeftCircleIsLibrary(route))
            assertEquals("Expected Home target for $route", Screens.Home, compactLeftCircleTarget(route))
            assertTrue("Expected Search circle visible for $route", compactSearchCircleVisible(route))
        }
    }

    @Test
    fun `artist and excluded settings subroutes keep search circle hidden`() {
        assertFalse(compactSearchCircleVisible("artist/{artistId}"))
        assertFalse(compactSearchCircleVisible("settings/about"))
        assertFalse(compactSearchCircleVisible("settings/misc"))
        assertFalse(compactSearchCircleVisible("settings/update"))
    }

    @Test
    fun `in-page search routes match expected destinations`() {
        assertTrue(compactRouteHasInPageSearch("history"))
        assertTrue(compactRouteHasInPageSearch("local_songs"))
        assertTrue(compactRouteHasInPageSearch("library_spotify_playlists"))
        assertTrue(compactRouteHasInPageSearch("settings"))
        assertFalse(compactRouteHasInPageSearch("auto_playlist/{playlist}?tab={tab}"))
    }

    @Test
    fun `compact circle navigation pops existing stack or navigates fresh without restore`() {
        assertEquals(
            CompactCircleNavigationAction.POP_TO_EXISTING_DESTINATION,
            resolveCompactCircleNavigation(poppedExistingDestination = true),
        )
        assertEquals(
            CompactCircleNavigationAction.NAVIGATE_FRESH_TOP_LEVEL,
            resolveCompactCircleNavigation(poppedExistingDestination = false),
        )
    }
}
