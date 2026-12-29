package re.muwmix.yuma.ui.screens.playlist.spotify

import android.content.Context
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.CommunityCustomServerUrlKey
import re.muwmix.yuma.constants.CommunityLosslessBackendKey
import re.muwmix.yuma.constants.DefaultCommunityLossless
import re.muwmix.yuma.constants.EnableCommunityLosslessKey
import re.muwmix.yuma.constants.EnableQobuzKey
import re.muwmix.yuma.constants.MonochromeSessionExpiresKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.constants.QobuzAppIdKey
import re.muwmix.yuma.constants.QobuzAppSecretKey
import re.muwmix.yuma.constants.QobuzUserAuthTokenKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.SpotifyMatchEntity
import re.muwmix.yuma.download.DownloadFallbackGuard
import re.muwmix.yuma.download.DownloadTrackSeed
import re.muwmix.yuma.download.ExistingDownloadLookup
import re.muwmix.yuma.download.FlacDownloader
import re.muwmix.yuma.download.LibraryCheck
import re.muwmix.yuma.download.PlaylistDownloadFormat
import re.muwmix.yuma.download.SafDirectoryManager
import re.muwmix.yuma.flaccore.community.CommunityBackend
import re.muwmix.yuma.flaccore.community.CommunityLosslessSource
import re.muwmix.yuma.lossless.FlacKvStoreImpl
import re.muwmix.yuma.lossless.MonochromeWebCheckImpl
import re.muwmix.yuma.lossless.QobuzAccount
import re.muwmix.yuma.lossless.qobuzAccountOf
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.playback.ExoDownloadService
import re.muwmix.yuma.playback.resolvers.LocalAudioIndex
import re.muwmix.yuma.spotify.MatchPriority
import re.muwmix.yuma.spotify.SpotifyPlaybackResolver
import re.muwmix.yuma.spotify.mapping.SpotifyEntityMapper
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.spotify.toPlaceholderMetadata
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.getAsync
import timber.log.Timber

/** Resultado de "Baixar playlist" numa playlist do Spotify. */
data class SpotifyPlaylistDownloadResult(
    val queued: Int,
    val notFound: Int,
    val alreadyDownloaded: Int = 0,
    /** Já estavam na fila de downloads antes deste pedido (não foram enfileiradas de novo). */
    val alreadyQueued: Int = 0,
)

/** O que aconteceu com cada faixa, na hora em que acontece (para o painel de progresso). */
sealed interface PlaylistTrackEvent {
    data class Queued(val songId: String, val title: String = "", val artist: String = "", val album: String = "") : PlaylistTrackEvent
    data class AlreadyQueued(val songId: String, val title: String = "", val artist: String = "", val album: String = "") : PlaylistTrackEvent
    data class AlreadyDownloaded(val songId: String, val title: String = "") : PlaylistTrackEvent
    data class NotFound(val title: String) : PlaylistTrackEvent
}

/**
 * Baixa uma playlist (Spotify ou YouTube Music) ou um álbum.
 *
 * Faixas do Spotify são identificadas com o mesmo casamento usado para tocar (título, artista,
 * duração e versão explícita; resultados ficam salvos no banco, então a segunda vez é instantânea);
 * faixas do YouTube Music já chegam identificadas. Cada faixa vai para a fila assim que é encontrada —
 * o download da primeira começa enquanto as outras ainda estão sendo identificadas. Faixas sem
 * correspondência confiável contam como "não encontradas", nunca são trocadas por outra música;
 * faixas já baixadas ou já na fila (Qobuz ou YouTube) não entram de novo.
 */
object SpotifyPlaylistDownload {
    /** Preparação/identificação simultânea: limita rede, Room e SAF em playlists de centenas de faixas. */
    internal fun preparationParallelism(directQobuz: Boolean): Int = if (directQobuz) 8 else 4

    private const val INSERT_BATCH_SIZE = 200

