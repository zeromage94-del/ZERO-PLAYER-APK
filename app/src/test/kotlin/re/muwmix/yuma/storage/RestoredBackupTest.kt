package re.muwmix.yuma.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.constants.CommunityCustomServerApiKeyKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey

class RestoredBackupTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val qobuzToken = stringPreferencesKey("flac_kv_login_token")
    private val theme = stringPreferencesKey("customThemeColor")

    @Test
    fun `every credential kept by the lossless module counts as account`() {
        listOf("pasted_token", "pinned_token", "login_token", "login_app_id", "login_app_secret", "login_email").forEach {
            assertTrue(it, isAccountPreference("flac_kv_$it"))
        }
        assertTrue(isAccountPreference(MonochromeSessionTokenKey.name))
        assertTrue(isAccountPreference(CommunityCustomServerApiKeyKey.name))
        assertFalse(isAccountPreference(theme.name))
    }

    @Test
    fun `a backup without the account carries no account preference`() {
        val withoutAccount = setOf(BackupCategory.LIBRARY, BackupCategory.SETTINGS)
        assertFalse(belongsToBackup(qobuzToken.name, withoutAccount))
        assertTrue(belongsToBackup(theme.name, withoutAccount))
    }

    @Test
    fun `restoring only the account brings the login and leaves the settings alone`() {
        val prefs = mutablePreferencesOf(theme to "current")
        prefs.restoreFrom(mapOf<Preferences.Key<*>, Any>(Pair(qobuzToken, "token"), Pair(theme, "backup")), setOf(BackupCategory.ACCOUNT))
        assertEquals("token", prefs[qobuzToken])
        assertEquals("current", prefs[theme])
    }

    @Test
    fun `restoring only the settings keeps the current login`() {
        val prefs = mutablePreferencesOf(qobuzToken to "mine")
        prefs.restoreFrom(mapOf<Preferences.Key<*>, Any>(Pair(qobuzToken, "from backup"), Pair(theme, "backup")), setOf(BackupCategory.SETTINGS))
        assertEquals("mine", prefs[qobuzToken])
        assertEquals("backup", prefs[theme])
    }

    @Test
    fun `preferences file of an old backup is read without touching the one in use`() =
        runBlocking {
            val file = folder.root.resolve("settings.preferences_pb")
            val job = Job()
            PreferenceDataStoreFactory
                .create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
                .edit { it[theme] = "old backup" }
            job.cancelAndJoin()
            assertEquals("old backup", readPreferencesFile(file)[theme])
        }
}
