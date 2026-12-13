package moe.rukamori.archivetune.utils

import moe.rukamori.archivetune.ui.screens.settings.UpdateContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals(
            "https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases",
            UpdateContract.GITHUB_RELEASES_URL,
        )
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
}
