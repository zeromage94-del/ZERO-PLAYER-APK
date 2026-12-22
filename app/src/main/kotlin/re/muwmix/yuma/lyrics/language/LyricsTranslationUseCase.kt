/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lyrics.language

import android.content.Context
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import re.muwmix.yuma.ai.AiLyricsDocument
import re.muwmix.yuma.ai.AiLyricsDocumentParser
import re.muwmix.yuma.ai.AiLyricsTranslator
import re.muwmix.yuma.ai.readAiConfig
import re.muwmix.yuma.constants.AiApiValidationStatus
import re.muwmix.yuma.constants.AiApiValidationStatusKey
import re.muwmix.yuma.constants.ShowLyricsTranslationKey
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

interface LyricsTranslationUseCase {
    /**
     * Traduz pela IA. Enquanto ela não termina, [onPartial] recebe a letra inteira com o melhor que já
     * há: primeiro a do tradutor padrão, depois com as linhas da IA por cima.
     */
    suspend fun translateAi(
        lyrics: String,
        targetLanguage: String,
        trackId: String? = null,
        onPartial: suspend (String) -> Unit = {},
    ): String

    /** Traduz pela IA para o idioma do aparelho; null se a letra já está nele. */
    suspend fun translateAiIfForeign(lyrics: String, trackId: String): String? = null
    suspend fun onAiTranslationFailed()
    suspend fun translateStandard(lyrics: String, targetLanguage: String, trackId: String? = null): String
    suspend fun enableShowTranslation() {}
}

@Singleton
class LyricsTranslationUseCaseImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : LyricsTranslationUseCase {
    private val aiDiskCache by lazy { AiLyricsDiskCache(context.cacheDir) }

    override suspend fun translateAi(
        lyrics: String,
        targetLanguage: String,
        trackId: String?,
        onPartial: suspend (String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        // Sem idioma escolhido, traduz para o idioma do aparelho (não para o inglês).
        val resolvedTarget = targetLanguage.ifBlank { deviceLanguage() }
        aiDiskCache.get(lyrics, resolvedTarget)?.let { cached ->
            return@withContext cached
        }
        val document = AiLyricsDocumentParser.parse(lyrics)
        if (document.segments.isEmpty()) return@withContext lyrics
        val config = context.readAiConfig()
        val result = translateOverStandard(
            document = document,
            targetLanguage = resolvedTarget,
            standard = {
                LyricsTranslator.translateLines(document, resolvedTarget, context.cacheDir, standardCacheKey(lyrics, trackId))
            },
            ai = { onProgress -> AiLyricsTranslator().translate(config, document, resolvedTarget, onProgress) },
            onPartial = onPartial,
        )
        if (result.isAllFromAi) aiDiskCache.put(lyrics, resolvedTarget, result.lyrics)
        context.dataStore.edit { settings ->
            settings[AiApiValidationStatusKey] = AiApiValidationStatus.SUCCESS.name
        }
        result.lyrics
    }

    override suspend fun translateAiIfForeign(
        lyrics: String,
        trackId: String,
    ): String? = withContext(Dispatchers.IO) {
        val document = AiLyricsDocumentParser.parse(lyrics)
        if (document.segments.isEmpty()) return@withContext null
        // O tradutor padrão não gasta cota e fica em cache para a tradução abaixo.
        val standard = LyricsTranslator.translateLines(document, deviceLanguage(), context.cacheDir, standardCacheKey(lyrics, trackId))
        if (isAlreadyInTargetLanguage(document, standard)) null else translateAi(lyrics, "", trackId)
    }

    private fun deviceLanguage(): String =
        context.resources.configuration.locales[0]?.getDisplayLanguage(java.util.Locale.ENGLISH).orEmpty().ifBlank { "ENGLISH" }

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
        LyricsTranslator.translate(
            lyrics = lyrics,
            targetLanguage = resolvedTarget,
            cacheDir = context.cacheDir,
            cacheKey = standardCacheKey(lyrics, trackId),
        )
    }
}

/** O tradutor devolve quase tudo igual quando a letra já está no idioma pedido. */
internal fun isAlreadyInTargetLanguage(
    document: AiLyricsDocument,
    translated: Map<Int, String>,
): Boolean {
    fun String.letters() = lowercase().filter(Char::isLetter)
    val same = document.segments.count { it.text.letters() == translated[it.id]?.letters() }
    return same * 2 > document.segments.size
}

internal class OverlaidTranslation(
    val lyrics: String,
    val isAllFromAi: Boolean,
)

/** Espera extra pelo tradutor padrão quando a IA terminou sem traduzir todas as linhas. */
private const val StandardGraceMs = 5_000L

/**
 * Roda os dois tradutores ao mesmo tempo. O padrão aparece primeiro e as linhas da IA o substituem
 * conforme chegam; linha que a IA não traduziu fica com a do padrão. Erro do padrão é ignorado; o da
 * IA é repassado a quem chamou.
 */
internal suspend fun translateOverStandard(
    document: AiLyricsDocument,
    targetLanguage: String,
    standard: suspend () -> Map<Int, String>,
    ai: suspend (onProgress: suspend (Map<Int, String>) -> Unit) -> Map<Int, String>,
    onPartial: suspend (String) -> Unit,
): OverlaidTranslation = coroutineScope {
    val lock = Mutex()
    var standardLines = emptyMap<Int, String>()
    var aiLines = emptyMap<Int, String>()
    val standardJob = launch {
        val lines = try {
            standard()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag("LyricsTranslation").w(e, "Standard translator failed while the AI was working")
            return@launch
        }
        lock.withLock {
            standardLines = lines
            onPartial(document.rebuild(standardLines + aiLines, targetLanguage))
        }
    }
    val finalLines = ai { lines ->
        lock.withLock {
            aiLines = lines
            onPartial(document.rebuild(standardLines + aiLines, targetLanguage))
        }
    }
    val isAllFromAi = document.segments.all { it.id in finalLines }
    if (!isAllFromAi) withTimeoutOrNull(StandardGraceMs) { standardJob.join() }
    standardJob.cancelAndJoin()
    OverlaidTranslation(document.rebuild(standardLines + finalLines, targetLanguage), isAllFromAi)
}

/** SHA-256 do texto: hashCode() de 32 bits colide e serviria a tradução de outra letra. */
private fun standardCacheKey(lyrics: String, trackId: String?): String {
    val digest = sha256Hex(lyrics)
    return if (trackId.isNullOrBlank()) digest else "${trackId}_$digest"
}

private fun sha256Hex(text: String): String =
    java.security.MessageDigest
        .getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
