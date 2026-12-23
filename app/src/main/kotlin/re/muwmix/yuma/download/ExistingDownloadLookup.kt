package re.muwmix.yuma.download

import android.content.Context
import android.net.Uri
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reconhece uma faixa já baixada mesmo quando ela está em outro álbum, em outra raiz ou foi gravada por
 * uma versão anterior do app, e lembra quando o Qobuz não tem versão melhor do que o arquivo existente.
 *
 * Sem isso, uma playlist baixada de novo procurava só em `<artista>/<álbum>` com os nomes do Spotify e
 * exigia 24-bit no modo Hi-Res: todo FLAC 16-bit (a maior parte do catálogo) voltava para a fila.
 */
internal object ExistingDownloadLookup {
    // v2: até a 2.0.28 um pedido em CD gravava 16-bit como o máximo da fonte e travava o Hi-Res
    // dessas faixas para sempre; os registros antigos não são confiáveis e ficam para trás.
    private const val PREFS = "flac_source_quality_v2"
    private const val CATALOG_WAIT_MS = 3_000L

    data class Found(val bytes: Long, val info: LibraryCheck.FlacInfo, val uri: Uri)

    data class SupersededCopies(
        val lowerFlacUris: List<Uri> = emptyList(),
        val mp3Uris: List<Uri> = emptyList(),
        val youtubeIds: List<String> = emptyList(),
    )

    /** FLAC íntegro desta música em qualquer pasta indexada pelo catálogo de downloads. */
    suspend fun findFlac(
        context: Context,
        title: String,
        artist: String,
        durationSec: Int?,
        album: String?,
    ): Found? {
        val app = context.applicationContext
        val catalog =
            runCatching {
                EntryPointAccessors.fromApplication(app, DownloadedTrackCatalogEntryPoint::class.java).downloadedTrackCatalog()
            }.getOrNull() ?: return null
        val tracks = withTimeoutOrNull(CATALOG_WAIT_MS) { catalog.current() } ?: return null
        val track =
            tracks.find(title, artist, durationSec, album) { it.codec == "flac" && it.uri != null }
                ?: return null
        val uri = track.uri ?: return null
        val header =
            DownloadStorage.readHeader(
                AudioEntry(track.title, track.sizeBytes, uri) { app.contentResolver.openInputStream(uri) },
            )
        if (!LibraryCheck.isHealthy(track.sizeBytes, header)) return null
        val info = LibraryCheck.parseStreamInfo(header) ?: return null
        return Found(track.sizeBytes, info, uri)
    }

    /**
     * Localiza cópias inferiores desta mesma música em qualquer pasta/raiz após salvar um novo FLAC:
     * - FLACs de qualidade inferior (ex.: 16-bit quando o novo é 24-bit Hi-Res)
     * - Arquivos MP3 antigos da mesma música
     * - Downloads antigos do YouTube Music (ExoDownloadService)
     */
    suspend fun findSupersededCopies(
        context: Context,
        title: String,
        artist: String,
        durationSec: Int?,
        album: String?,
        newFlacInfo: LibraryCheck.FlacInfo?,
        savedUri: Uri?,
    ): SupersededCopies {
        val app = context.applicationContext
        val catalog =
            runCatching {
                EntryPointAccessors.fromApplication(app, DownloadedTrackCatalogEntryPoint::class.java).downloadedTrackCatalog()
            }.getOrNull() ?: return SupersededCopies()
        val tracks = withTimeoutOrNull(CATALOG_WAIT_MS) { catalog.current() } ?: return SupersededCopies()
        val matches = tracks.findAll(title, artist, durationSec, album)
        val savedCanonical = savedUri?.let { LibraryCheck.canonicalMediaKey(it.toString()) }
        val lowerFlacs = ArrayList<Uri>()
        val mp3s = ArrayList<Uri>()
        val ytIds = LinkedHashSet<String>()
        for (track in matches) {
            track.youtubeId?.takeIf(String::isNotBlank)?.let(ytIds::add)
            val uri = track.uri ?: continue
            if (savedCanonical != null && LibraryCheck.canonicalMediaKey(uri.toString()) == savedCanonical) continue
            when {
                track.codec.equals("mp3", ignoreCase = true) -> mp3s += uri
                track.codec.equals("flac", ignoreCase = true) && newFlacInfo != null -> {
                    val header =
                        DownloadStorage.readHeader(
                            AudioEntry(track.title, track.sizeBytes, uri) { app.contentResolver.openInputStream(uri) },
                        )
                    val existingInfo = LibraryCheck.parseStreamInfo(header)
                    val isStrictlyBetter =
                        existingInfo == null ||
                            newFlacInfo.bitsPerSample > existingInfo.bitsPerSample ||
                            (newFlacInfo.bitsPerSample == existingInfo.bitsPerSample && newFlacInfo.sampleRate > existingInfo.sampleRate)
                    if (isStrictlyBetter) lowerFlacs += uri
                }
            }
        }
        return SupersededCopies(
            lowerFlacUris = lowerFlacs.distinctBy { LibraryCheck.canonicalMediaKey(it.toString()) },
            mp3Uris = mp3s.distinctBy { LibraryCheck.canonicalMediaKey(it.toString()) },
            youtubeIds = ytIds.toList(),
        )
    }

