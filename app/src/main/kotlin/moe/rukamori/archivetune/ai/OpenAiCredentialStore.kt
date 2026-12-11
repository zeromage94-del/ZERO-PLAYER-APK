/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.rukamori.archivetune.constants.AiSelectedModelKey
import moe.rukamori.archivetune.constants.OpenAiApiKeyEncryptedKey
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
        const val KeyAlias = "zero_openai_key"
        private const val AndroidKeyStore = "AndroidKeyStore"
        private const val Transformation = "AES/GCM/NoPadding"
        private const val IvSize = 12
        private const val TagBits = 128
    }
}

/**
 * Guarda a chave da API OpenAI cifrada (Keystore AES-GCM) no DataStore.
 * Migra a chave legada em texto plano (`ai_api_key`) e apaga as chaves de provedores antigos.
 */
@Singleton
class OpenAiCredentialStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        internal var cipher: SecretCipher = KeystoreSecretCipher()

        suspend fun apiKey(): String? {
            migrateLegacy()
            val blob = context.dataStore.data.first()[OpenAiApiKeyEncryptedKey]
            if (blob.isNullOrBlank()) return null
            return runCatching {
                String(cipher.decrypt(Base64.decode(blob, Base64.NO_WRAP)), Charsets.UTF_8)
            }.onFailure {
                // Chave do Keystore perdida (ex.: backup restaurado em outro aparelho): descarta o blob.
                Timber.w("OpenAI credential could not be decrypted; clearing it")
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
            context.dataStore.edit { prefs -> prefs[OpenAiApiKeyEncryptedKey] = blob }
        }

        suspend fun clear() {
            context.dataStore.edit { prefs -> prefs.remove(OpenAiApiKeyEncryptedKey) }
        }

        suspend fun migrateLegacy() {
            if (migrated) return
            migrationLock.withLock {
                if (migrated) return
                val prefs = context.dataStore.data.first()
                val legacyKey = prefs[LegacyApiKeyKey]?.trim().orEmpty()
                val legacyProvider = prefs[LegacyProviderKey]
                val hasLegacyData =
                    prefs.contains(LegacyApiKeyKey) ||
                        prefs.contains(LegacyProviderKey) ||
                        prefs.contains(LegacyCustomEndpointKey) ||
                        prefs.contains(LegacyCustomModelKey)
                if (hasLegacyData) {
                    val wasOpenAi =
                        legacyProvider == LegacyOpenAiProvider ||
                            (legacyProvider == null && legacyKey.startsWith("sk-"))
                    if (wasOpenAi && legacyKey.isNotEmpty() && prefs[OpenAiApiKeyEncryptedKey].isNullOrBlank()) {
                        runCatching { save(legacyKey) }
                            .onFailure { Timber.w("Legacy OpenAI key migration failed") }
                    }
                    context.dataStore.edit { edit ->
                        edit.remove(LegacyApiKeyKey)
                        edit.remove(LegacyProviderKey)
                        edit.remove(LegacyCustomEndpointKey)
                        edit.remove(LegacyCustomModelKey)
                        if (!wasOpenAi) edit.remove(AiSelectedModelKey)
                    }
                }
                migrated = true
            }
        }

        private companion object {
            val LegacyApiKeyKey = stringPreferencesKey("ai_api_key")
            val LegacyProviderKey = stringPreferencesKey("ai_provider")
            val LegacyCustomEndpointKey = stringPreferencesKey("ai_custom_endpoint")
            val LegacyCustomModelKey = stringPreferencesKey("ai_custom_model")
            const val LegacyOpenAiProvider = "CHATGPT"

            val migrationLock = Mutex()

            @Volatile
            var migrated = false
        }
    }

/** Lê a configuração OpenAI atual (chave decifrada + modelo selecionado). */
suspend fun Context.readOpenAiConfig(): AiServiceConfig {
    val store = OpenAiCredentialStore(applicationContext)
    return AiServiceConfig(
        apiKey = store.apiKey().orEmpty(),
        model = dataStore.data.first()[AiSelectedModelKey].orEmpty(),
    )
}
