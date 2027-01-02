/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lyrics.language

import com.atilika.kuromoji.ipadic.Tokenizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class JapaneseDictionaryTest {
    @get:Rule val folder = TemporaryFolder()

    /** O mesmo arquivo que o app baixa: nos testes ele é a dependência do Gradle. */
    private val published = File(Tokenizer::class.java.protectionDomain.codeSource.location.toURI()).readBytes()
    private val saved get() = File(folder.root, "kuromoji-ipadic-0.9.0.jar")
    private var requests = 0

    @After
    fun tearDown() {
        Romanizer.japaneseDictionary = null
    }

    @Test
    fun `the first lyric starts the download and the next one is romanized`() =
        runTest {
            val dictionary = dictionary()
            Romanizer.japaneseDictionary = dictionary

            assertNull(Romanizer.romanizeLyricsLine("東京に行く", LyricsRomanizationPreferences()))
            assertEquals(1, dictionary.downloads.value)
            assertEquals("toukyou ni iku", Romanizer.romanizeLyricsLine("東京に行く", LyricsRomanizationPreferences()))
            assertEquals(1, requests)
        }

    @Test
    fun `reads the same as the dictionary that came inside the app`() {
        val dictionary = dictionary()
        dictionary.tokenizerOrNull()
        val text = "沈むように溶けてゆくように、東京スカイツリーへ行きました"

        val downloaded = dictionary.tokenizerOrNull()?.tokenize(text)?.map { it.surface to it.reading }

        assertEquals(Tokenizer().tokenize(text).map { it.surface to it.reading }, downloaded)
    }

    @Test
    fun `a file with other content is never used`() {
        val dictionary = dictionary(body = "outra coisa".toByteArray())

        assertNull(dictionary.tokenizerOrNull())
        assertNull(dictionary.tokenizerOrNull())

        assertEquals(0, dictionary.downloads.value)
        assertEquals(emptyList<String>(), folder.root.list().orEmpty().toList())
    }

    @Test
    fun `after a failure it waits before trying again`() {
        var now = 0L
        val dictionary = dictionary(code = 503, now = { now })

        dictionary.tokenizerOrNull()
        dictionary.tokenizerOrNull()
        assertEquals(1, requests)

        now = 60_000L
        dictionary.tokenizerOrNull()
        assertEquals(2, requests)
    }

    @Test
    fun `low data mode does not download`() {
        assertNull(dictionary(canDownload = false).tokenizerOrNull())
        assertEquals(0, requests)
    }

    @Test
    fun `a file damaged on the device is downloaded again`() {
        saved.writeText("estragado")
        val dictionary = dictionary()

        assertNull(dictionary.tokenizerOrNull())
        assertFalse(saved.exists())
        dictionary.tokenizerOrNull()
        assertNotNull(dictionary.tokenizerOrNull())
    }

    /** O download corre na própria thread do teste e a resposta vem do interceptor, sem rede. */
    private fun dictionary(
        body: ByteArray = published,
        code: Int = 200,
        canDownload: Boolean = true,
        now: () -> Long = { 0L },
    ): JapaneseDictionary {
        val server =
            Interceptor { chain ->
                requests++
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("")
                    .body(body.toResponseBody())
                    .build()
            }
        return JapaneseDictionary(
            directory = folder.root,
            client = { OkHttpClient.Builder().addInterceptor(server).build() },
            canDownload = { canDownload },
            scope = CoroutineScope(Dispatchers.Unconfined),
            sha256 = MessageDigest.getInstance("SHA-256").digest(published).joinToString("") { "%02x".format(it) },
            now = now,
        )
    }
}