    fun refreshCatalog(context: Context) {
        runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, DownloadedTrackCatalogEntryPoint::class.java)
                .downloadedTrackCatalog()
                .refresh()
        }
    }

    /**
     * MP3 320 pedido: um FLAC íntegro (qualquer profundidade) ou um MP3 completo desta música em outro
     * álbum/raiz já basta. Devolve o tamanho e a extensão do arquivo encontrado.
     */
    suspend fun findForMp3(
        context: Context,
        title: String,
        artist: String,
        durationSec: Int?,
        album: String?,
    ): Pair<Long, String>? {
        findFlac(context, title, artist, durationSec, album)?.let { return it.bytes to "flac" }
        val app = context.applicationContext
        val catalog =
            runCatching {
                EntryPointAccessors.fromApplication(app, DownloadedTrackCatalogEntryPoint::class.java).downloadedTrackCatalog()
            }.getOrNull() ?: return null
        val tracks = withTimeoutOrNull(CATALOG_WAIT_MS) { catalog.current() } ?: return null
        val track =
            tracks.find(title, artist, durationSec, album) {
                it.codec == "mp3" && it.uri != null && it.sizeBytes >= LibraryCheck.MIN_AUDIO_BYTES
            } ?: return null
        return track.sizeBytes to "mp3"
    }

    /** O Qobuz já disse que não tem esta faixa melhor do que [bits]/[rate]. */
    fun rememberSourceQuality(
        context: Context,
        songId: String,
        bits: Int?,
        rate: Int?,
        title: String? = null,
        artist: String? = null,
    ) {
        if (bits == null || rate == null || bits <= 0 || rate <= 0) return
        val value = "$bits:$rate"
        val editor = prefs(context).edit()
        var changed = false
        if (songId.isNotBlank()) {
            editor.putString(songId, value)
            changed = true
        }
        val identity = trackKey(title, artist)
        if (identity != null) {
            editor.putString(identity, value)
            changed = true
        }
        if (changed) editor.apply()
    }

    /** O arquivo existente já é o melhor que o Qobuz oferece para [songId] ou para a mesma faixa ([title]/[artist]). */
    fun sourceKnownNoBetter(
        context: Context,
        songId: String?,
        existing: LibraryCheck.FlacInfo?,
        title: String? = null,
        artist: String? = null,
    ): Boolean {
        if (existing == null) return false
        val p = prefs(context)
        val stored =
            songId?.takeIf(String::isNotBlank)?.let { p.getString(it, null) }
                ?: trackKey(title, artist)?.let { p.getString(it, null) }
                ?: return false
        val bits = stored.substringBefore(':').toIntOrNull()
        val rate = stored.substringAfter(':').toIntOrNull()
        return LibraryCheck.sourceIsNoBetter(existing, bits, rate)
    }

    private fun trackKey(title: String?, artist: String?): String? {
        if (title.isNullOrBlank() || artist.isNullOrBlank()) return null
        return LibraryCheck.trackIdentity(title, artist)?.let { "track:$it" }
    }

    /** Localiza arquivo local (FLAC ou MP3) para exibição em menus (incluindo resultados de busca sem duração/álbum). */
    suspend fun findLocalAudioForUi(
        context: Context,
        title: String,
        artist: String,
        durationSec: Int?,
        album: String?,
    ): DownloadedTrack? {
        val app = context.applicationContext
        val catalog =
            runCatching {
                EntryPointAccessors.fromApplication(app, DownloadedTrackCatalogEntryPoint::class.java).downloadedTrackCatalog()
            }.getOrNull() ?: return null
        val tracks = withTimeoutOrNull(CATALOG_WAIT_MS) { catalog.current() } ?: return null
        return tracks.findBestByTitleAndArtist(
            title = title,
            artist = artist,
            durationSec = durationSec,
            album = album,
            accept = { it.uri != null },
        )
    }

    /** Verifica se já existe QUALQUER download equivalente (FLAC, MP3 ou YouTube) no catálogo do aparelho. */
    suspend fun hasAnyDownloadedTrack(
        context: Context,
        title: String,
        artist: String,
        durationSec: Int?,
        album: String?,
    ): Boolean {
        val app = context.applicationContext
        val catalog =
            runCatching {
                EntryPointAccessors.fromApplication(app, DownloadedTrackCatalogEntryPoint::class.java).downloadedTrackCatalog()
            }.getOrNull() ?: return false
        val tracks = withTimeoutOrNull(CATALOG_WAIT_MS) { catalog.current() } ?: return false
        return tracks.find(title, artist, durationSec, album) != null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
