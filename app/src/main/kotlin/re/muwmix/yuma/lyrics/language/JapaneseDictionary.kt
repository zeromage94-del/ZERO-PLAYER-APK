/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lyrics.language

import android.content.Context
import com.atilika.kuromoji.dict.CharacterDefinitions
import com.atilika.kuromoji.dict.ConnectionCosts
import com.atilika.kuromoji.dict.InsertedDictionary
import com.atilika.kuromoji.dict.TokenInfoDictionary
import com.atilika.kuromoji.dict.UnknownDictionary
import com.atilika.kuromoji.ipadic.Tokenizer
import com.atilika.kuromoji.trie.DoubleArrayTrie
import com.atilika.kuromoji.util.ResourceResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import re.muwmix.yuma.utils.isLowDataModeActive
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Dicionário que dá a leitura dos ideogramas japoneses. Ele ocupa 13 MB e só serve para letras em japonês, então não
 * vai no APK: é baixado na primeira letra que precisar dele e fica no aparelho. Até lá, a letra aparece sem romanização.
 *
 * O arquivo é o mesmo que o app trazia dentro de si, no repositório público Maven Central; só é usado se o SHA-256
 * for exatamente o esperado.
 */
internal class JapaneseDictionary(
    private val directory: File,
    private val client: () -> OkHttpClient,
    private val canDownload: () -> Boolean,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val url: HttpUrl = DICTIONARY_URL.toHttpUrl(),
    private val sha256: String = DICTIONARY_SHA256,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file get() = File(directory, FILE_NAME)
    private val downloading = AtomicBoolean(false)
    private val _downloads = MutableStateFlow(0)

    /** Muda quando o dicionário termina de baixar: quem mostrou a letra sem romanização tenta de novo. */
    val downloads: StateFlow<Int> = _downloads.asStateFlow()

    @Volatile private var tokenizer: Tokenizer? = null

    @Volatile private var nextAttemptAtMs = 0L

    /** O dicionário pronto para uso, ou null enquanto ele não está no aparelho; nesse caso o download começa. */
    fun tokenizerOrNull(): Tokenizer? {
        tokenizer?.let { return it }
        if (!file.exists()) {
            startDownload()
            return null
        }
        return synchronized(this) {
            tokenizer ?: try {
                ZipFile(file).use { DownloadedTokenizerBuilder(it).build() }.also { tokenizer = it }
            } catch (e: Exception) {
                // O arquivo foi conferido ao baixar; se não abre mais, estragou no aparelho e é baixado de novo.
                Timber.w(e, "Japanese dictionary is damaged")
                file.delete()
                null
            }
        }
    }

    private fun startDownload() {
        if (now() < nextAttemptAtMs || !downloading.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (!canDownload()) return@launch
                download()
                _downloads.value++
            } catch (e: IOException) {
                Timber.w(e, "Japanese dictionary not downloaded")
            } finally {
                nextAttemptAtMs = now() + RETRY_AFTER_MS
                downloading.set(false)
            }
        }
    }

    private fun download() {
        directory.mkdirs()
        val part = File(directory, "$FILE_NAME.part")
        try {
            client().newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                part.outputStream().use { output ->
                    val input = response.body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES) throw IOException("Dictionary larger than expected")
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
                val received = digest.digest().joinToString("") { "%02x".format(it) }
                if (received != sha256) throw IOException("Dictionary with unexpected content")
            }
            if (!part.renameTo(file)) throw IOException("Dictionary could not be saved")
        } finally {
            part.delete()
        }
    }

    companion object {
        private const val DICTIONARY_URL =
            "https://repo1.maven.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar"
        private const val DICTIONARY_SHA256 = "24909fd751c0b439f7af5131b080eb65bc85062f0c4977ca4a71c76abe74e0b6"
        private const val FILE_NAME = "kuromoji-ipadic-0.9.0.jar"
        private const val MAX_BYTES = 20L * 1024 * 1024
        private const val RETRY_AFTER_MS = 60_000L

        fun create(
            context: Context,
            client: () -> OkHttpClient,
        ): JapaneseDictionary {
            val appContext = context.applicationContext
            return JapaneseDictionary(
                directory = File(appContext.noBackupFilesDir, "japanese_dictionary"),
                client = client,
                canDownload = { !appContext.isLowDataModeActive() },
            )
        }
    }
}

/** O Tokenizer padrão procura os dados dentro do APK; este lê do arquivo baixado, com as mesmas opções. */
private class DownloadedTokenizerBuilder(
    private val dictionary: ZipFile,
) : Tokenizer.Builder() {
    override fun loadDictionaries() {
        penalties = listOf(KANJI_LENGTH, KANJI_PENALTY, OTHER_LENGTH, OTHER_PENALTY)
        resolver =
            ResourceResolver { name ->
                val entry = dictionary.getEntry("com/atilika/kuromoji/ipadic/$name") ?: throw IOException("Missing $name")
                dictionary.getInputStream(entry)
            }
        doubleArrayTrie = DoubleArrayTrie.newInstance(resolver)
        connectionCosts = ConnectionCosts.newInstance(resolver)
        tokenInfoDictionary = TokenInfoDictionary.newInstance(resolver)
        characterDefinitions = CharacterDefinitions.newInstance(resolver)
        unknownDictionary = UnknownDictionary.newInstance(resolver, characterDefinitions, totalFeatures)
        insertedDictionary = InsertedDictionary(totalFeatures)
    }

    private companion object {
        // Valores padrão do Tokenizer.Builder do kuromoji 0.9.0.
        const val KANJI_LENGTH = 2
        const val KANJI_PENALTY = 3000
        const val OTHER_LENGTH = 7
        const val OTHER_PENALTY = 1700
    }
}