    /** Faixas já identificadas que ainda vão para a fila, uma vez cada. */
    internal fun resolvedToInsert(
        seeds: List<DownloadTrackSeed>,
        skippedIds: Set<String>,
    ): List<MediaMetadata> =
        seeds.filterIsInstance<DownloadTrackSeed.Resolved>()
            .map { it.metadata }
            .filter { it.id !in skippedIds }
            .distinctBy { it.id }

    suspend fun start(
        context: Context,
        database: MusicDatabase,
        tracks: List<SpotifyTrack>,
        alreadyDownloadedIds: Set<String> = emptySet(),
        format: PlaylistDownloadFormat = PlaylistDownloadFormat.YOUTUBE,
        pendingYoutubeIds: Set<String> = emptySet(),
        wifiOnly: Boolean = false,
        addYoutubeDownload: ((DownloadRequest) -> Unit)? = null,
        onEvent: (PlaylistTrackEvent) -> Unit = {},
    ): SpotifyPlaylistDownloadResult =
        startSeeds(
            context = context,
            database = database,
            seeds = tracks.map(DownloadTrackSeed::of),
            alreadyDownloadedIds = alreadyDownloadedIds,
            format = format,
            pendingYoutubeIds = pendingYoutubeIds,
            wifiOnly = wifiOnly,
            addYoutubeDownload = addYoutubeDownload,
            onEvent = onEvent,
        )

