/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.utils.youtubeLoginCookieValue

/** De quem veio a página: sair de uma conta apaga só as páginas dela. */
enum class PageSource(
    val folder: String,
) {
    YOUTUBE("youtube"),
    SPOTIFY("spotify"),
}

/** Páginas do YouTube Music mudam com a conta: a de uma nunca aparece na outra. */
internal fun youtubePageName(page: String): String =
    "$page@${youtubeLoginCookieValue(YouTube.cookie).orEmpty()}@${YouTube.dataSyncId.orEmpty()}"

/**
 * A última versão das páginas que vêm da rede. Reabrir uma delas mostra o conteúdo na hora, também sem
 * internet, enquanto a versão nova chega.
 */
@Singleton
class PageCache(
    cacheDirectory: File,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context.cacheDir)

    private val files = PageSource.entries.associateWith { TextFileCache(File(cacheDirectory, "pages/${it.folder}")) }

    suspend fun <T> load(
        source: PageSource,
        name: String,
        serializer: KSerializer<T>,
    ): T? =
        withContext(Dispatchers.IO) {
            val text = files.getValue(source).read(name) ?: return@withContext null
            try {
                json.decodeFromString(serializer, text)
            } catch (_: SerializationException) {
                // Gravada por outra versão do app: vale como não ter nada.
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

    suspend fun <T> save(
        source: PageSource,
        name: String,
        serializer: KSerializer<T>,
        page: T,
    ) = withContext(Dispatchers.IO) { saveText(source, name, json.encodeToString(serializer, page)) }

    suspend fun saveText(
        source: PageSource,
        name: String,
        text: String,
    ) {
        withContext(Dispatchers.IO) { files.getValue(source).write(name, text) }
    }

    suspend fun clear(source: PageSource) = withContext(Dispatchers.IO) { files.getValue(source).clear() }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
