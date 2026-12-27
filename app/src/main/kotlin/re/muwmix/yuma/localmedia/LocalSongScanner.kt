/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.localmedia

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import re.muwmix.yuma.R
import re.muwmix.yuma.constants.LocalSongsExcludedFoldersKey
import re.muwmix.yuma.constants.LocalSongsIncludedFoldersKey
import re.muwmix.yuma.constants.LocalSongsMinDurationSecondsKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.download.FlacReplacement
import re.muwmix.yuma.db.entities.AlbumArtistMap
import re.muwmix.yuma.db.entities.AlbumEntity
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongAlbumMap
import re.muwmix.yuma.db.entities.SongArtistMap
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.download.FlacMetadataWriter
import re.muwmix.yuma.download.LibraryCheck
import re.muwmix.yuma.lyrics.parsing.LrcParser
import re.muwmix.yuma.playback.resolvers.LOCAL_FILE_PLAYBACK_URL
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class LocalSongScanConfig(
    val minimumDurationSeconds: Int = 0,
    val includedFolders: Set<String> = emptySet(),
    val excludedFolders: Set<String> = emptySet(),
) {
    val sanitizedMinimumDurationSeconds: Int
        get() = minimumDurationSeconds.coerceAtLeast(0)

    val sanitizedIncludedFolders: Set<String>
        get() = deduplicateFolderEntries(includedFolders)

    val sanitizedExcludedFolders: Set<String>
        get() = deduplicateFolderEntries(excludedFolders)

    companion object {
        private val DuplicateSlashRegex = Regex("/+")

        fun normalizeFolderEntry(raw: String): String =
            raw
                .trim()
                .replace('\\', '/')
                .replace(DuplicateSlashRegex, "/")
                .trim('/')

        fun deduplicateFolderEntries(entries: Iterable<String>): Set<String> {
            val deduplicated = linkedMapOf<String, String>()
            entries.forEach { entry ->
                val normalized = normalizeFolderEntry(entry)
                if (normalized.isNotEmpty()) {
                    deduplicated.putIfAbsent(normalized.lowercase(Locale.ROOT), normalized)
                }
            }
            return deduplicated.values.toSet()
        }
    }
}

data class LocalSongScanSummary(
    val scannedSongs: Int,
    val removedSongs: Int,
)

