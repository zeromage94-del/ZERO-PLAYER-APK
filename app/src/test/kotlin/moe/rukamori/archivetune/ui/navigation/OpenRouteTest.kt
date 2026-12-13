/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenRouteTest {
    private val pattern = "spotify_playlist/{playlistId}"

    @Test
    fun `the same playlist is recognised as already open`() {
        assertEquals("spotify_playlist/abc", filledRoute(pattern) { "abc" })
    }

    @Test
    fun `another playlist is not taken for the open one`() {
        assertNotEquals("spotify_playlist/xyz", filledRoute(pattern) { "abc" })
    }

    @Test
    fun `a screen without arguments is its own route`() {
        assertEquals("home", filledRoute("home") { null })
    }

    @Test
    fun `a missing argument never matches`() {
        assertNull(filledRoute("auto_playlist/{playlist}?tab={tab}") { if (it == "playlist") "downloaded" else null })
    }
}
