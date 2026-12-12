/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.rukamori.archivetune.constants.AiApiValidationStatusKey
import moe.rukamori.archivetune.constants.AiSelectedModelKey
import moe.rukamori.archivetune.constants.OpenRouterApiKeyEncryptedKey
import moe.rukamori.archivetune.utils.dataStore
import timber.log.Timber
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Cifra/decifra segredos curtos. Separada do store para permitir teste com cifra falsa. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray

    fun decrypt(blob: ByteArray): ByteArray
}

/** AES-256-GCM com chave não exportável no Android Keystore. Blob = IV (12 bytes) + ciphertext. */
class KeystoreSecretCipher(
    private val alias: String = KeyAlias,
) : SecretCipher {
    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain)
        return iv + cipherText
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        require(blob.size > IvSize) { "Encrypted blob too short" }
        val iv = blob.copyOfRange(0, IvSize)
        val cipherText = blob.copyOfRange(IvSize, blob.size)
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TagBits, iv))
        return cipher.doFinal(cipherText)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(AndroidKeyStore).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, AndroidKeyStore)
        generator.init(
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        fun deleteKey(alias: String) {
            KeyStore.getInstance(AndroidKeyStore).apply { load(null) }.deleteEntry(alias)
        }

        const val KeyAlias = "zero_openrouter_key"
        private const val AndroidKeyStore = "AndroidKeyStore"
        private const val Transformation = "AES/GCM/NoPadding"
        private const val IvSize = 12
        private const val TagBits = 128
    }
}

/**
 * Guarda a chave da API OpenRouter cifrada (Keystore AES-GCM) no DataStore.
 * Apaga as credenciais de provedores antigos; só uma chave `sk-or-*` legada é reaproveitada, para que
 * uma chave de outro serviço nunca seja enviada ao OpenRouter.
 */
@Singleton
class OpenRouterCredentialStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        internal var cipher: SecretCipher = KeystoreSecretCipher()

        suspend fun apiKey(): String? {
            migrateLegacy()
            val blob = context.dataStore.data.first()[OpenRouterApiKeyEncryptedKey]
            if (blob.isNullOrBlank()) return null
            return runCatching {
                String(cipher.decrypt(Base64.decode(blob, Base64.NO_WRAP)), Charsets.UTF_8)
            }.onFailure {
                // Chave do Keystore perdida (ex.: backup restaurado em outro aparelho): descarta o blob.
                Timber.w("OpenRouter credential could not be decrypted; clearing it")
                clear()
            }.getOrNull()?.takeIf { it.isNotBlank() }
        }

        suspend fun save(apiKey: String) {
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) {
                clear()
                return
            }
            val blob = Base64.encodeToString(cipher.encrypt(trimmed.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
            context.dataStore.edit { prefs -> prefs[OpenRouterApiKeyEncryptedKey] = blob }
        }

        suspend fun clear() {
            context.dataStore.edit { prefs -> prefs.remove(OpenRouterApiKeyEncryptedKey) }
        }

        suspend fun migrateLegacy() {
            if (migrated) return
            migrationLock.withLock {
                if (migrated) return
                val prefs = context.dataStore.data.first()
                if (LegacyAiCredentials.isPresentIn(prefs)) {
                    val legacyCipher = KeystoreSecretCipher(LegacyKeyAlias)
                    val reusable =
                        LegacyAiCredentials.reusableKey(prefs) { blob ->
                            String(legacyCipher.decrypt(Base64.decode(blob, Base64.NO_WRAP)), Charsets.UTF_8)
                        }
                    if (reusable != null && prefs[OpenRouterApiKeyEncryptedKey].isNullOrBlank()) {
                        runCatching { save(reusable) }
                            .onFailure { Timber.w("Legacy AI key migration failed") }
                    }
                    context.dataStore.edit(LegacyAiCredentials::purge)
                }
                runCatching { KeystoreSecretCipher.deleteKey(LegacyKeyAlias) }
                migrated = true
            }
        }

        private companion object {
            const val LegacyKeyAlias = "zero_openai_key"

            val migrationLock = Mutex()

            @Volatile
            var migrated = false
        }
    }

/** Regras de limpeza das preferências de IA gravadas por versões com outros provedores. */
internal object LegacyAiCredentials {
    val EncryptedOpenAiKey = stringPreferencesKey("openai_api_key_enc")
    val PlainApiKey = stringPreferencesKey("ai_api_key")
    private const val OpenRouterKeyPrefix = "sk-or-"
    private val legacyKeys =
        listOf(
            EncryptedOpenAiKey,
            PlainApiKey,
            stringPreferencesKey("ai_provider"),
            stringPreferencesKey("ai_custom_endpoint"),
            stringPreferencesKey("ai_custom_model"),
        )

    fun isPresentIn(prefs: Preferences): Boolean = legacyKeys.any { it in prefs }

    /** Chave legada que já era do OpenRouter, ou null. */
    fun reusableKey(
        prefs: Preferences,
        decrypt: (String) -> String,
    ): String? =
        sequenceOf(
            prefs[PlainApiKey],
            prefs[EncryptedOpenAiKey]?.takeIf { it.isNotBlank() }?.let { runCatching { decrypt(it) }.getOrNull() },
        ).mapNotNull { it?.trim() }
            .firstOrNull { it.startsWith(OpenRouterKeyPrefix) }

    fun purge(prefs: MutablePreferences) {
        legacyKeys.forEach { prefs.remove(it) }
        // O status dizia respeito à chave antiga.
        prefs.remove(AiApiValidationStatusKey)
        val model = prefs[AiSelectedModelKey]
        if (model != null && !AiTextService.isOpenRouterModelId(model)) prefs.remove(AiSelectedModelKey)
    }
}

/** Lê a configuração OpenRouter atual (chave decifrada + modelo selecionado). */
suspend fun Context.readOpenRouterConfig(): AiServiceConfig {
    val store = OpenRouterCredentialStore(applicationContext)
    return AiServiceConfig(
        apiKey = store.apiKey().orEmpty(),
        model = dataStore.data.first()[AiSelectedModelKey].orEmpty(),
    )
}
