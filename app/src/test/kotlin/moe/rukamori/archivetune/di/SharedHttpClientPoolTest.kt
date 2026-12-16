package moe.rukamori.archivetune.di

import moe.rukamori.archivetune.download.FlacDownloadWorker
import moe.rukamori.archivetune.innertube.network.SharedHttpClient
import moe.rukamori.archivetune.library.LanSyncClient
import moe.rukamori.archivetune.lyrics.SharedLyricsEngine
import moe.rukamori.archivetune.lyrics.language.LyricsTranslator
import moe.rukamori.archivetune.ui.screens.recap.RecapGenres
import moe.rukamori.archivetune.utils.AppUpdateInstaller
import org.junit.Assert.assertFalse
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
                LanSyncClient.client,
                SharedLyricsEngine.createOkHttpClient(),
                LyricsTranslator.client,
                RecapGenres.client,
                AppUpdateInstaller.client,
            )

        clients.forEach { derived ->
            assertSame(base.connectionPool, derived.connectionPool)
            assertSame(base.dispatcher, derived.dispatcher)
        }
    }

    @Test
    fun `LanSyncClient preserves strict no-redirect security policy`() {
        assertFalse(LanSyncClient.client.followRedirects)
        assertFalse(LanSyncClient.client.followSslRedirects)
    }
}