    suspend fun startSeeds(
        context: Context,
        database: MusicDatabase,
        seeds: List<DownloadTrackSeed>,
        alreadyDownloadedIds: Set<String> = emptySet(),
        format: PlaylistDownloadFormat = PlaylistDownloadFormat.YOUTUBE,
        pendingYoutubeIds: Set<String> = emptySet(),
        wifiOnly: Boolean = false,
        /** Em segundo plano o Android não deixa iniciar o serviço de download: quem chama de lá diz como enfileirar. */
        addYoutubeDownload: ((DownloadRequest) -> Unit)? = null,
        onEvent: (PlaylistTrackEvent) -> Unit = {},
    ): SpotifyPlaylistDownloadResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val unique = seeds.distinctBy { it.key }
        val queued = AtomicInteger(0)
        val notFound = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val alreadyQueued = AtomicInteger(0)
        val queuedIds = ConcurrentHashMap.newKeySet<String>()
        val queuedIdentities = ConcurrentHashMap.newKeySet<String>()
        val qobuz = format != PlaylistDownloadFormat.YOUTUBE
        val directQobuz = qobuz && !SpotifyPlaybackResolver.legacyBatchForBenchmark
        // Se vai baixar em lote usando Monochrome sem conta própria Qobuz e a sessão expirou, renova
        // proativamente agora (enquanto o app está em primeiro plano) para não travar com a tela apagada.
        if (qobuz && addYoutubeDownload == null) {
            ensureMonochromeSessionForBatchIfNeeded(appContext)
        }
        val safManager = if (qobuz) FlacDownloader.safManager(appContext) else null
        // Carrega em lote todos os casamentos Spotify→YouTube já salvos no banco (1 consulta por bloco de 500)
        // para reutilizar o mesmo ID de biblioteca sem fazer busca no YouTube.
        val spotifyTracks = unique.filterIsInstance<DownloadTrackSeed.Spotify>().map { it.track }
        val storedMatches: Map<String, SpotifyMatchEntity> =
            if (directQobuz && spotifyTracks.isNotEmpty()) {
                val keys = spotifyTracks.flatMap { t ->
                    listOfNotNull(LikeSourceResolver.extractCleanSpotifyId(t.id), t.id.takeIf(String::isNotBlank))
                }.distinct()
                keys.chunked(500).flatMap { chunk -> database.getSpotifyMatches(chunk) }
                    .associateBy { it.spotifyId }
            } else {
                emptyMap()
            }
        // Downloads Qobuz já pendentes (de um pedido anterior ou do player): não entram de novo.
        // .await() é cancelável: cancelar o pedido não fica preso esperando o WorkManager.
        val pendingQobuz: Set<String> =
            if (qobuz) {
                try {
                    pendingQobuzIds(WorkManager.getInstance(appContext).getWorkInfosByTag(FlacDownloader.TAG).await())
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Timber.w(error, "Não deu para ler a fila de downloads; seguindo sem deduplicar a fila")
                    emptySet()
                }
            } else {
                emptySet()
            }
        // Playlists e álbuns do YouTube Music já vêm identificados: as músicas entram no banco em blocos, numa
        // transação cada, em vez de uma transação por faixa.
        val inserted = HashSet<String>()
        if (!qobuz) {
            resolvedToInsert(unique, pendingYoutubeIds + alreadyDownloadedIds).chunked(INSERT_BATCH_SIZE).forEach { batch ->
                database.withTransaction { batch.forEach { insert(it) } }
                batch.mapTo(inserted) { it.id }
            }
        }
        val permits = Semaphore(preparationParallelism(directQobuz))
        coroutineScope {
            unique.map { seed ->
                async {
                    permits.withPermit {
                        val metadata = resolveSeed(seed, database, directQobuz, storedMatches)
                        val event = enqueueOne(
                            appContext = appContext,
                            database = database,
                            seed = seed,
                            metadata = metadata,
                            format = format,
                            qobuz = qobuz,
                            safManager = safManager,
                            queuedIds = queuedIds,
                            queuedIdentities = queuedIdentities,
                            storedMatches = storedMatches,
                            pendingQobuz = pendingQobuz,
                            pendingYoutubeIds = pendingYoutubeIds,
                            alreadyDownloadedIds = alreadyDownloadedIds,
                            insertedIds = inserted,
                            wifiOnly = wifiOnly,
                            addYoutubeDownload = addYoutubeDownload,
                        )
                        when (event) {
                            is PlaylistTrackEvent.NotFound -> notFound.incrementAndGet()
                            is PlaylistTrackEvent.AlreadyDownloaded -> skipped.incrementAndGet()
                            is PlaylistTrackEvent.AlreadyQueued -> alreadyQueued.incrementAndGet()
                            is PlaylistTrackEvent.Queued -> queued.incrementAndGet()
                        }
                        // O coordenador atualiza um StateFlow (thread-safe); a tela coleta com
                        // conflação. Nada de 1 troca para a Main thread por faixa.
                        onEvent(event)
                    }
                }
            }.awaitAll()
        }
        SpotifyPlaylistDownloadResult(
            queued = queued.get(),
            notFound = notFound.get(),
            alreadyDownloaded = skipped.get(),
            alreadyQueued = alreadyQueued.get(),
        )
    }

    private suspend fun resolveSeed(
        seed: DownloadTrackSeed,
        database: MusicDatabase,
        directQobuz: Boolean,
        storedMatches: Map<String, SpotifyMatchEntity>,
    ): MediaMetadata? =
        when (seed) {
            is DownloadTrackSeed.Resolved -> seed.metadata
            is DownloadTrackSeed.Spotify ->
                if (directQobuz) {
                    buildDirectQobuzMetadata(seed.track, storedMatches)
                } else {
                    try {
                        SpotifyPlaybackResolver.resolveToMetadata(seed.track, database, MatchPriority.USER_BATCH)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (error: Exception) {
                        Timber.w(error, "Falha ao procurar faixa do Spotify para download")
                        null
                    }
                }
        }

    private fun DownloadTrackSeed.displayTitle(): String =
        when (this) {
            is DownloadTrackSeed.Resolved -> metadata.title
            is DownloadTrackSeed.Spotify -> track.name
        }

    /** Músicas já pendentes na fila FLAC do WorkManager. */
    internal fun pendingQobuzIds(infos: List<WorkInfo>): Set<String> =
        infos
            .filter { !it.state.isFinished }
            .flatMap { info ->
                info.tags.mapNotNull { it.removePrefix(FlacDownloader.SONG_TAG_PREFIX).takeIf { id -> id != it } }
            }.toSet()

    private suspend fun enqueueOne(
        appContext: Context,
        database: MusicDatabase,
        seed: DownloadTrackSeed,
        metadata: MediaMetadata?,
        format: PlaylistDownloadFormat,
        qobuz: Boolean,
        safManager: SafDirectoryManager?,
        queuedIds: MutableSet<String>,
        queuedIdentities: MutableSet<String>,
        storedMatches: Map<String, SpotifyMatchEntity>,
        pendingQobuz: Set<String>,
        pendingYoutubeIds: Set<String>,
        alreadyDownloadedIds: Set<String>,
        insertedIds: Set<String>,
        wifiOnly: Boolean,
        addYoutubeDownload: ((DownloadRequest) -> Unit)?,
    ): PlaylistTrackEvent {
        if (metadata == null) return PlaylistTrackEvent.NotFound(seed.displayTitle())
        val artistStr = metadata.artists.mapNotNull { it.name.takeIf(String::isNotBlank) }.joinToString(", ")
        val albumStr = metadata.album?.title.orEmpty()
        val trackIdentity = LibraryCheck.trackIdentity(metadata.title, artistStr)
        val cleanSpId = LikeSourceResolver.extractCleanSpotifyId(metadata.spotifyTrackId ?: metadata.id)
        val mappedYtId =
            cleanSpId?.let { storedMatches[it]?.youtubeId }
                ?: storedMatches[metadata.id]?.youtubeId
        val trackNumber =
            when (seed) {
                is DownloadTrackSeed.Resolved -> seed.trackNumber
                is DownloadTrackSeed.Spotify -> seed.track.trackNumber
            }
        return when {
            // Duas faixas que apontam para a mesma música (mesmo ID ou IDs diferentes Spotify/YT): baixa uma vez.
            !queuedIds.add(metadata.id) || (trackIdentity != null && !queuedIdentities.add(trackIdentity)) ->
                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
            qobuz && (metadata.id in pendingQobuz || (mappedYtId != null && mappedYtId in pendingQobuz)) ->
                PlaylistTrackEvent.AlreadyQueued(metadata.id, metadata.title, artistStr, albumStr)
            !qobuz && (metadata.id in pendingYoutubeIds || (mappedYtId != null && mappedYtId in pendingYoutubeIds)) ->
                PlaylistTrackEvent.AlreadyQueued(metadata.id, metadata.title, artistStr, albumStr)
            qobuz && FlacDownloader.hasHealthyLocalFile(
                context = appContext,
                title = metadata.title,
                artist = artistStr,
                album = albumStr,
                safDirectoryManager = safManager,
                songId = metadata.id,
                durationSec = metadata.duration.takeIf { it > 0 },
                acceptLossy320 = format == PlaylistDownloadFormat.MP3_320,
            ) -> {
                // Insert + dateDownload na mesma transação, já concluída quando seguimos adiante.
                database.withTransaction {
                    insert(metadata)
                    getSongByIdBlocking(metadata.id)?.song?.let { existingSong ->
                        if (existingSong.dateDownload == null) {
                            update(existingSong.copy(dateDownload = LocalDateTime.now()))
                        }
                    }
                }
                // Downloads de versões anteriores ainda não têm o arquivo registrado para o Local-First.
                if (LocalAudioIndex.known(appContext, metadata.id) == null) {
                    LocalAudioIndex.remember(appContext, metadata.id, metadata.title, artistStr, albumStr)
                }
                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
            }
            // Faixa indisponível em lossless que já foi baixada via fallback YouTube: não repete Qobuz + fallback
            // a cada toque em "Baixar playlist" (o usuário ainda pode usar "Promover fallbacks → FLAC" em Downloads).
            qobuz && isAlreadyDownloadedViaLosslessFallback(
                appContext = appContext,
                songId = metadata.id,
                mappedYtId = mappedYtId,
                title = metadata.title,
                artist = artistStr,
                durationSec = metadata.duration.takeIf { it > 0 },
                album = albumStr,
                alreadyDownloadedIds = alreadyDownloadedIds,
            ) ->
                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
            qobuz -> {
                // A linha precisa existir (com ISRC/artistas) ANTES de o worker ler o banco.
                database.withTransaction { insert(metadata) }
                FlacDownloader.downloadFlac(
                    appContext,
                    metadata.id,
                    metadata.title,
                    artistStr,
                    albumStr,
                    formatId = format.qobuzFormatId,
                    trackNumber = trackNumber,
                    replacePending = false,
                    fromBatch = true,
                    isrc = metadata.isrc,
                    requireWifi = wifiOnly,
                )
                PlaylistTrackEvent.Queued(metadata.id, metadata.title, artistStr, albumStr)
            }
            metadata.id in alreadyDownloadedIds ->
                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
            !qobuz && re.muwmix.yuma.download.ExistingDownloadLookup.hasAnyDownloadedTrack(
                context = appContext,
                title = metadata.title,
                artist = artistStr,
                durationSec = metadata.duration.takeIf { it > 0 },
                album = albumStr,
            ) ->
                PlaylistTrackEvent.AlreadyDownloaded(metadata.id, metadata.title)
            else -> {
                if (metadata.id !in insertedIds) database.withTransaction { insert(metadata) }
                val request = DownloadRequest
                    .Builder(metadata.id, metadata.id.toUri())
                    .setCustomCacheKey(metadata.id)
                    .setData(metadata.title.toByteArray())
                    .build()
                if (addYoutubeDownload != null) {
                    withContext(Dispatchers.Main) { addYoutubeDownload(request) }
                } else {
                    DownloadService.sendAddDownload(appContext, ExoDownloadService::class.java, request, false)
                }
                PlaylistTrackEvent.Queued(metadata.id, metadata.title, artistStr, albumStr)
            }
        }
    }

    /**
     * Verdadeiro quando a faixa já foi baixada no YouTube Music via fallback (ou já está marcada
     * como indisponível na fonte lossless e presente no aparelho): evita re-enfileirar Qobuz + fallback
     * em loop ao clicar novamente em "Baixar playlist".
     */
    private suspend fun isAlreadyDownloadedViaLosslessFallback(
        appContext: Context,
        songId: String,
        mappedYtId: String?,
        title: String,
        artist: String,
        durationSec: Int?,
        album: String,
        alreadyDownloadedIds: Set<String>,
    ): Boolean {
        val knownUnavailable =
            DownloadFallbackGuard.hasFallbackBadge(songId, appContext) ||
                (mappedYtId != null && DownloadFallbackGuard.hasFallbackBadge(mappedYtId, appContext)) ||
                DownloadFallbackGuard.isLosslessUnavailable(songId, title, artist, appContext) ||
                (mappedYtId != null && DownloadFallbackGuard.isLosslessUnavailable(mappedYtId, title, artist, appContext))
        if (!knownUnavailable) return false
        return songId in alreadyDownloadedIds ||
            (mappedYtId != null && mappedYtId in alreadyDownloadedIds) ||
            ExistingDownloadLookup.hasAnyDownloadedTrack(
                context = appContext,
                title = title,
                artist = artist,
                durationSec = durationSec,
                album = album,
            )
    }

    /**
     * Atalho Spotify → Qobuz (sem busca no YouTube): usa o youtubeId já salvo no banco quando existir,
     * ou cria o registro com placeholder `spotify:<id>` preservando ISRC, duração, capa e artistas.
     * O Qobuz busca primeiro por ISRC, eliminando centenas de requisições desnecessárias ao YouTube.
     */
    internal fun buildDirectQobuzMetadata(
        track: SpotifyTrack,
        storedMatches: Map<String, SpotifyMatchEntity>,
    ): MediaMetadata? {
        val cleanId = LikeSourceResolver.extractCleanSpotifyId(track.id)
        val cachedMatch = (cleanId?.let { storedMatches[it] } ?: storedMatches[track.id])
        if (cachedMatch != null) {
            return MediaMetadata(
                id = cachedMatch.youtubeId,
                title = track.name,
                artists = track.artists.map { MediaMetadata.Artist(id = it.id ?: "spotify:artist:${it.name}", name = it.name) },
                duration = if (track.durationMs > 0) track.durationMs / 1000 else -1,
                thumbnailUrl = SpotifyEntityMapper.getTrackThumbnail(track),
                album = track.album?.takeIf { it.name.isNotBlank() }?.let {
                    MediaMetadata.Album(id = it.id.ifBlank { "spotify:album:${cachedMatch.youtubeId}" }, title = it.name)
                },
                explicit = track.explicit,
                spotifyTrackId = track.id.takeIf(String::isNotBlank),
                isrc = track.externalIds?.isrc?.takeIf { it.isNotBlank() } ?: cachedMatch.isrc,
            )
        }
        return track.toPlaceholderMetadata()?.copy(
            spotifyTrackId = track.id.takeIf(String::isNotBlank),
        )
    }

    private suspend fun ensureMonochromeSessionForBatchIfNeeded(appContext: Context) {
        runCatching {
            val communityEnabled = appContext.dataStore.getAsync(EnableCommunityLosslessKey, DefaultCommunityLossless)
            if (!communityEnabled) return
            val qobuzEnabled = appContext.dataStore.getAsync(EnableQobuzKey, true)
            val qobuzAccount =
                qobuzAccountOf(
                    pasted = listOf(
                        appContext.dataStore.getAsync(QobuzAppIdKey, ""),
                        appContext.dataStore.getAsync(QobuzAppSecretKey, ""),
                        appContext.dataStore.getAsync(QobuzUserAuthTokenKey, ""),
                    ),
                    emailLogin = listOf(
                        appContext.dataStore.getAsync(FlacKvStoreImpl.EmailLoginAppIdKey, ""),
                        appContext.dataStore.getAsync(FlacKvStoreImpl.EmailLoginAppSecretKey, ""),
                        appContext.dataStore.getAsync(FlacKvStoreImpl.EmailLoginTokenKey, ""),
                    ),
                )
            val qobuzReady = qobuzEnabled && qobuzAccount != QobuzAccount.None
            if (qobuzReady) return
            val backend = CommunityBackend.fromId(appContext.dataStore.getAsync(CommunityLosslessBackendKey, CommunityBackend.AUTO.id))
            val usesMono = backend == CommunityBackend.AUTO || backend == CommunityBackend.MONOCHROME
            if (!usesMono) return
            val customUrl = appContext.dataStore.getAsync(CommunityCustomServerUrlKey, "")
            if (backend == CommunityBackend.AUTO && customUrl.isNotBlank()) return
            val token = appContext.dataStore.getAsync(MonochromeSessionTokenKey, "")
            val expires = appContext.dataStore.getAsync(MonochromeSessionExpiresKey, 0L)
            val nowSec = System.currentTimeMillis() / 1000L
            if (token.isNotBlank() && (expires == 0L || expires > nowSec + CommunityLosslessSource.MONOCHROME_SESSION_RENEW_MARGIN_SEC)) return
            val cfToken = MonochromeWebCheckImpl(appContext).run(
                CommunityLosslessSource.MONOCHROME_CHALLENGE_URL,
                CommunityLosslessSource.TURNSTILE_FIELD,
            ) ?: return
            val client = re.muwmix.yuma.innertube.network.SharedHttpClient.newBuilder()
                .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val exchanged = CommunityLosslessSource.exchangeMonochromeSession(client, cfToken) ?: return
            appContext.dataStore.edit { prefs ->
                prefs[MonochromeSessionTokenKey] = exchanged.session
                prefs[MonochromeSessionExpiresKey] = exchanged.expiresSec
            }
        }
    }

    /** Estado de cada download Qobuz desta lista, pelo tag da música. */
    fun qobuzStates(infos: List<WorkInfo>): Map<String, WorkInfo> =
        buildMap {
            for (info in infos) {
                val id = info.tags.firstNotNullOfOrNull { tag ->
                    tag.removePrefix(FlacDownloader.SONG_TAG_PREFIX).takeIf { it != tag }
                } ?: continue
                // Um "Tentar de novo" cria outro pedido com o mesmo tag: vale o mais recente não terminado.
                val previous = get(id)
                if (previous == null || previous.state.isFinished) put(id, info)
            }
        }
}