@Singleton
class LocalSongScanner
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) {
        private val scanMutex = Mutex()

        @Volatile
        private var lastAutoScanAt = 0L
        private val _isScanning = MutableStateFlow(false)
        val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

        fun hasAudioPermission(): Boolean = hasAudioReadPermission(context)

        /**
         * Executa varredura usando as preferências salvas caso a permissão de áudio já esteja concedida.
         * Usado na recuperação automática pós-reinstalação e no pull-to-refresh da Biblioteca.
         */
        suspend fun scanIfPermitted(
            configOverride: LocalSongScanConfig? = null,
            force: Boolean = false,
        ): LocalSongScanSummary? {
            if (!hasAudioPermission() || _isScanning.value) return null
            // Biblioteca, Downloads e sincronização disparam a varredura automática quase juntas: uma basta.
            // O pull-to-refresh ([force]) sempre varre: o usuário pode ter acabado de apagar arquivos.
            val sinceLastAutoScan = android.os.SystemClock.elapsedRealtime() - lastAutoScanAt
            if (!force && configOverride == null && lastAutoScanAt > 0L && sinceLastAutoScan < AutoScanCoalesceMs) return null
            val config =
                configOverride ?: run {
                    val prefs = context.dataStore.data.first()
                    LocalSongScanConfig(
                        minimumDurationSeconds = prefs[LocalSongsMinDurationSecondsKey] ?: 0,
                        includedFolders = prefs[LocalSongsIncludedFoldersKey].orEmpty(),
                        excludedFolders = prefs[LocalSongsExcludedFoldersKey].orEmpty(),
                    )
                }
            return scanDevice(config).also {
                if (configOverride == null) lastAutoScanAt = android.os.SystemClock.elapsedRealtime()
            }
        }

        suspend fun scanDevice(scanConfig: LocalSongScanConfig = LocalSongScanConfig()): LocalSongScanSummary =
            scanMutex.withLock {
                _isScanning.value = true
                try {
                    withContext(Dispatchers.IO) {
                        // Pré-carrega faixas locais já indexadas fora da transação de escrita para varredura
                        // incremental: arquivos com mesma data/tamanho pulam releitura de disco, capa e letras.
                        val existingLocalIds = database.localSongIds()
                        val existingSongsPreload = loadSongs(existingLocalIds)
                        val mountedBefore = LocalFileEvidence.readableVolumes(context)
                        // Sem resposta do MediaStore não há varredura: a lista vazia não quer dizer aparelho vazio.
                        val snapshot =
                            queryTracks(scanConfig, existingSongsPreload)
                                ?: return@withContext LocalSongScanSummary(scannedSongs = 0, removedSongs = 0)
                        val scannedIdSet = snapshot.tracks.mapTo(HashSet(), LocalTrackRecord::id)
                        // Fora da varredura não é o mesmo que apagado: pode faltar a permissão ou o cartão SD.
                        val evidence = LocalFileEvidence.collect(context, mountedBefore)
                        val removedIds =
                            LocalFileRules.removableAfterScan(
                                missingFromScan = existingLocalIds.filterNot(scannedIdSet::contains),
                                reading = evidence.reading,
                                stateOf = evidence::stateOf,
                            )
                        evidence.rememberVolumes(dropMissing = false)
                        val changedTracks = snapshot.tracks.filterNot(LocalTrackRecord::unchanged)

                        // Nada mudou e nada foi removido: evita bloquear o SQLite e re-emitir todos os Flows do app.
                        if (removedIds.isEmpty() && changedTracks.isEmpty()) {
                            return@withContext LocalSongScanSummary(
                                scannedSongs = snapshot.tracks.size,
                                removedSongs = 0,
                            )
                        }

                        database.withTransaction {
                            removedIds.chunked(SqlBatchSize).forEach(::deleteSongsByIds)

                            val existingSongs = loadSongs(changedTracks.map(LocalTrackRecord::id))
                            val existingLyrics = loadLyrics(changedTracks.map(LocalTrackRecord::id))
                            val existingArtists = loadArtists(snapshot.artists.map(LocalArtistRecord::id))
                            val existingAlbums = loadAlbums(snapshot.albums.map(LocalAlbumRecord::id))

                            snapshot.artists.forEach { artist ->
                                val existingArtist = existingArtists[artist.id]
                                if (existingArtist == null || existingArtist.name != artist.name || !existingArtist.isLocal) {
                                    upsert(
                                        ArtistEntity(
                                            id = artist.id,
                                            name = artist.name,
                                            thumbnailUrl = existingArtist?.thumbnailUrl,
                                            channelId = null,
                                            lastUpdateTime = existingArtist?.lastUpdateTime ?: LocalDateTime.now(),
                                            bookmarkedAt = existingArtist?.bookmarkedAt,
                                            isLocal = true,
                                        ),
                                    )
                                }
                            }

                            val dirtyAlbumIds = ArrayList<String>()
                            snapshot.albums.forEach { album ->
                                val existingAlbum = existingAlbums[album.id]
                                val albumChanged =
                                    existingAlbum == null ||
                                        existingAlbum.title != album.title ||
                                        existingAlbum.songCount != album.songCount ||
                                        existingAlbum.duration != album.duration ||
                                        existingAlbum.thumbnailUrl != album.thumbnailUrl ||
                                        existingAlbum.year != (album.year ?: existingAlbum.year) ||
                                        !existingAlbum.isLocal
                                if (albumChanged) {
                                    dirtyAlbumIds += album.id
                                    upsert(
                                        AlbumEntity(
                                            id = album.id,
                                            playlistId = null,
                                            title = album.title,
                                            year = album.year ?: existingAlbum?.year,
                                            thumbnailUrl = album.thumbnailUrl,
                                            themeColor = existingAlbum?.themeColor,
                                            songCount = album.songCount,
                                            duration = album.duration,
                                            explicit = false,
                                            lastUpdateTime = LocalDateTime.now(),
                                            bookmarkedAt = existingAlbum?.bookmarkedAt,
                                            likedDate = existingAlbum?.likedDate,
                                            inLibrary = existingAlbum?.inLibrary,
                                            isLocal = true,
                                        ),
                                    )
                                }
                            }

                            if (dirtyAlbumIds.isNotEmpty()) {
                                dirtyAlbumIds
                                    .distinct()
                                    .chunked(SqlBatchSize)
                                    .forEach(::deleteAlbumArtistMapsByAlbumIds)
                                val dirtyAlbumSet = dirtyAlbumIds.toHashSet()
                                snapshot.albums
                                    .filter { it.id in dirtyAlbumSet }
                                    .forEach { album ->
                                        album.artistIds.forEachIndexed { index, artistId ->
                                            insert(
                                                AlbumArtistMap(
                                                    albumId = album.id,
                                                    artistId = artistId,
                                                    order = index,
                                                ),
                                            )
                                        }
                                    }
                            }

                            changedTracks.forEach { track ->
                                val existingSong = existingSongs[track.id]?.song
                                val fallbackTimestamp = track.dateModified ?: LocalDateTime.now()
                                val resolvedInLibrary = existingSong?.inLibrary ?: fallbackTimestamp
                                val resolvedDateDownload =
                                    existingSong?.dateDownload
                                        ?: if (track.isZeroPlayerDownloadFolder) fallbackTimestamp else null
                                upsert(
                                    SongEntity(
                                        id = track.id,
                                        title = track.title,
                                        duration = track.durationSeconds,
                                        thumbnailUrl = track.thumbnailUrl,
                                        albumId = track.albumId,
                                        albumName = track.albumName,
                                        explicit = existingSong?.explicit ?: false,
                                        year = track.year ?: existingSong?.year,
                                        date = existingSong?.date,
                                        dateModified = track.dateModified ?: existingSong?.dateModified,
                                        liked = existingSong?.liked ?: false,
                                        likedDate = existingSong?.likedDate,
                                        totalPlayTime = existingSong?.totalPlayTime ?: 0L,
                                        inLibrary = resolvedInLibrary,
                                        dateDownload = resolvedDateDownload,
                                        isLocal = true,
                                    ),
                                )
                                upsert(
                                    FormatEntity(
                                        id = track.id,
                                        itag = -1,
                                        mimeType = track.mimeType,
                                        codecs = track.codecs,
                                        bitrate = track.bitrate,
                                        sampleRate = track.sampleRate,
                                        contentLength = track.sizeBytes,
                                        loudnessDb = null,
                                        perceptualLoudnessDb = null,
                                        playbackUrl = LOCAL_FILE_PLAYBACK_URL,
                                        bitsPerSample = track.bitsPerSample,
                                    ),
                                )
                                deleteSongArtistMaps(track.id)
                                track.artists.forEachIndexed { index, artist ->
                                    insert(
                                        SongArtistMap(
                                            songId = track.id,
                                            artistId = artist.id,
                                            position = index,
                                        ),
                                    )
                                }
                                deleteSongAlbumMaps(track.id)
                                track.albumId?.let { albumId ->
                                    insert(
                                        SongAlbumMap(
                                            songId = track.id,
                                            albumId = albumId,
                                            index = 0,
                                        ),
                                    )
                                }
                                updateEmbeddedLyrics(track, existingLyrics[track.id])
                            }

                            if (removedIds.isNotEmpty() || dirtyAlbumIds.isNotEmpty()) {
                                pruneLocalAlbums()
                                pruneLocalArtists()
                                pruneFormats()
                                prunePlayCounts()
                            }

                            LocalSongScanSummary(
                                scannedSongs = snapshot.tracks.size,
                                removedSongs = removedIds.size,
                            )
                        }
                    }
                } finally {
                    _isScanning.value = false
                }
            }

        private suspend fun loadSongs(ids: List<String>): Map<String, Song> =
            ids
                .chunked(SqlBatchSize)
                .flatMap { chunk -> database.getSongsByIds(chunk) }
                .associateBy { item -> item.song.id }

        private suspend fun loadLyrics(ids: List<String>): Map<String, LyricsEntity> =
            ids
                .chunked(SqlBatchSize)
                .flatMap { chunk -> database.getLyricsByIds(chunk) }
                .associateBy { item -> item.id }

        private suspend fun loadArtists(ids: List<String>): Map<String, ArtistEntity> =
            ids
                .distinct()
                .chunked(SqlBatchSize)
                .flatMap { chunk -> database.getArtistEntitiesByIds(chunk) }
                .associateBy { item -> item.id }

        private suspend fun loadAlbums(ids: List<String>): Map<String, AlbumEntity> =
            ids
                .distinct()
                .chunked(SqlBatchSize)
                .flatMap { chunk -> database.getAlbumEntitiesByIds(chunk) }
                .associateBy { item -> item.id }

        /** null quando o MediaStore não respondeu. */
        @Suppress("DEPRECATION")
        private fun queryTracks(
            scanConfig: LocalSongScanConfig,
            existingSongsById: Map<String, Song> = emptyMap(),
        ): LocalScanSnapshot? {
            val sanitizedMinimumDurationMs = scanConfig.sanitizedMinimumDurationSeconds.toLong() * 1000L
            val sanitizedIncludedFolders =
                scanConfig.sanitizedIncludedFolders
                    .map { it.lowercase(Locale.ROOT) }
                    .toSet()
            val sanitizedExcludedFolders =
                scanConfig.sanitizedExcludedFolders
                    .map { it.lowercase(Locale.ROOT) }
                    .toSet()
            val projection =
                buildList {
                    add(MediaStore.Audio.Media._ID)
                    add(MediaStore.Audio.Media.TITLE)
                    add(MediaStore.Audio.Media.DISPLAY_NAME)
                    add(MediaStore.Audio.Media.ARTIST)
                    add(MediaStore.Audio.Media.ARTIST_ID)
                    add(MediaStore.Audio.Media.ALBUM)
                    add(MediaStore.Audio.Media.ALBUM_ID)
                    add(MediaStore.Audio.Media.DURATION)
                    add(MediaStore.Audio.Media.YEAR)
                    add(MediaStore.Audio.Media.DATE_MODIFIED)
                    add(MediaStore.Audio.Media.SIZE)
                    add(MediaStore.Audio.Media.MIME_TYPE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        add(MediaStore.Audio.Media.BITRATE)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add(MediaStore.MediaColumns.RELATIVE_PATH)
                    } else {
                        add(MediaStore.MediaColumns.DATA)
                    }
                }.toTypedArray()
            val selection =
                buildList {
                    add("${MediaStore.Audio.Media.SIZE} > 0")
                    if (sanitizedMinimumDurationMs > 0L) {
                        add("${MediaStore.Audio.Media.DURATION} >= $sanitizedMinimumDurationMs")
                    } else {
                        // Permite FLACs/áudios recém-gravados cuja duração ainda esteja 0 no MediaStore (>= 64 KB),
                        // mantendo a contagem de "Arquivos locais" alinhada a "Downloads".
                        add("(${MediaStore.Audio.Media.DURATION} > 0 OR ${MediaStore.Audio.Media.SIZE} >= 65536)")
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add("${MediaStore.MediaColumns.IS_PENDING} = 0")
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        add("is_trashed = 0")
                    }
                }.joinToString(" AND ")

            val unknownArtist = context.getString(R.string.unknown_artist)
            val unknownTitle = context.getString(R.string.unknown)
            val tracks = mutableListOf<LocalTrackRecord>()
            val retainedArtworkFileNames = linkedSetOf<String>()
            val existingArtworkFiles = localArtworkDirectory().list()?.toHashSet() ?: emptySet()
            val embeddedLyricsExtractor = EmbeddedLyricsExtractor(context.contentResolver)
            context.contentResolver
                .query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    null,
                    "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC, ${MediaStore.Audio.Media._ID} ASC",
                )?.use { cursor ->
                    val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val displayNameIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                    val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val artistIdIndex = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST_ID)
                    val albumIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdIndex = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                    val durationIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val yearIndex = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)
                    val dateModifiedIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                    val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val mimeTypeIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                    val bitrateIndex =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                        } else {
                            -1
                        }
                    val relativePathIndex = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    val dataPathIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)

                    while (cursor.moveToNext()) {
                        val mediaId = cursor.getLong(idIndex)
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                        val trackId = contentUri.toString()
                        val normalizedFolderPath =
                            resolveNormalizedFolderPath(
                                relativePath = cursor.getStringOrNull(relativePathIndex),
                                absolutePath = cursor.getStringOrNull(dataPathIndex),
                            )
                        if (!shouldIncludeFolder(normalizedFolderPath, sanitizedIncludedFolders)) {
                            continue
                        }
                        if (shouldExcludeFolder(normalizedFolderPath, sanitizedExcludedFolders)) {
                            continue
                        }
                        if (sanitizedIncludedFolders.isEmpty() && isDefaultNoiseFolder(normalizedFolderPath)) {
                            continue
                        }
                        if (normalizedFolderPath?.contains("_revisar (zero player)") == true) {
                            continue
                        }
                        val displayName = cursor.getString(displayNameIndex)
                        // Arquivo de um download que está sendo gravado ou trocado agora: ainda não é uma música.
                        if (displayName != null && FlacReplacement.isTemporary(displayName)) continue
                        val rawMimeType = cursor.getString(mimeTypeIndex)?.takeIf(String::isNotBlank) ?: "audio/*"
                        if (!SupportedLocalAudio.isSupported(displayName, rawMimeType)) {
                            continue
                        }
                        val isFlacCandidate =
                            displayName?.endsWith(".flac", ignoreCase = true) == true ||
                                rawMimeType.contains("flac", ignoreCase = true)
                        val artistValue = normalizeArtistName(cursor.getString(artistIndex), unknownArtist)
                        val splitArtists = splitArtistNames(artistValue).ifEmpty { listOf(unknownArtist) }
                        val mediaStoreArtistId = cursor.getLongOrNull(artistIdIndex)
                        val artists =
                            splitArtists.mapIndexed { index, name ->
                                LocalArtistRecord(
                                    id = buildArtistId(mediaStoreArtistId, name, index, splitArtists.size),
                                    name = name,
                                )
                            }
                        val mediaStoreAlbumId = cursor.getLongOrNull(albumIdIndex)
                        val albumName = normalizeAlbumName(cursor.getString(albumIndex))
                        val albumId =
                            albumName?.let {
                                buildAlbumId(
                                    mediaStoreAlbumId = mediaStoreAlbumId,
                                    albumName = it,
                                    primaryArtistId = artists.firstOrNull()?.id,
                                )
                            }
                        val title =
                            normalizeTitle(
                                title = cursor.getString(titleIndex),
                                displayName = displayName,
                                fallback = unknownTitle,
                            )
                        val dateModifiedSeconds = cursor.getLong(dateModifiedIndex)
                        val dateModified =
                            dateModifiedSeconds
                                .takeIf { it > 0L }
                                ?.let { LocalDateTime.ofInstant(Instant.ofEpochSecond(it), ZoneId.systemDefault()) }
                        val sizeBytes = cursor.getLong(sizeIndex).coerceAtLeast(0L)
                        val cursorDurationSeconds =
                            (cursor.getLong(durationIndex).coerceAtLeast(0L) / 1000L)
                                .coerceAtMost(Int.MAX_VALUE.toLong())
                                .toInt()
                        val year = cursor.getIntOrNull(yearIndex)?.takeIf { it > 0 }
                        val isDownloadFolder = isZeroPlayerDownloadFolder(normalizedFolderPath)

                        val artworkKey = stableHash("$contentUri|$dateModifiedSeconds|$sizeBytes")
                        val cachedArtworkName =
                            ArtworkExtensions.firstNotNullOfOrNull { ext ->
                                "$artworkKey.$ext".takeIf { it in existingArtworkFiles }
                            }
                        val noArtworkName = "$artworkKey.$NoArtworkExtension"
                        val artworkAlreadyCached = cachedArtworkName != null || noArtworkName in existingArtworkFiles
                        if (cachedArtworkName != null) {
                            retainedArtworkFileNames += cachedArtworkName
                        } else if (noArtworkName in existingArtworkFiles) {
                            retainedArtworkFileNames += noArtworkName
                        }

                        // Caminho rápido incremental: arquivo inalterado já no Room pula 100% de leitura de disco.
                        val existing = existingSongsById[trackId]
                        val existingSong = existing?.song
                        val existingFormat = existing?.format
                        val expectedDownloadFlagSatisfied = !isDownloadFolder || existingSong?.dateDownload != null
                        val sameArtists =
                            existing != null &&
                                existing.artists.size == artists.size &&
                                existing.artists.indices.all { idx ->
                                    existing.artists[idx].id == artists[idx].id && existing.artists[idx].name == artists[idx].name
                                }
                        val canSkipFileIo =
                            existingSong != null &&
                                existingFormat != null &&
                                existingSong.dateModified == dateModified &&
                                existingFormat.contentLength == sizeBytes &&
                                existingFormat.playbackUrl == LOCAL_FILE_PLAYBACK_URL &&
                                (!isFlacCandidate || (existingFormat.bitsPerSample != null && existingFormat.sampleRate != null)) &&
                                (existingSong.duration > 0 || cursorDurationSeconds > 0) &&
                                artworkAlreadyCached

                        if (canSkipFileIo) {
                            val reusedThumbnail =
                                cachedArtworkName?.let { fileName ->
                                    runCatching {
                                        FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.FileProvider",
                                            File(localArtworkDirectory(), fileName),
                                        ).toString()
                                    }.getOrNull()
                                } ?: mediaStoreAlbumId
                                    ?.takeIf { !albumName.isNullOrBlank() && it > 0L }
                                    ?.let { ContentUris.withAppendedId(AlbumArtUri, it).toString() }
                            val reusedDuration = cursorDurationSeconds.takeIf { it > 0 } ?: existingSong.duration
                            val metadataUnchanged =
                                existingSong.title == title &&
                                    existingSong.albumId == albumId &&
                                    existingSong.albumName == albumName &&
                                    existingSong.duration == reusedDuration &&
                                    existingSong.thumbnailUrl == reusedThumbnail &&
                                    expectedDownloadFlagSatisfied &&
                                    sameArtists
                            tracks +=
                                LocalTrackRecord(
                                    id = trackId,
                                    title = title,
                                    artists = artists,
                                    albumId = albumId,
                                    albumName = albumName,
                                    durationSeconds = reusedDuration,
                                    year = year ?: existingSong.year,
                                    dateModified = dateModified,
                                    sizeBytes = sizeBytes,
                                    bitrate = existingFormat.bitrate,
                                    mimeType = existingFormat.mimeType,
                                    codecs = existingFormat.codecs,
                                    sampleRate = existingFormat.sampleRate,
                                    bitsPerSample = existingFormat.bitsPerSample,
                                    isZeroPlayerDownloadFolder = isDownloadFolder,
                                    thumbnailUrl = reusedThumbnail,
                                    embeddedLyrics = null,
                                    unchanged = metadataUnchanged,
                                )
                            continue
                        }

                        // Novo/alterado: para FLAC, lê cabeçalho + letras + capa em 1 única passagem Kotlin puro (sem MediaMetadataRetriever).
                        val flacScan =
                            if (isFlacCandidate) {
                                runCatching {
                                    context.contentResolver.openInputStream(contentUri)?.buffered()?.use { stream ->
                                        FlacMetadataWriter.readScanMetadata(stream, extractPicture = !artworkAlreadyCached)
                                    }
                                }.getOrNull()
                            } else {
                                null
                            }
                        val flacInfo = flacScan?.streamInfo
                        val mimeType =
                            when {
                                flacInfo != null || isFlacCandidate -> "audio/flac"
                                else -> rawMimeType
                            }
                        val codecs =
                            when {
                                flacInfo != null || isFlacCandidate -> "flac"
                                displayName?.endsWith(".mp3", ignoreCase = true) == true -> "mp3"
                                displayName?.endsWith(".opus", ignoreCase = true) == true -> "opus"
                                displayName?.endsWith(".m4a", ignoreCase = true) == true -> "aac"
                                displayName?.endsWith(".wav", ignoreCase = true) == true -> "wav"
                                displayName?.endsWith(".ogg", ignoreCase = true) == true -> "ogg"
                                else -> ""
                            }
                        val thumbnailUrl =
                            if (isFlacCandidate && flacScan != null) {
                                resolveFlacThumbnailFromBytes(
                                    artworkKey = artworkKey,
                                    cachedArtworkName = cachedArtworkName,
                                    artworkAlreadyCached = artworkAlreadyCached,
                                    pictureBytes = flacScan.pictureBytes,
                                    albumName = albumName,
                                    mediaStoreAlbumId = mediaStoreAlbumId,
                                    retainedArtworkFileNames = retainedArtworkFileNames,
                                )
                            } else {
                                resolveTrackThumbnail(
                                    contentUri = contentUri,
                                    albumName = albumName,
                                    mediaStoreAlbumId = mediaStoreAlbumId,
                                    dateModifiedSeconds = dateModifiedSeconds,
                                    sizeBytes = sizeBytes,
                                    retainedArtworkFileNames = retainedArtworkFileNames,
                                )
                            }
                        val embeddedLyrics =
                            (if (isFlacCandidate && flacScan != null) {
                                flacScan.lyrics
                            } else {
                                embeddedLyricsExtractor.extract(
                                    contentUri = contentUri,
                                    displayName = displayName,
                                    mimeType = mimeType,
                                )
                            })?.let(LrcParser::lyricsOrNotFound)
                                ?.takeIf { lyrics -> lyrics != LyricsEntity.LYRICS_NOT_FOUND }
                        val durationSeconds =
                            when {
                                cursorDurationSeconds > 0 -> cursorDurationSeconds
                                flacInfo != null && flacInfo.seconds > 0.0 -> (flacInfo.seconds + 0.5).toInt()
                                else -> 0
                            }
                        val mediaStoreBitrate = cursor.getIntOrNull(bitrateIndex) ?: 0
                        val bitrate =
                            when {
                                mediaStoreBitrate > 0 -> mediaStoreBitrate
                                sizeBytes > 0L && durationSeconds > 0 -> ((sizeBytes * 8L) / durationSeconds).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                                else -> 0
                            }
                        tracks +=
                            LocalTrackRecord(
                                id = trackId,
                                title = title,
                                artists = artists,
                                albumId = albumId,
                                albumName = albumName,
                                durationSeconds = durationSeconds,
                                year = year,
                                dateModified = dateModified,
                                sizeBytes = sizeBytes,
                                bitrate = bitrate,
                                mimeType = mimeType,
                                codecs = codecs,
                                sampleRate = flacInfo?.sampleRate,
                                bitsPerSample = flacInfo?.bitsPerSample,
                                isZeroPlayerDownloadFolder = isDownloadFolder,
                                thumbnailUrl = thumbnailUrl,
                                embeddedLyrics = embeddedLyrics,
                                unchanged = false,
                            )
                    }
                } ?: return null
            pruneUnusedArtworkFiles(retainedArtworkFileNames)

            val albums =
                tracks
                    .filter { !it.albumId.isNullOrBlank() && !it.albumName.isNullOrBlank() }
                    .groupBy { it.albumId!! }
                    .map { (albumId, albumTracks) ->
                        LocalAlbumRecord(
                            id = albumId,
                            title = albumTracks.first().albumName.orEmpty(),
                            year = albumTracks.mapNotNull(LocalTrackRecord::year).maxOrNull(),
                            thumbnailUrl = albumTracks.mapNotNull(LocalTrackRecord::thumbnailUrl).firstOrNull(),
                            songCount = albumTracks.size,
                            duration = albumTracks.sumOf(LocalTrackRecord::durationSeconds),
                            artistIds = albumTracks.flatMap { track -> track.artists.map(LocalArtistRecord::id) }.distinct(),
                        )
                    }

            return LocalScanSnapshot(
                tracks = tracks,
                artists = tracks.flatMap(LocalTrackRecord::artists).distinctBy(LocalArtistRecord::id),
                albums = albums,
            )
        }

        private fun resolveFlacThumbnailFromBytes(
            artworkKey: String,
            cachedArtworkName: String?,
            artworkAlreadyCached: Boolean,
            pictureBytes: ByteArray?,
            albumName: String?,
            mediaStoreAlbumId: Long?,
            retainedArtworkFileNames: MutableSet<String>,
        ): String? {
            val artworkDirectory = localArtworkDirectory()
            val embeddedUri =
                if (cachedArtworkName != null) {
                    retainedArtworkFileNames += cachedArtworkName
                    runCatching {
                        FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", File(artworkDirectory, cachedArtworkName)).toString()
                    }.getOrNull()
                } else if (artworkAlreadyCached) {
                    null
                } else {
                    val extension = pictureBytes?.imageExtension()
                    if (pictureBytes != null && extension != null) {
                        val fileName = "$artworkKey.$extension"
                        val artworkFile = File(artworkDirectory, fileName)
                        retainedArtworkFileNames += fileName
                        runCatching {
                            if (!artworkFile.exists() || artworkFile.length() != pictureBytes.size.toLong()) {
                                artworkDirectory.mkdirs()
                                FileOutputStream(artworkFile).use { it.write(pictureBytes) }
                            }
                            FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", artworkFile).toString()
                        }.getOrNull()
                    } else {
                        val noArtworkMarker = File(artworkDirectory, "$artworkKey.$NoArtworkExtension")
                        retainedArtworkFileNames += noArtworkMarker.name
                        runCatching {
                            artworkDirectory.mkdirs()
                            noArtworkMarker.createNewFile()
                        }
                        null
                    }
                }
            return embeddedUri ?: mediaStoreAlbumId
                ?.takeIf { !albumName.isNullOrBlank() && it > 0L }
                ?.let { ContentUris.withAppendedId(AlbumArtUri, it).toString() }
        }

        private fun normalizeTitle(
            title: String?,
            displayName: String?,
            fallback: String,
        ): String =
            title?.trim()?.takeIf { it.isNotBlank() }
                ?: displayName?.substringBeforeLast('.')?.trim()?.takeIf { it.isNotBlank() }
                ?: fallback

        private fun resolveTrackThumbnail(
            contentUri: Uri,
            albumName: String?,
            mediaStoreAlbumId: Long?,
            dateModifiedSeconds: Long,
            sizeBytes: Long,
            retainedArtworkFileNames: MutableSet<String>,
        ): String? =
            extractEmbeddedArtwork(
                contentUri = contentUri,
                dateModifiedSeconds = dateModifiedSeconds,
                sizeBytes = sizeBytes,
                retainedArtworkFileNames = retainedArtworkFileNames,
            ) ?: mediaStoreAlbumId
                ?.takeIf { !albumName.isNullOrBlank() }
                ?.takeIf { it > 0L }
                ?.let { ContentUris.withAppendedId(AlbumArtUri, it).toString() }

        private fun extractEmbeddedArtwork(
            contentUri: Uri,
            dateModifiedSeconds: Long,
            sizeBytes: Long,
            retainedArtworkFileNames: MutableSet<String>,
        ): String? {
            // Arquivo sem mudança desde a última varredura: reaproveita a capa já extraída (ou o registro de
            // que ele não tem capa) sem abrir o MediaMetadataRetriever de novo para cada uma das ~1.700 faixas.
            val artworkKey = stableHash("$contentUri|$dateModifiedSeconds|$sizeBytes")
            val cachedArtwork =
                ArtworkExtensions.firstNotNullOfOrNull { ext ->
                    File(localArtworkDirectory(), "$artworkKey.$ext").takeIf { it.isFile && it.length() > 0L }
                }
            if (cachedArtwork != null) {
                retainedArtworkFileNames += cachedArtwork.name
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", cachedArtwork).toString()
                }.getOrNull()
            }
            val noArtworkMarker = File(localArtworkDirectory(), "$artworkKey.$NoArtworkExtension")
            if (noArtworkMarker.isFile) {
                retainedArtworkFileNames += noArtworkMarker.name
                return null
            }
            fun rememberNoArtwork(): String? {
                retainedArtworkFileNames += noArtworkMarker.name
                runCatching {
                    localArtworkDirectory().mkdirs()
                    noArtworkMarker.createNewFile()
                }
                return null
            }
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, contentUri)
                val artworkBytes = retriever.embeddedPicture ?: return rememberNoArtwork()
                val extension = artworkBytes.imageExtension() ?: return rememberNoArtwork()
                val fileName = "$artworkKey.$extension"
                val artworkDirectory = localArtworkDirectory()
                val artworkFile = File(artworkDirectory, fileName)
                retainedArtworkFileNames += fileName
                if (!artworkFile.exists() || artworkFile.length() != artworkBytes.size.toLong()) {
                    artworkDirectory.mkdirs()
                    FileOutputStream(artworkFile).use { outputStream ->
                        outputStream.write(artworkBytes)
                    }
                }
                FileProvider
                    .getUriForFile(
                        context,
                        "${context.packageName}.FileProvider",
                        artworkFile,
                    ).toString()
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                Timber.tag(LogTag).w(error, "Failed to extract embedded artwork for %s", contentUri)
                rememberNoArtwork()
            } finally {
                runCatching { retriever.release() }
                    .onFailure { error -> Timber.tag(LogTag).w(error, "Failed to release artwork retriever") }
            }
        }

        private fun updateEmbeddedLyrics(
            track: LocalTrackRecord,
            existingLyrics: LyricsEntity?,
        ) {
            val embeddedLyrics = track.embeddedLyrics
            if (embeddedLyrics != null) {
                // Letra sincronizada já salva não é trocada pela tag sem tempos do arquivo: com ela a
                // tela acendia todas as linhas, como se a música inteira já tivesse sido lida.
                val keepsSyncedSaved = existingLyrics != null &&
                    existingLyrics.source != LyricsEntity.Source.EMBEDDED.value &&
                    existingLyrics.lyrics != LyricsEntity.LYRICS_NOT_FOUND &&
                    (
                        (isTimedLyrics(existingLyrics.lyrics) && !isTimedLyrics(embeddedLyrics)) ||
                            // Letra palavra por palavra já buscada não volta a ser a do arquivo só por linha.
                            (LrcParser.hasWordSyncedLyrics(existingLyrics.lyrics) && !LrcParser.hasWordSyncedLyrics(embeddedLyrics))
                        )
                if (!keepsSyncedSaved && (existingLyrics == null || existingLyrics.hasGenericSource())) {
                    database.upsert(
                        LyricsEntity(
                            id = track.id,
                            lyrics = embeddedLyrics,
                            source = LyricsEntity.Source.EMBEDDED.value,
                        ),
                    )
                }
                return
            }

            if (existingLyrics?.source == LyricsEntity.Source.EMBEDDED.value) {
                database.delete(existingLyrics)
            }
        }

        private fun isTimedLyrics(lyrics: String): Boolean =
            LrcParser.isLineSyncedLrc(lyrics) || LrcParser.isTtml(lyrics)

        private fun pruneUnusedArtworkFiles(retainedArtworkFileNames: Set<String>) {
            val artworkDirectory = localArtworkDirectory()
            if (!artworkDirectory.exists()) return
            artworkDirectory
                .listFiles()
                ?.filter { file -> file.isFile && file.name !in retainedArtworkFileNames }
                ?.forEach { file ->
                    if (!file.delete()) {
                        Timber.tag(LogTag).w("Failed to delete stale local artwork: %s", file.name)
                    }
                }
        }

        private fun localArtworkDirectory(): File = File(context.filesDir, LocalArtworkDirectoryName)

        private fun ByteArray.imageExtension(): String? =
            when {
                size >= 3 &&
                    this[0] == 0xFF.toByte() &&
                    this[1] == 0xD8.toByte() &&
                    this[2] == 0xFF.toByte() -> "jpg"

                size >= 8 &&
                    this[0] == 0x89.toByte() &&
                    this[1] == 0x50.toByte() &&
                    this[2] == 0x4E.toByte() &&
                    this[3] == 0x47.toByte() &&
                    this[4] == 0x0D.toByte() &&
                    this[5] == 0x0A.toByte() &&
                    this[6] == 0x1A.toByte() &&
                    this[7] == 0x0A.toByte() -> "png"

                size >= 12 &&
                    this[0] == 0x52.toByte() &&
                    this[1] == 0x49.toByte() &&
                    this[2] == 0x46.toByte() &&
                    this[3] == 0x46.toByte() &&
                    this[8] == 0x57.toByte() &&
                    this[9] == 0x45.toByte() &&
                    this[10] == 0x42.toByte() &&
                    this[11] == 0x50.toByte() -> "webp"

                else -> null
            }

        private fun normalizeArtistName(
            rawArtist: String?,
            fallback: String,
        ): String {
            val normalized = rawArtist?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
            return normalized ?: fallback
        }

        private fun normalizeAlbumName(rawAlbum: String?): String? =
            rawAlbum?.trim()?.takeIf {
                it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true)
            }

        private fun splitArtistNames(rawArtist: String): List<String> =
            rawArtist
                .split(ArtistSeparators)
                .map(String::trim)
                .filter(String::isNotBlank)
                .ifEmpty { listOf(rawArtist) }

        private fun buildArtistId(
            mediaStoreArtistId: Long?,
            artistName: String,
            index: Int,
            totalArtists: Int,
        ): String {
            val stableId = mediaStoreArtistId?.takeIf { it > 0L }
            return if (stableId != null && totalArtists == 1) {
                "LOCAL_ARTIST_$stableId"
            } else {
                "LOCAL_ARTIST_${stableHash("$artistName|$index")}"
            }
        }

        private fun buildAlbumId(
            mediaStoreAlbumId: Long?,
            albumName: String,
            primaryArtistId: String?,
        ): String {
            val stableId = mediaStoreAlbumId?.takeIf { it > 0L }
            return if (stableId != null) {
                "LOCAL_ALBUM_$stableId"
            } else {
                "LOCAL_ALBUM_${stableHash("$albumName|$primaryArtistId")}"
            }
        }

        private fun stableHash(source: String): String =
            UUID
                .nameUUIDFromBytes(source.toByteArray(StandardCharsets.UTF_8))
                .toString()
                .replace("-", "")

        private fun resolveNormalizedFolderPath(
            relativePath: String?,
            absolutePath: String?,
        ): String? {
            val relativeFolder = LocalSongScanConfig.normalizeFolderEntry(relativePath.orEmpty())
            if (relativeFolder.isNotEmpty()) {
                return relativeFolder.lowercase(Locale.ROOT)
            }

            val absoluteFolder =
                absolutePath
                    ?.replace('\\', '/')
                    ?.substringBeforeLast('/', missingDelimiterValue = "")
                    .orEmpty()
            val normalizedAbsoluteFolder = LocalSongScanConfig.normalizeFolderEntry(absoluteFolder)
            return normalizedAbsoluteFolder.takeIf(String::isNotEmpty)?.lowercase(Locale.ROOT)
        }

        private fun isDefaultNoiseFolder(folderPath: String?): Boolean {
            if (folderPath.isNullOrEmpty()) return false
            val segments = folderPath.split('/')
            return segments.any { seg -> seg in DefaultNoiseFolderSegments } ||
                DefaultNoiseFolderPrefixes.any { prefix ->
                    folderPath == prefix || folderPath.startsWith("$prefix/") || folderPath.contains("/$prefix/")
                }
        }

        private fun isZeroPlayerDownloadFolder(folderPath: String?): Boolean {
            if (folderPath.isNullOrEmpty()) return false
            return ZeroPlayerDownloadFolders.any { folder ->
                folderPath == folder || folderPath.startsWith("$folder/")
            }
        }

        private fun shouldIncludeFolder(
            folderPath: String?,
            includedFolders: Set<String>,
        ): Boolean {
            if (includedFolders.isEmpty()) return true
            return matchesFolderEntry(folderPath, includedFolders)
        }

        private fun shouldExcludeFolder(
            folderPath: String?,
            excludedFolders: Set<String>,
        ): Boolean {
            if (excludedFolders.isEmpty()) return false
            return matchesFolderEntry(folderPath, excludedFolders)
        }

        private fun matchesFolderEntry(
            folderPath: String?,
            folders: Set<String>,
        ): Boolean {
            if (folderPath.isNullOrEmpty()) return false
            return folders.any { folder ->
                folderPath == folder ||
                    folderPath.startsWith("$folder/") ||
                    folderPath.endsWith("/$folder") ||
                    folderPath.contains("/$folder/")
            }
        }

        private fun android.database.Cursor.getLongOrNull(columnIndex: Int): Long? =
            if (columnIndex >= 0 && !isNull(columnIndex)) getLong(columnIndex) else null

        private fun android.database.Cursor.getIntOrNull(columnIndex: Int): Int? =
            if (columnIndex >= 0 && !isNull(columnIndex)) getInt(columnIndex) else null

        private fun android.database.Cursor.getStringOrNull(columnIndex: Int): String? =
            if (columnIndex >= 0 && !isNull(columnIndex)) getString(columnIndex) else null

        private data class LocalScanSnapshot(
            val tracks: List<LocalTrackRecord>,
            val artists: List<LocalArtistRecord>,
            val albums: List<LocalAlbumRecord>,
        )

        private data class LocalTrackRecord(
            val id: String,
            val title: String,
            val artists: List<LocalArtistRecord>,
            val albumId: String?,
            val albumName: String?,
            val durationSeconds: Int,
            val year: Int?,
            val dateModified: LocalDateTime?,
            val sizeBytes: Long,
            val bitrate: Int,
            val mimeType: String,
            val codecs: String,
            val sampleRate: Int?,
            val bitsPerSample: Int?,
            val isZeroPlayerDownloadFolder: Boolean,
            val thumbnailUrl: String?,
            val embeddedLyrics: String?,
            val unchanged: Boolean = false,
        )

        private data class LocalArtistRecord(
            val id: String,
            val name: String,
        )

        private data class LocalAlbumRecord(
            val id: String,
            val title: String,
            val year: Int?,
            val thumbnailUrl: String?,
            val songCount: Int,
            val duration: Int,
            val artistIds: List<String>,
        )

        internal companion object {
            val AlbumArtUri: Uri = Uri.parse("content://media/external/audio/albumart")
            val ArtistSeparators = Regex("[,;/&]")
            const val LocalArtworkDirectoryName = "local_music_artwork"
            val ArtworkExtensions = listOf("jpg", "png", "webp")
            const val NoArtworkExtension = "none"
            const val AutoScanCoalesceMs = 60_000L
            const val LogTag = "LocalSongScanner"
            const val SqlBatchSize = 900
            val DefaultNoiseFolderSegments =
                setOf(
                    "whatsapp audio",
                    "whatsapp voice notes",
                    "telegram audio",
                    "recordings",
                    "voice recorder",
                    "call",
                    "calls",
                    "alarms",
                    "notifications",
                    "ringtones",
                )
            val DefaultNoiseFolderPrefixes =
                listOf(
                    "android/media/com.whatsapp",
                    "android/media/org.telegram",
                )
            val ZeroPlayerDownloadFolders =
                listOf(
                    "music/zeroplayer",
                    "music/yumaplayer",
                    "music/zeromusic",
                    "download/zeroplayer",
                    "download/música yuma",
                )
        }
    }
