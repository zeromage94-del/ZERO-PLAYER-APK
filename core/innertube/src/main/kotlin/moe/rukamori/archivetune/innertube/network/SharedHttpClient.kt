/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.innertube.network

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Pool HTTP compartilhado do processo.
 * Todos os módulos derivam via [newBuilder] para reutilizar o mesmo [ConnectionPool] e [Dispatcher],
 * evitando proliferação de pools e threads OkHttp duplicados.
 */
object SharedHttpClient {
    val baseClient: OkHttpClient by lazy {
        val dispatcher =
            Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 32
            }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun newBuilder(): OkHttpClient.Builder = baseClient.newBuilder()
}
