package moe.rukamori.archivetune.ai

import androidx.datastore.preferences.core.mutablePreferencesOf
import moe.rukamori.archivetune.constants.AiApiValidationStatusKey
import moe.rukamori.archivetune.constants.AiSelectedModelKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyAiCredentialsTest {
    @Test
    fun openAiKeyIsNeverReusedAndEverythingLegacyIsPurged() {
        val prefs =
            mutablePreferencesOf(
                LegacyAiCredentials.EncryptedOpenAiKey to "blob",
                LegacyAiCredentials.PlainApiKey to "sk-proj-123",
                AiSelectedModelKey to "gpt-4o",
                AiApiValidationStatusKey to "SUCCESS",
            )
        assertTrue(LegacyAiCredentials.isPresentIn(prefs))
        assertNull(LegacyAiCredentials.reusableKey(prefs) { "sk-openai" })

        LegacyAiCredentials.purge(prefs)
        assertTrue(prefs.asMap().isEmpty())
        assertFalse(LegacyAiCredentials.isPresentIn(prefs))
    }

    @Test
    fun openRouterKeyIsReusedFromEitherPlace() {
        val plain = mutablePreferencesOf(LegacyAiCredentials.PlainApiKey to " sk-or-v1-abc ")
        assertEquals("sk-or-v1-abc", LegacyAiCredentials.reusableKey(plain) { error("unused") })

        val encrypted = mutablePreferencesOf(LegacyAiCredentials.EncryptedOpenAiKey to "blob")
        assertEquals("sk-or-v1-xyz", LegacyAiCredentials.reusableKey(encrypted) { "sk-or-v1-xyz" })
    }

    @Test
    fun undecryptableBlobIsIgnoredAndOpenRouterModelSurvives() {
        val prefs =
            mutablePreferencesOf(
                LegacyAiCredentials.EncryptedOpenAiKey to "blob",
                AiSelectedModelKey to "meta/llama:free",
            )
        assertNull(LegacyAiCredentials.reusableKey(prefs) { error("keystore") })
        LegacyAiCredentials.purge(prefs)
        assertEquals("meta/llama:free", prefs[AiSelectedModelKey])
    }
}
