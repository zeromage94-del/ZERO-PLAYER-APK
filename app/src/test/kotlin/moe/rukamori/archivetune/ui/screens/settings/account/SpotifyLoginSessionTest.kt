/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1-16: YouTube and Spotify share one CookieManager, so opening the Spotify login signed the user out of YouTube. */
class SpotifyLoginSessionTest {
    @After
    fun tearDown() = unmockkAll()

    @Test
    fun startingTheSpotifyLoginOnlyExpiresSpotifyCookies() {
        val changed = mutableListOf<Pair<String, String>>()
        val cookies =
            mockk<CookieManager>(relaxed = true) {
                every { getCookie(any()) } answers {
                    if (firstArg<String>().endsWith("spotify.com")) "sp_dc=old; __Host-device_id=1" else "SAPISID=youtube"
                }
                every { setCookie(any(), any<String>()) } answers { changed += firstArg<String>() to secondArg<String>() }
            }
        mockkStatic(CookieManager::class, WebStorage::class, WebViewDatabase::class)
        every { CookieManager.getInstance() } returns cookies
        every { WebStorage.getInstance() } returns mockk(relaxed = true)
        every { WebViewDatabase.getInstance(any()) } returns mockk(relaxed = true)
        var ready = 0

        resetSpotifyLoginSession(mockk(relaxed = true), mockk<WebView>(relaxed = true)) { ready++ }

        assertEquals(1, ready)
        verify(exactly = 0) { cookies.removeAllCookies(any()) }
        verify(exactly = 0) { cookies.removeSessionCookies(any()) }
        assertTrue(changed.isNotEmpty())
        assertTrue(changed.all { (origin, cookie) -> origin.endsWith("spotify.com") && "Max-Age=0" in cookie && "Secure" in cookie })
        assertTrue(changed.any { (_, cookie) -> cookie.startsWith("sp_dc=;") })
    }
}
