/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.lyrics.language

import android.content.Context
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.ai.AiLyricsTranslator
import moe.rukamori.archivetune.ai.readOpenRouterConfig
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.AiApiValidationStatusKey
import moe.rukamori.archivetune.constants.ShowLyricsTranslationKey
import moe.rukamori.archivetune.utils.dataStore
import javax.inject.Inject
import javax.inject.Singleton

interface LyricsTranslationUseCase {
    suspend fun translateAi(lyrics: String, targetLanguage: String): String
    suspend fun onAiTranslationFailed()
    suspend fun translateStandard(lyrics: String, targetLanguage: String, trackId: String? = null): String
    suspend fun enableShowTranslation() {}
}

@Singleton
class LyricsTranslationUseCaseImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : LyricsTranslationUseCase {
    private val aiDiskCache by lazy { AiLyricsDiskCache(context.cacheDir) }

    override suspend fun translateAi(lyrics: String, targetLanguage: String): String = withContext(Dispatchers.IO) {
        // Sem idioma escolhido, traduz para o idioma do aparelho (não para o inglês).
        val resolvedTarget = targetLanguage.ifBlank {
            context.resources.configuration.locales[0]?.getDisplayLanguage(java.util.Locale.ENGLISH).orEmpty().ifBlank { "ENGLISH" }
        }
        aiDiskCache.get(lyrics, resolvedTarget)?.let { cached ->
            return@withContext cached
        }
        val config = context.readOpenRouterConfig()
        val translatedLyrics = AiLyricsTranslator().translate(
            config = config,
            lyrics = lyrics,
            targetLanguage = resolvedTarget,
        )
        aiDiskCache.put(lyrics, resolvedTarget, translatedLyrics)
        context.dataStore.edit { settings ->
            settings[AiApiValidationStatusKey] = AiApiValidationStatus.SUCCESS.name
        }
        translatedLyrics
    }

    override suspend fun onAiTranslationFailed(): Unit = withContext(Dispatchers.IO) {
        context.dataStore.edit { settings ->
            settings[AiApiValidationStatusKey] = AiApiValidationStatus.FAILED.name
        }
    }

    override suspend fun enableShowTranslation(): Unit = withContext(Dispatchers.IO) {
        context.dataStore.edit { settings ->
            settings[ShowLyricsTranslationKey] = true
        }
    }

    override suspend fun translateStandard(
        lyrics: String,
        targetLanguage: String,
        trackId: String?,
    ): String = withContext(Dispatchers.IO) {
        val resolvedTarget = targetLanguage.ifBlank {
            context.resources.configuration.locales[0]?.toLanguageTag().orEmpty().ifBlank { "en" }
        }
        // SHA-256 do texto: hashCode() de 32 bits colide e serviria a tradução de outra letra.
        val lyricsDigest = sha256Hex(lyrics)
        val cacheKey = if (!trackId.isNullOrBlank()) {
            "${trackId}_$lyricsDigest"
        } else {
            lyricsDigest
        }
        LyricsTranslator.translate(
            lyrics = lyrics,
            targetLanguage = resolvedTarget,
            cacheDir = context.cacheDir,
            cacheKey = cacheKey,
        )
    }
}

private fun sha256Hex(text: String): String =
    java.security.MessageDigest
        .getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
