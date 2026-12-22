package re.muwmix.yuma.storage

import re.muwmix.yuma.constants.InnerTubeCookieKey
import re.muwmix.yuma.constants.GeminiApiKeyEncryptedKey
import re.muwmix.yuma.constants.OpenRouterApiKeyEncryptedKey
import re.muwmix.yuma.constants.PoTokenGvsKey
import re.muwmix.yuma.constants.PoTokenKey
import re.muwmix.yuma.constants.PoTokenPlayerKey
import re.muwmix.yuma.constants.ProxyPasswordKey
import re.muwmix.yuma.constants.QobuzAppSecretKey
import re.muwmix.yuma.constants.QobuzUserAuthTokenKey
import re.muwmix.yuma.constants.SavedAccountsKey
import re.muwmix.yuma.constants.SpotifyAccessTokenKey
import re.muwmix.yuma.constants.SpotifySpDcKey
import re.muwmix.yuma.constants.SpotifySpKeyKey
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupAccountKeysTest {
    /** A backup saved without the account details must be safe to share. */
    @Test
    fun everyCredentialStaysOutOfABackupWithoutAccount() {
        val credentials =
            listOf(
                InnerTubeCookieKey,
                SavedAccountsKey,
                PoTokenKey,
                PoTokenGvsKey,
                PoTokenPlayerKey,
                SpotifySpDcKey,
                SpotifySpKeyKey,
                SpotifyAccessTokenKey,
                QobuzAppSecretKey,
                QobuzUserAuthTokenKey,
                OpenRouterApiKeyEncryptedKey,
                GeminiApiKeyEncryptedKey,
                ProxyPasswordKey,
            ).map { it.name }

        assertEquals(emptyList<String>(), credentials - BackupRestoreViewModel.ACCOUNT_PREF_KEYS)
    }
}
