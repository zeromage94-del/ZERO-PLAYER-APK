package re.muwmix.yuma.utils

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterRepoConfigTest {

    @Test
    fun updaterTargetsZeroPlayerApkRepository() {
        assertEquals("zeromage94-del/ZERO-PLAYER-APK", Updater.GITHUB_REPO)
        assertEquals(
            "https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases",
            Updater.StableReleaseBaseUrl,
        )
    }

    private fun assets(vararg names: String) =
        JSONArray(names.map { JSONObject().put("name", it).put("browser_download_url", "https://example.test/$it") })

    @Test
    fun universalInstallPrefersTheApkOfTheDevice() {
        assertEquals(listOf("arm64", "universal"), Updater.updateArchitectures("universal", listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(listOf("universal"), Updater.updateArchitectures("universal", emptyList()))
        assertEquals(listOf("armeabi", "universal"), Updater.updateArchitectures("armeabi", listOf("arm64-v8a")))
    }

    @Test
    fun updateFallsBackToTheUniversalApk() {
        val universal = "app-gms-mobile-universal-release.apk"
        val arm64 = "app-gms-mobile-arm64-release.apk"
        val order = listOf("arm64", "universal")
        assertEquals(
            "https://example.test/$arm64",
            Updater.findMatchingAssetDownloadUrl(assets("app-foss-mobile-arm64-release.apk", universal, arm64), architectures = order),
        )
        assertEquals(
            "https://example.test/$universal",
            Updater.findMatchingAssetDownloadUrl(assets(universal), architectures = order),
        )
        // O APK de x86 não pode ser confundido com o de x86_64.
        assertNull(Updater.findMatchingAssetDownloadUrl(assets("app-gms-mobile-x86_64-release.apk"), architectures = listOf("x86")))
    }

    @Test
    fun semVerComparisonDetectsNewerReleaseCleanly() {
        assertTrue(Updater.isUpdateAvailable("v1.6.0", "1.5.1"))
        assertTrue(Updater.isUpdateAvailable("1.5.2", "1.5.1"))
        assertFalse(Updater.isUpdateAvailable("1.5.1", "1.5.1"))
        assertFalse(Updater.isUpdateAvailable("1.5.0", "1.5.1"))
    }

    /** Only a published Canary release has a `canary.apk`; asking for it otherwise answers 404. */
    @Test
    fun canaryChannelOffersTheReleaseFileWhenThereIsNoCanaryRelease() {
        assertFalse(Updater.getLatestCanaryDownloadUrl().endsWith("canary.apk"))
    }

    /** GitHub's API answers 403 after 60 requests an hour from one network; its site still names the latest version. */
    @Test
    fun withoutTheApiTheSiteDecidesTheLatestVersion() {
        val cached = release("v2.0.85", notes = "old notes")

        val latest = Updater.latestWithoutApi("v2.0.88", known = listOf(cached), fallback = null)

        assertEquals("2.0.88", latest?.let(Updater::getReleaseVersionName))
        assertTrue(Updater.isUpdateAvailable("2.0.88", "2.0.87"))
    }

    @Test
    fun withoutTheApiAVersionAlreadySavedKeepsItsNotes() {
        val saved = release("v2.0.88", notes = "themes")

        assertEquals(saved, Updater.latestWithoutApi("v2.0.88", known = listOf(release("v2.0.85"), saved), fallback = null))
    }

    /** The saved list said "you are on the latest version, 2.0.85" to someone on 2.0.87, with 2.0.88 published. */
    @Test
    fun aSavedListIsNotAnAnswerWhenNothingConfirmsIt() {
        val cached = release("v2.0.85")

        assertNull(Updater.latestWithoutApi(siteTag = null, known = listOf(cached), fallback = null))
        assertEquals(cached, Updater.latestWithoutApi(siteTag = null, known = listOf(cached), fallback = cached))
    }

    @Test
    fun theTagComesFromTheAddressOfTheLatestRelease() {
        assertEquals("v2.0.88", Updater.tagFromReleaseUrl("${Updater.StableReleaseBaseUrl}/tag/v2.0.88"))
        assertNull(Updater.tagFromReleaseUrl(Updater.StableReleaseBaseUrl))
    }

    private fun release(
        tag: String,
        notes: String? = null,
    ) = ReleaseInfo(tagName = tag, name = tag, body = notes, publishedAt = "", htmlUrl = "")
}
