package re.muwmix.yuma.utils

import re.muwmix.yuma.storage.BackupRestoreViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class AppSecurityPoliciesTest {
    @Test
    fun `trusted google and youtube auth urls accept only https official origins`() {
        assertTrue(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("https://accounts.google.com/ServiceLogin"))
        assertTrue(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("https://music.youtube.com/"))
        assertTrue(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("https://www.youtube.com/account"))

        assertFalse(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("http://music.youtube.com/"))
        assertFalse(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("https://evil.example/accounts.google.com"))
        assertFalse(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("https://youtube.com.evil.example/"))
        assertFalse(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("https://user:pass@accounts.google.com/"))
        assertFalse(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("javascript:alert(1)"))
        assertFalse(AppSecurityPolicies.isTrustedGoogleYouTubeAuthUrl("file:///data/data/com.zeromage.zeroplayer/files"))
    }

    @Test
    fun `youtube js bridge origin gate accepts only https youtube hosts`() {
        assertTrue(AppSecurityPolicies.isTrustedYouTubeOrigin("https://music.youtube.com/watch?v=abc"))
        assertTrue(AppSecurityPolicies.isTrustedYouTubeOrigin("https://youtube.com/account"))
        assertTrue(AppSecurityPolicies.isTrustedYouTubeOrigin("https://www.youtube.com/"))

        assertFalse(AppSecurityPolicies.isTrustedYouTubeOrigin("https://accounts.google.com/ServiceLogin"))
        assertFalse(AppSecurityPolicies.isTrustedYouTubeOrigin("http://music.youtube.com/"))
        assertFalse(AppSecurityPolicies.isTrustedYouTubeOrigin("https://notyoutube.com/"))
        assertFalse(AppSecurityPolicies.isTrustedYouTubeOrigin(null))
    }

    @Test
    fun `sanitizeLoginStartUrl falls back on untrusted url`() {
        val defaultUrl = "https://accounts.google.com/ServiceLogin"
        assertEquals(
            "https://music.youtube.com/",
            AppSecurityPolicies.sanitizeGoogleLoginStartUrl("https://music.youtube.com/", defaultUrl),
        )
        assertEquals(
            defaultUrl,
            AppSecurityPolicies.sanitizeGoogleLoginStartUrl("https://phishing.example/login", defaultUrl),
        )
        assertEquals(
            defaultUrl,
            AppSecurityPolicies.sanitizeGoogleLoginStartUrl("file:///etc/hosts", defaultUrl),
        )
    }

    @Test
    fun `external navigate_to allowlist permits legitimate routes and blocks attacks`() {
        assertTrue(AppSecurityPolicies.isAllowedExternalNavigateToRoute("settings/update"))
        assertTrue(AppSecurityPolicies.isAllowedExternalNavigateToRoute("auto_playlist/downloaded"))
        assertTrue(AppSecurityPolicies.isAllowedExternalNavigateToRoute("auto_playlist/downloaded?tab=progress"))
        assertTrue(AppSecurityPolicies.isAllowedExternalNavigateToRoute("login"))
        assertTrue(
            AppSecurityPolicies.isAllowedExternalNavigateToRoute(
                "login?url=https%3A%2F%2Faccounts.google.com%2FServiceLogin",
            ),
        )
        assertTrue(AppSecurityPolicies.isAllowedExternalNavigateToRoute("spotify_playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertTrue(AppSecurityPolicies.isAllowedExternalNavigateToRoute("spotify_album/4aawyAB9vmqN3uQ7FjRGTy"))

        // Blocked: forced update autostart, untrusted login URL, arbitrary routes, path traversal
        assertFalse(AppSecurityPolicies.isAllowedExternalNavigateToRoute("settings/update?autostart=1"))
        assertFalse(AppSecurityPolicies.isAllowedExternalNavigateToRoute("settings/update?download=true"))
        assertFalse(
            AppSecurityPolicies.isAllowedExternalNavigateToRoute(
                "login?url=https%3A%2F%2Fevil.example%2Fphish",
            ),
        )
        assertFalse(AppSecurityPolicies.isAllowedExternalNavigateToRoute("login?url=file%3A%2F%2F%2Fetc%2Fhosts"))
        assertFalse(AppSecurityPolicies.isAllowedExternalNavigateToRoute("spotify_album/../settings/update"))
        assertFalse(AppSecurityPolicies.isAllowedExternalNavigateToRoute("settings/backup"))
        assertFalse(AppSecurityPolicies.isAllowedExternalNavigateToRoute(""))
    }

    @Test
    fun `github update url validator accepts only official repo and github release cdn`() {
        val repo = Updater.GITHUB_REPO
        assertTrue(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "https://github.com/$repo/releases/download/v2.0.18/app-gms-mobile-arm64-release.apk",
                repo,
            ),
        )
        assertTrue(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "https://objects.githubusercontent.com/github-production-release-asset-2e65be/asset.apk",
                repo,
            ),
        )
        assertTrue(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "https://release-assets.githubusercontent.com/asset.apk",
                repo,
            ),
        )

        assertFalse(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "http://github.com/$repo/releases/download/v2.0.18/app.apk",
                repo,
            ),
        )
        assertFalse(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "https://github.com/attacker/fake-repo/releases/download/v9.9.9/evil.apk",
                repo,
            ),
        )
        assertFalse(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "https://evil.example/app.apk",
                repo,
            ),
        )
        assertFalse(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "https://github.com/$repo/releases/../../../attacker/evil/releases/download/v1/app.apk",
                repo,
            ),
        )
        assertFalse(
            AppSecurityPolicies.isTrustedGitHubUpdateUrl(
                "https://github.com/$repo/releases/%2e%2e/%2e%2e/attacker/evil.apk",
                repo,
            ),
        )
    }

    @Test
    fun `lan sync host validator permits private lan and rejects internet or metadata`() {
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("192.168.0.15"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("10.0.0.42"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("172.16.10.2"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("172.31.255.1"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("100.64.1.2"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("127.0.0.1"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("localhost"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("desktop-zero.local"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("::1"))
        assertTrue(AppSecurityPolicies.isAllowedLanSyncHost("fd12:3456::1"))

        assertFalse(AppSecurityPolicies.isAllowedLanSyncHost("8.8.8.8"))
        assertFalse(AppSecurityPolicies.isAllowedLanSyncHost("169.254.169.254"))
        assertFalse(AppSecurityPolicies.isAllowedLanSyncHost("172.32.0.1"))
        assertFalse(AppSecurityPolicies.isAllowedLanSyncHost("0.0.0.0"))
        assertFalse(AppSecurityPolicies.isAllowedLanSyncHost("attacker.example"))
        assertFalse(AppSecurityPolicies.isAllowedLanSyncHost("fe80::1"))
        assertFalse(AppSecurityPolicies.isAllowedLanSyncHost(""))
    }

    @Test(expected = IOException::class)
    fun `backup copyBounded rejects stream exceeding limit`() {
        val oversized = ByteArray(1024) { 0x41 }
        BackupRestoreViewModel.copyBounded(
            input = ByteArrayInputStream(oversized),
            output = ByteArrayOutputStream(),
            maxBytes = 512L,
        )
    }
}
