package re.muwmix.yuma.di

import re.muwmix.yuma.download.FlacDownloadWorker
import re.muwmix.yuma.innertube.network.SharedHttpClient
import re.muwmix.yuma.lyrics.SharedLyricsEngine
import re.muwmix.yuma.lyrics.language.LyricsTranslator
import re.muwmix.yuma.utils.AppUpdateInstaller
import org.junit.Assert.assertSame
import org.junit.Test

class SharedHttpClientPoolTest {
    @Test
    fun `all derived OkHttp clients share the same ConnectionPool and Dispatcher`() {
        val base = SharedHttpClient.baseClient
        val clients =
            listOf(
                NetworkModule.provideOkHttpClient(),
                FlacDownloadWorker.httpClient,
                SharedLyricsEngine.createOkHttpClient(),
                LyricsTranslator.client,
                AppUpdateInstaller.client,
            )

        clients.forEach { derived ->
            assertSame(base.connectionPool, derived.connectionPool)
            assertSame(base.dispatcher, derived.dispatcher)
        }
    }
}
