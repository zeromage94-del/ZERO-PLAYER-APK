package moe.rukamori.archivetune.storage

import moe.rukamori.archivetune.constants.InnerTubeCookieKey
import moe.rukamori.archivetune.constants.OpenRouterApiKeyEncryptedKey
import moe.rukamori.archivetune.constants.PoTokenGvsKey
import moe.rukamori.archivetune.constants.PoTokenKey
import moe.rukamori.archivetune.constants.PoTokenPlayerKey
import moe.rukamori.archivetune.constants.ProxyPasswordKey
import moe.rukamori.archivetune.constants.QobuzAppSecretKey
import moe.rukamori.archivetune.constants.QobuzUserAuthTokenKey
import moe.rukamori.archivetune.constants.SavedAccountsKey
import moe.rukamori.archivetune.constants.SpotifyAccessTokenKey
import moe.rukamori.archivetune.constants.SpotifySpDcKey
import moe.rukamori.archivetune.constants.SpotifySpKeyKey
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
                ProxyPasswordKey,
            ).map { it.name }

        assertEquals(emptyList<String>(), credentials - BackupRestoreViewModel.ACCOUNT_PREF_KEYS)
    }
}
