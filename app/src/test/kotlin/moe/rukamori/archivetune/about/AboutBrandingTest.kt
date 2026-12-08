package moe.rukamori.archivetune.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutBrandingTest {
    @Test
    fun leadDeveloperIsZeromageAndGithubPointsToZeroPlayerRepo() {
        val model =
            buildAboutUiModel(
                contributorsState = AboutContributorsUiState.Empty,
                dependencyLicensesState = AboutDependencyLicensesUiState.Loading,
                translationContributorsState = AboutTranslationContributorsUiState.Loading,
                isOverflowMenuExpanded = false,
                activeDialog = AboutDialog.NONE,
            )

        assertEquals("Zeromage", model.leadDeveloper.name)
        assertEquals("https://github.com/zeromage94-del", model.leadDeveloper.profileUrl)
        val links = (0 until model.primaryLinks.size).map { model.primaryLinks[it] }
        assertTrue(
            links.any { it.url == "https://github.com/zeromage94-del/ZERO-PLAYER-APK" },
        )
        assertFalse(
            links.any { it.url.contains("MuwMx", ignoreCase = true) || it.url.contains("yumaplayer", ignoreCase = true) },
        )
    }
}
