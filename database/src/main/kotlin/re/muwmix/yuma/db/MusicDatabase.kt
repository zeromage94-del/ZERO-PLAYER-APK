/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.db

import android.annotation.SuppressLint
import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.core.content.contentValuesOf
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.DeleteTable
import androidx.room.RenameColumn
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import re.muwmix.yuma.db.entities.AlbumArtistMap
import re.muwmix.yuma.db.entities.AlbumEntity
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.Event
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.LibraryTopMixEntity
import re.muwmix.yuma.db.entities.LibraryTopMixSongMap
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.db.entities.PlayCountEntity
import re.muwmix.yuma.db.entities.PlaylistEntity
import re.muwmix.yuma.db.entities.PlaylistSongMap
import re.muwmix.yuma.db.entities.PlaylistSongMapPreview
import re.muwmix.yuma.db.entities.PlaylistTagMap
import re.muwmix.yuma.db.entities.RelatedSongMap
import re.muwmix.yuma.db.entities.SearchHistory
import re.muwmix.yuma.db.entities.SetVideoIdEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongAlbumMap
import re.muwmix.yuma.db.entities.SongArtistMap
import re.muwmix.yuma.db.entities.SongEntity
import re.muwmix.yuma.db.entities.SongFtsEntity
import re.muwmix.yuma.db.entities.SortedSongAlbumMap
import re.muwmix.yuma.db.entities.SortedSongArtistMap
import re.muwmix.yuma.db.entities.SpotifyMatchEntity
import re.muwmix.yuma.db.entities.TagEntity
import re.muwmix.yuma.db.entities.TrackAnalysisEntity
import re.muwmix.yuma.extensions.toSQLiteQuery
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.pages.AlbumPage
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Date
import java.util.concurrent.Executor
import kotlin.coroutines.resume

private const val TAG = "MusicDatabase"
private const val CURRENT_VERSION = 43

/** `spotify:<id>` is a track still waiting for a YouTube match, so it can never be the match itself. */
private fun isSpotifyPlaceholderId(songId: String): Boolean = songId.startsWith("spotify:")

/**
 * Nobody waits for a background write, so an SQLite error in it (no space left, a row deleted meanwhile) would
 * reach the thread's handler and close the app. That write is lost and logged; any other exception is a bug and
 * still surfaces.
 */
private inline fun logSqlFailure(write: () -> Unit) {
    try {
        write()
    } catch (e: SQLException) {
        Log.e(TAG, "Background database write failed", e)
    }
}

class MusicDatabase(
    private val delegate: InternalDatabase,
) : LyricsDao by delegate.lyricsDao,
    TagDao by delegate.tagDao,
    SpotifyDao by delegate.spotifyDao,
    SearchDao by delegate.searchDao,
    HistoryDao by delegate.historyDao,
    ArtistDao by delegate.artistDao,
    AlbumDao by delegate.albumDao,
    PlaylistDao by delegate.playlistDao,
    SongDao by delegate.songDao,
    TrackAnalysisDao by delegate.trackAnalysisDao() {
    val openHelper: SupportSQLiteOpenHelper
        get() = delegate.openHelper

    // Owned by this instance and cancelled in close(), so caches do not outlive the database.
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val blockedArtistIdsCache =
        delegate.artistDao
            .blockedArtistIds()
            .stateIn(cacheScope, SharingStarted.Eagerly, null)

    override suspend fun getBlockedArtistIds(): List<String> = blockedArtistIdsCache.filterNotNull().first()

    private val blockedArtistNamesCache =
        delegate.artistDao
            .blockedArtistNames()
            .stateIn(cacheScope, SharingStarted.Eagerly, null)

    override suspend fun getBlockedArtistNames(): List<String> = blockedArtistNamesCache.filterNotNull().first()

    fun getBlockedArtistIdsCached(): Set<String> =
        blockedArtistIdsCache.value?.toSet().orEmpty()

    fun getBlockedArtistNamesCached(): Set<String> =
        blockedArtistNamesCache.value?.map { it.trim().lowercase() }?.filter { it.isNotBlank() }?.toSet().orEmpty()

    fun trackAnalysisDao(): TrackAnalysisDao = delegate.trackAnalysisDao()

    fun query(block: MusicDatabase.() -> Unit) =
        with(delegate) {
            queryExecutor.execute {
                logSqlFailure { block(this@MusicDatabase) }
            }
        }

    fun transaction(block: MusicDatabase.() -> Unit) =
        with(delegate) {
            transactionExecutor.execute {
                logSqlFailure {
                    runInTransaction {
                        block(this@MusicDatabase)
                    }
                }
            }
        }

    suspend fun <R> withTransaction(block: suspend MusicDatabase.() -> R): R =
        delegate.withTransaction {
            block(this@MusicDatabase)
        }

    suspend fun awaitIdle(timeoutMs: Long = 5_000L) {
        withTimeout(timeoutMs) {
            awaitExecutor(delegate.queryExecutor)
            awaitExecutor(delegate.transactionExecutor)
        }
    }

    fun close() {
        cacheScope.cancel()
        delegate.close()
    }

    fun raw(supportSQLiteQuery: SupportSQLiteQuery): Int {
        return openHelper.writableDatabase.query(supportSQLiteQuery).use { it.count }
    }

    fun checkpoint() {
        raw("PRAGMA wal_checkpoint(FULL)".toSQLiteQuery())
    }

    /** Runs [block] with no write in progress, so the database file and its `-wal` can be copied as one state. */
    fun <R> withFilesUnchanged(block: () -> R): R {
        val db = openHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            return block()
        } finally {
            db.endTransaction()
        }
    }

    fun insert(
        mediaMetadata: MediaMetadata,
        block: (SongEntity) -> SongEntity = { it },
    ) {
        delegate.runInTransaction {
            if (this.insert(mediaMetadata.toSongEntity().let(block)) == -1L) return@runInTransaction

            if (mediaMetadata.setVideoId != null) {
                this.insert(
                    SetVideoIdEntity(
                        videoId = mediaMetadata.id,
                        setVideoId = mediaMetadata.setVideoId,
                    ),
                )
            }

            if (!mediaMetadata.spotifyTrackId.isNullOrBlank() && !isSpotifyPlaceholderId(mediaMetadata.id)) {
                this.insert(
                    SpotifyMatchEntity(
                        spotifyId = mediaMetadata.spotifyTrackId,
                        youtubeId = mediaMetadata.id,
                        title = mediaMetadata.title,
                        artist = mediaMetadata.artists.joinToString { it.name },
                        matchScore = 1.0,
                    ),
                )
            }

            mediaMetadata.artists.forEachIndexed { index, artist ->
                val artistId = artist.id ?: this.artistByName(artist.name)?.id ?: ArtistEntity.generateArtistId()

                this.insert(
                    ArtistEntity(
                        id = artistId,
                        name = artist.name,
                        channelId = artist.id,
                    ),
                )

                this.insert(
                    SongArtistMap(
                        songId = mediaMetadata.id,
                        artistId = artistId,
                        position = index,
                    ),
                )
            }
        }
    }

    fun insert(albumPage: AlbumPage) {
        delegate.runInTransaction {
            if (this.insert(
                    AlbumEntity(
                        id = albumPage.album.browseId,
                        playlistId = albumPage.album.playlistId,
                        title = albumPage.album.title,
                        year = albumPage.album.year,
                        thumbnailUrl = albumPage.album.thumbnail,
                        songCount = albumPage.songs.size,
                        duration = albumPage.songs.sumOf { song -> song.duration ?: 0 },
                        explicit = albumPage.album.explicit || albumPage.songs.any { it.explicit },
                    ),
                ) == -1L
            ) {
                return@runInTransaction
            }
            albumPage.songs
                .map(SongItem::toMediaMetadata)
                .onEach { meta ->
                    val existingSong = this.getSongByIdBlocking(meta.id)
                    if (existingSong != null) {
                        this.update(existingSong, meta)
                    } else {
                        this.insert(meta)
                    }
                }.mapIndexed { index, song ->
                    SongAlbumMap(
                        songId = song.id,
                        albumId = albumPage.album.browseId,
                        index = index,
                    )
                }.forEach { this.upsert(it) }
            albumPage.album.artists
                ?.map { artist ->
                    ArtistEntity(
                        id =
                            artist.id ?: this.artistByName(artist.name)?.id
                                ?: ArtistEntity.generateArtistId(),
                        name = artist.name,
                    )
                }?.onEach { this.insert(it) }
                ?.mapIndexed { index, artist ->
                    AlbumArtistMap(
                        albumId = albumPage.album.browseId,
                        artistId = artist.id,
                        order = index,
                    )
                }?.forEach { this.insert(it) }
        }
    }

    fun update(
        song: Song,
        mediaMetadata: MediaMetadata,
    ) {
        delegate.runInTransaction {
            this.update(
                song.song.copy(
                    title = mediaMetadata.title,
                    duration = mediaMetadata.duration,
                    thumbnailUrl = mediaMetadata.thumbnailUrl,
                    albumId = mediaMetadata.album?.id,
                    albumName = mediaMetadata.album?.title,
                ),
            )
            this.songArtistMap(song.id).forEach { this.delete(it) }
            mediaMetadata.artists.forEachIndexed { index, artist ->
                val artistId = artist.id ?: this.artistByName(artist.name)?.id ?: ArtistEntity.generateArtistId()

                this.insert(
                    ArtistEntity(
                        id = artistId,
                        name = artist.name,
                        channelId = artist.id,
                    ),
                )
                this.insert(
                    SongArtistMap(
                        songId = song.id,
                        artistId = artistId,
                        position = index,
                    ),
                )
            }

            if (!mediaMetadata.spotifyTrackId.isNullOrBlank() && !isSpotifyPlaceholderId(song.id)) {
                this.insert(
                    SpotifyMatchEntity(
                        spotifyId = mediaMetadata.spotifyTrackId,
                        youtubeId = song.id,
                        title = mediaMetadata.title,
                        artist = mediaMetadata.artists.joinToString { it.name },
                        matchScore = 1.0,
                    ),
                )
            }
        }
    }

    fun update(
        album: AlbumEntity,
        albumPage: AlbumPage,
        artists: List<ArtistEntity>? = emptyList(),
    ) {
        delegate.runInTransaction {
            this.update(
                album.copy(
                    id = albumPage.album.browseId,
                    playlistId = albumPage.album.playlistId,
                    title = albumPage.album.title,
                    year = albumPage.album.year,
                    thumbnailUrl = albumPage.album.thumbnail,
                    songCount = albumPage.songs.size,
                    duration = albumPage.songs.sumOf { song -> song.duration ?: 0 },
                    explicit = albumPage.album.explicit || albumPage.songs.any { it.explicit },
                ),
            )
            albumPage.songs
                .map(SongItem::toMediaMetadata)
                .onEach { meta ->
                    val existingSong = this.getSongByIdBlocking(meta.id)
                    if (existingSong != null) {
                        this.update(existingSong, meta)
                    } else {
                        this.insert(meta)
                    }
                }.mapIndexed { index, song ->
                    SongAlbumMap(
                        songId = song.id,
                        albumId = albumPage.album.browseId,
                        index = index,
                    )
                }.forEach { this.upsert(it) }

            albumPage.album.artists?.let { albumArtists ->
                this.albumArtistMaps(album.id).forEach { this.delete(it) }
                albumArtists
                    .map { artist ->
                        ArtistEntity(
                            id =
                                artist.id ?: this.artistByName(artist.name)?.id
                                    ?: ArtistEntity.generateArtistId(),
                            name = artist.name,
                        )
                    }.onEach { this.insert(it) }
                    .mapIndexed { index, artist ->
                        AlbumArtistMap(
                            albumId = albumPage.album.browseId,
                            artistId = artist.id,
                            order = index,
                        )
                    }.forEach { this.insert(it) }
            }
        }
    }

    private suspend fun awaitExecutor(executor: Executor) {
        suspendCancellableCoroutine { cont ->
            executor.execute {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }
}

@Database(
    entities = [
        SongEntity::class,
        ArtistEntity::class,
        AlbumEntity::class,
        PlaylistEntity::class,
        SongArtistMap::class,
        SongAlbumMap::class,
        AlbumArtistMap::class,
        PlaylistSongMap::class,
        SearchHistory::class,
        FormatEntity::class,
        LyricsEntity::class,
        Event::class,
        RelatedSongMap::class,
        SetVideoIdEntity::class,
        PlayCountEntity::class,
        TagEntity::class,
        PlaylistTagMap::class,
        LibraryTopMixEntity::class,
        LibraryTopMixSongMap::class,
        SpotifyMatchEntity::class,
        TrackAnalysisEntity::class,
        SongFtsEntity::class,
    ],
    views = [
        SortedSongArtistMap::class,
        SortedSongAlbumMap::class,
        PlaylistSongMapPreview::class,
    ],
    version = CURRENT_VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6, spec = Migration5To6::class),
        AutoMigration(from = 6, to = 7, spec = Migration6To7::class),
        AutoMigration(from = 7, to = 8, spec = Migration7To8::class),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10, spec = Migration9To10::class),
        AutoMigration(from = 10, to = 11, spec = Migration10To11::class),
        AutoMigration(from = 11, to = 12, spec = Migration11To12::class),
        AutoMigration(from = 12, to = 13, spec = Migration12To13::class),
        AutoMigration(from = 13, to = 14, spec = Migration13To14::class),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17, spec = Migration16To17::class),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19, spec = Migration18To19::class),
        AutoMigration(from = 19, to = 20, spec = Migration19To20::class),
        AutoMigration(from = 20, to = 21, spec = Migration20To21::class),
        AutoMigration(from = 21, to = 22),
    ],
)
@TypeConverters(Converters::class)
abstract class InternalDatabase : RoomDatabase() {
    abstract val lyricsDao: LyricsDao
    abstract val tagDao: TagDao
    abstract val spotifyDao: SpotifyDao
    abstract val searchDao: SearchDao
    abstract val historyDao: HistoryDao
    abstract val artistDao: ArtistDao
    abstract val albumDao: AlbumDao
    abstract val playlistDao: PlaylistDao
    abstract val songDao: SongDao
    abstract fun trackAnalysisDao(): TrackAnalysisDao

    companion object {
        const val DB_NAME = "song.db"

        /** Versão do esquema desta versão do app: um banco de versão maior não abre nela. */
        const val SCHEMA_VERSION = CURRENT_VERSION

        internal fun allMigrations(context: Context): Array<Migration> {
            // Versions with an explicit chain to CURRENT_VERSION are excluded: Room keeps only one
            // migration per (start, end) pair and prefers the one reaching the highest version, so a
            // UniversalMigration(39, 42) would silently replace MIGRATION_39_40 -> ... -> MIGRATION_41_42.
            val universalMigrations =
                (2 until CURRENT_VERSION)
                    .filter { it !in 33..35 && it !in 38..42 }
                    .map { from -> UniversalMigration(context, from, CURRENT_VERSION) }
                    .toTypedArray()

            return arrayOf(
                MIGRATION_1_2,
                MIGRATION_33_34,
                MIGRATION_34_35,
                MIGRATION_35_36,
                MIGRATION_38_39,
                MIGRATION_39_40,
                MIGRATION_40_41,
                MIGRATION_41_42,
                MIGRATION_42_43,
                *universalMigrations,
            )
        }

        fun newInstance(context: Context): MusicDatabase {
            val migrations = allMigrations(context)
            backupBeforeUpgrade(context)
            // SQLite WAL aceita apenas 1 escritor por vez: reutiliza os mesmos executors entre
            // eventuais retries de reparo/reset para nunca vazar threads órfãs.
            val transactionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
            val queryExecutor = java.util.concurrent.Executors.newFixedThreadPool(2)

            fun build(): InternalDatabase =
                Room
                    .databaseBuilder(context, InternalDatabase::class.java, DB_NAME)
                    .addMigrations(*migrations)
                    .addCallback(DatabaseCallback())
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .setTransactionExecutor(transactionExecutor)
                    .setQueryExecutor(queryExecutor)
                    .build()

            fun shouldResetDb(t: Throwable): Boolean {
                val msg = (t.message ?: "").lowercase()
                return msg.contains("room cannot verify the data integrity") ||
                    msg.contains("forgot to update the version number") ||
                    msg.contains("migration didn't properly handle") ||
                    msg.contains("room openhelper verification failed")
            }

            var db = build()
            try {
                db.openHelper.writableDatabase
            } catch (t: Throwable) {
                if (!shouldResetDb(t)) throw t
                Log.e(TAG, "Database open failed, attempting schema repair", t)
                runCatching { db.close() }

                val repaired =
                    runCatching { SchemaTools.repairDatabaseFile(context = context, name = DB_NAME) }
                        .onFailure { Log.e(TAG, "Schema repair failed", it) }
                        .isSuccess

                db = build()
                runCatching { db.openHelper.writableDatabase }.getOrElse { openError ->
                    // backupVerified também é true quando nada foi copiado (banco já na versão atual, o
                    // caso de toda abertura). Antes de apagar, sempre copia o arquivo atual, em nome
                    // próprio para não sobrescrever o backup de antes da migração.
                    val hasSafeBackup = backupBeforeUpgrade(context, force = true, suffix = RESET_BACKUP_SUFFIX)
                    if (!hasSafeBackup) {
                        Log.e(TAG, "Refusing destructive reset without verified backup (repair=$repaired)", openError)
                        throw openError
                    }
                    Log.e(TAG, "Database still failed to open after schema repair=$repaired; verified backup exists, recreating database", openError)
                    runCatching { db.close() }
                    runCatching { context.deleteDatabase(DB_NAME) }
                    db = build()
                    db.openHelper.writableDatabase
                }
            }

            return MusicDatabase(delegate = db)
        }

        const val UPGRADE_BACKUP_SUFFIX = ".pre-upgrade.bak"

        /** Cópia feita logo antes de recriar um banco que não abre nem depois do reparo. */
        const val RESET_BACKUP_SUFFIX = ".pre-reset.bak"

        /**
         * Copies the on-disk database (and its WAL/SHM side files) before a schema change
         * (upgrade or downgrade) and verifies the backup file exists and is non-empty.
         * Returns true if no backup is needed (fresh install or already at [CURRENT_VERSION])
         * or if the backup succeeded and was verified.
         */
        private fun headerUserVersion(dbFile: java.io.File): Int? =
            runCatching {
                java.io.RandomAccessFile(dbFile, "r").use { file ->
                    if (file.length() < 64L) return@use null
                    file.seek(60L)
                    file.readInt()
                }
            }.getOrNull()

        internal fun backupBeforeUpgrade(
            context: Context,
            force: Boolean = false,
            suffix: String = UPGRADE_BACKUP_SUFFIX,
        ): Boolean {
            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.exists()) return true
            return runCatching {
                // Caminho rápido a cada abertura do app: o user_version fica no cabeçalho do arquivo
                // (offset 60, big-endian). Igual ao atual, não precisa abrir o banco só para conferir.
                if (!force && headerUserVersion(dbFile) == CURRENT_VERSION) return@runCatching true
                if (!force) {
                    // Not OPEN_READONLY: closing the last connection of a WAL database takes a write lock, which the
                    // system refuses on a read-only descriptor ("POSIX Error : 9 SQLite Error : 3850" at every start).
                    val flags =
                        SQLiteDatabase.OPEN_READWRITE or
                            SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING or
                            SQLiteDatabase.NO_LOCALIZED_COLLATORS
                    val version = SQLiteDatabase.openDatabase(dbFile.path, null, flags).use { it.version }
                    if (version <= 0 || version == CURRENT_VERSION) return@runCatching true
                    Log.i(TAG, "Backing up database v$version before migration to v$CURRENT_VERSION")
                } else {
                    // Sem abrir o banco as últimas gravações ficam só no -wal, que a cópia guarda com outro
                    // nome (SQLite não o lê junto do backup). Tenta trazê-las para o arquivo principal antes.
                    runCatching {
                        SQLiteDatabase
                            .openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
                            .use { db -> db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() } }
                    }.onFailure { Log.w(TAG, "WAL checkpoint before forced backup failed", it) }
                }
                listOf("", "-wal", "-shm").forEach { side ->
                    val source = java.io.File(dbFile.path + side)
                    val target = java.io.File(dbFile.path + side + suffix)
                    if (source.exists()) source.copyTo(target, overwrite = true) else target.delete()
                }
                val mainBackup = java.io.File(dbFile.path + suffix)
                val verified = mainBackup.exists() && mainBackup.length() > 0L
                if (verified) {
                    Log.i(TAG, "Verified database backup (${mainBackup.length()} bytes)")
                } else {
                    Log.w(TAG, "Database backup verification failed")
                }
                verified
            }.onFailure { Log.w(TAG, "Database backup before upgrade failed", it) }
                .getOrDefault(false)
        }
    }
}

private class DatabaseCallback : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        deletePlaceholderSpotifyMatches(db)
        // Aplica PRAGMAs direto na conexão aberta (síncrono, < 1 ms) para garantir cache_size e mmap ativos,
        // e aumenta o cache de prepared statements do Android SQLite (padrão 25 -> 100) para cortar cache misses.
        runCatching {
            val sqliteField = db.javaClass.declaredFields.firstOrNull {
                SQLiteDatabase::class.java.isAssignableFrom(it.type)
            }
            if (sqliteField != null) {
                sqliteField.isAccessible = true
                (sqliteField.get(db) as? SQLiteDatabase)?.setMaxSqlCacheSize(SQLiteDatabase.MAX_SQL_CACHE_SIZE)
            }
        }
        runCatching {
            db.query("PRAGMA busy_timeout = 60000").close()
            db.query("PRAGMA cache_size = -4000").close()
            db.query("PRAGMA wal_autocheckpoint = 1000").close()
            db.query("PRAGMA synchronous = NORMAL").close()
            db.query("PRAGMA temp_store = MEMORY").close()
            db.query("PRAGMA mmap_size = 33554432").close()
        }.onFailure { Log.e(TAG, "Failed to set PRAGMA settings", it) }
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        // shutdown() lets the queued task finish, then releases the thread (no leak per onOpen).
        executor.execute {
            try {
                cleanupDuplicatePlaylistsOnOpen(db)
                ensurePlaylistBrowseIdIndex(db)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to run post-open maintenance", e)
            }
        }
        executor.shutdown()
    }

    /**
     * v1.4.5 to v2.0.3 stored `spotify:<id>` as the YouTube match of `<id>`, which made playback resolve
     * the track to itself forever. Runs before any other query, so the bad rows are never read.
     */
    private fun deletePlaceholderSpotifyMatches(db: SupportSQLiteDatabase) {
        try {
            db.execSQL("DELETE FROM spotify_match WHERE youtubeId GLOB 'spotify:*'")
        } catch (e: Exception) {
            Log.w(TAG, "Placeholder match cleanup skipped", e)
        }
    }

    private fun cleanupDuplicatePlaylistsOnOpen(db: SupportSQLiteDatabase) {
        try {
            db.execSQL(
                """
                DELETE FROM playlist_song_map WHERE playlistId IN (
                    SELECT p1.id FROM playlist p1
                    WHERE p1.browseId IS NOT NULL
                    AND EXISTS (
                        SELECT 1 FROM playlist p2
                        WHERE p2.browseId = p1.browseId
                        AND p2.id != p1.id
                        AND (
                            (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p2.id) >
                            (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p1.id)
                            OR (
                                (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p2.id) =
                                (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p1.id)
                                AND p2.rowid < p1.rowid
                            )
                        )
                    )
                )
            """,
            )

            db.execSQL(
                """
                DELETE FROM playlist WHERE id IN (
                    SELECT p1.id FROM playlist p1
                    WHERE p1.browseId IS NOT NULL
                    AND EXISTS (
                        SELECT 1 FROM playlist p2
                        WHERE p2.browseId = p1.browseId
                        AND p2.id != p1.id
                        AND (
                            (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p2.id) >
                            (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p1.id)
                            OR (
                                (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p2.id) =
                                (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = p1.id)
                                AND p2.rowid < p1.rowid
                            )
                        )
                    )
                )
            """,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Duplicate playlist cleanup skipped", e)
        }
    }

    /** Not part of the Room schema: the migration that reaches CURRENT_VERSION has to drop this index first. */
    private fun ensurePlaylistBrowseIdIndex(db: SupportSQLiteDatabase) {
        try {
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_playlist_browseId ON playlist (browseId) WHERE browseId IS NOT NULL")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to create browseId index", e)
        }
    }
}

// =============================================================================
// UNIVERSAL MIGRATION - Handles schema upgrade to current version
// =============================================================================

/**
 * Universal migration that properly handles schema changes for any source version.
 * Recreates tables with correct schema when needed to fix default value issues.
 */
private class UniversalMigration(
    private val context: Context,
    startVersion: Int,
    endVersion: Int,
) : Migration(startVersion, endVersion) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val from = startVersion
        val to = endVersion
        Log.i(TAG, "Running universal migration from $from to $to")

        val expectedDb = Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build()
        try {
            val expected = expectedDb.openHelper.writableDatabase
            SchemaTools.reconcileDatabase(db = db, expectedDb = expected)
            if (from < 36) {
                db.execSQL(
                    """
                    UPDATE song
                    SET likedSpotify = 1
                    WHERE liked != 0 AND likedSpotify = 0
                      AND EXISTS (SELECT 1 FROM spotify_match WHERE spotify_match.youtubeId = song.id)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    UPDATE song
                    SET likedYtm = 1
                    WHERE liked != 0 AND likedYtm = 0 AND likedSpotify = 0
                      AND NOT EXISTS (SELECT 1 FROM spotify_match WHERE spotify_match.youtubeId = song.id)
                    """.trimIndent(),
                )
            }
            Log.i(TAG, "Migration completed successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Migration failed", e)
            throw e
        } finally {
            expectedDb.close()
        }
    }
}

private object SchemaTools {
    private val IGNORED_TABLES = setOf("android_metadata", "room_master_table", "sqlite_sequence")

    fun repairDatabaseFile(
        context: Context,
        name: String,
    ) {
        val expectedDb = Room.inMemoryDatabaseBuilder(context, InternalDatabase::class.java).build()
        val fileHelper =
            FrameworkSQLiteOpenHelperFactory()
                .create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(name)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(CURRENT_VERSION) {
                                override fun onCreate(db: SupportSQLiteDatabase) = Unit

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit

                                override fun onDowngrade(
                                    db: SupportSQLiteDatabase,
                                    oldVersion: Int,
                                    newVersion: Int,
                                ) = Unit
                            },
                        ).build(),
                )

        try {
            val expected = expectedDb.openHelper.writableDatabase
            val identityHash = readIdentityHash(expected)
            val db = fileHelper.writableDatabase

            db.execSQL("PRAGMA foreign_keys=OFF")
            db.beginTransaction()
            try {
                reconcileDatabase(db = db, expectedDb = expected)
                if (identityHash != null) {
                    updateIdentityHash(db = db, identityHash = identityHash)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
                db.execSQL("PRAGMA foreign_keys=ON")
            }
        } finally {
            runCatching { fileHelper.close() }
            runCatching { expectedDb.close() }
        }
    }

    fun reconcileDatabase(
        db: SupportSQLiteDatabase,
        expectedDb: SupportSQLiteDatabase,
    ) {
        try {
            val expectedMaster = readMasterEntries(expectedDb)
            val virtualTables =
                expectedMaster.filter { it.type == "table" && isVirtualTable(it) }
            // FTS shadow tables are created by SQLite itself together with the virtual table;
            // creating them again fails with "table song_fts_segments already exists".
            val shadowTables = virtualTables.flatMapTo(mutableSetOf()) { shadowTableNames(it.name) }
            val expectedTables =
                expectedMaster.filter {
                    it.type == "table" &&
                        it.name !in IGNORED_TABLES &&
                        it.name !in shadowTables &&
                        !isVirtualTable(it)
                }
            val expectedIndices =
                expectedMaster.filter { it.type == "index" && it.sql != null && it.tblName !in IGNORED_TABLES }
            val expectedViews = expectedMaster.filter { it.type == "view" && it.sql != null }
            val expectedTriggers = expectedMaster.filter { it.type == "trigger" && it.sql != null }

            db.execSQL("PRAGMA foreign_keys=OFF")
            dropNonTableObjects(db)

            expectedTables.forEach { table ->
                ensureTableSchema(db = db, expectedDb = expectedDb, table = table, expectedIndices = expectedIndices)
            }

            // Recreate virtual (FTS) tables from scratch: they only index content owned by real tables.
            virtualTables.forEach { table ->
                db.execSQL("DROP TABLE IF EXISTS `${table.name}`")
                db.execSQL(table.sql!!)
            }

            expectedViews.forEach { db.execSQL(it.sql!!) }
            expectedTriggers.forEach { db.execSQL(it.sql!!) }

            // External-content FTS tables start empty: rebuild the index from the content table.
            virtualTables
                .filter { it.sql.orEmpty().contains("content=", ignoreCase = true) }
                .forEach { db.execSQL("INSERT INTO `${it.name}`(`${it.name}`) VALUES('rebuild')") }

            db.execSQL("PRAGMA foreign_keys=ON")
        } catch (e: Throwable) {
            throw e
        }
    }

    private fun isVirtualTable(entry: MasterEntry): Boolean =
        entry.sql.orEmpty().trimStart().startsWith("CREATE VIRTUAL TABLE", ignoreCase = true)

    private fun shadowTableNames(virtualTable: String): List<String> =
        listOf("content", "segments", "segdir", "docsize", "stat").map { "${virtualTable}_$it" }

    private fun readIdentityHash(db: SupportSQLiteDatabase): String? =
        runCatching {
            db.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { cursor ->
                if (!cursor.moveToFirst()) return null
                cursor.getString(0)
            }
        }.getOrNull()

    private fun updateIdentityHash(
        db: SupportSQLiteDatabase,
        identityHash: String,
    ) {
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        db.execSQL(
            "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, ?)",
            arrayOf(identityHash),
        )
    }

    private fun ensureTableSchema(
        db: SupportSQLiteDatabase,
        expectedDb: SupportSQLiteDatabase,
        table: MasterEntry,
        expectedIndices: List<MasterEntry>,
    ) {
        val expectedColumns = readColumns(expectedDb, table.name)
        if (expectedColumns.isEmpty()) return

        val existing = tableExists(db, table.name)
        if (!existing) {
            db.execSQL(table.sql!!)
            expectedIndices.filter { it.tblName == table.name }.forEach { db.execSQL(it.sql!!) }
            return
        }

        val actualColumns = readColumns(db, table.name)
        val expectedForeignKeys = readForeignKeys(expectedDb, table.name)
        val actualForeignKeys = readForeignKeys(db, table.name)
        if (!schemaMismatch(expectedColumns, actualColumns, expectedForeignKeys, actualForeignKeys)) {
            expectedIndices.filter { it.tblName == table.name }.forEach { db.execSQL(it.sql!!) }
            return
        }

        // Create-new-table pattern: avoids ALTER TABLE <parent> RENAME TO _old_<parent>, which on
        // SQLite >= 3.26 (Android 11+) automatically rewrites child FOREIGN KEYs to _old_<parent>.
        val newTable = "_new_${table.name}"
        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(rewriteCreateTableName(table.sql!!, table.name, newTable))

        val expectedOrdered = expectedColumns.values.sortedBy { it.cid }
        val insertColumns = expectedOrdered.joinToString(",") { "`${it.name}`" }
        val selectExpr =
            expectedOrdered.joinToString(",") { col ->
                val old = actualColumns[col.name]
                when {
                    old != null && !old.notNull && col.notNull ->
                        "COALESCE(`${col.name}`, ${col.defaultValue ?: defaultLiteral(col.type)})"
                    old != null -> "`${col.name}`"
                    col.defaultValue != null -> col.defaultValue
                    col.notNull -> defaultLiteral(col.type)
                    else -> "NULL"
                }
            }

        db.execSQL("INSERT INTO `$newTable` ($insertColumns) SELECT $selectExpr FROM `${table.name}`")
        db.execSQL("DROP TABLE `${table.name}`")
        db.execSQL("ALTER TABLE `$newTable` RENAME TO `${table.name}`")
        expectedIndices.filter { it.tblName == table.name }.forEach { db.execSQL(it.sql!!) }

        if (table.sql
                .orEmpty()
                .uppercase()
                .contains("AUTOINCREMENT")
        ) {
            val idColumn = expectedColumns.values.firstOrNull { it.name.equals("id", ignoreCase = true) }?.name ?: "id"
            runCatching {
                db.execSQL("DELETE FROM sqlite_sequence WHERE name = ?", arrayOf(table.name))
                db.execSQL(
                    "INSERT INTO sqlite_sequence(name, seq) SELECT ?, IFNULL(MAX(`$idColumn`), 0) FROM `${table.name}`",
                    arrayOf(table.name),
                )
            }
        }
    }

    private fun defaultLiteral(type: String?): String {
        val t = normalizeType(type)
        return when {
            t.contains("INT") -> "0"
            t.contains("CHAR") || t.contains("CLOB") || t.contains("TEXT") -> "''"
            t.contains("BLOB") -> "X''"
            t.contains("REAL") || t.contains("FLOA") || t.contains("DOUB") -> "0.0"
            else -> "NULL"
        }
    }

    private fun dropNonTableObjects(db: SupportSQLiteDatabase) {
        db.query("SELECT type, name FROM sqlite_master WHERE sql IS NOT NULL").use { cursor ->
            val typeIdx = cursor.getColumnIndex("type")
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                val type = cursor.getString(typeIdx)
                val name = cursor.getString(nameIdx)
                if (type == "view") db.execSQL("DROP VIEW IF EXISTS `$name`")
                if (type == "trigger") db.execSQL("DROP TRIGGER IF EXISTS `$name`")
                if (type == "index") db.execSQL("DROP INDEX IF EXISTS `$name`")
            }
        }
    }

    private fun rewriteCreateTableName(
        createSql: String,
        tableName: String,
        newName: String,
    ): String {
        val pattern =
            Regex(
                """^(\s*CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?)(?:`|"|\[)?${Regex.escape(tableName)}(?:`|"|\])?(\s*\()""",
                setOf(RegexOption.IGNORE_CASE),
            )
        val match = pattern.find(createSql) ?: error("Unable to rewrite CREATE TABLE statement for $tableName")
        return match.groupValues[1] + "`$newName`" + match.groupValues[2] + createSql.substring(match.range.last + 1)
    }

    private fun schemaMismatch(
        expected: Map<String, ColumnInfo>,
        actual: Map<String, ColumnInfo>,
        expectedForeignKeys: Set<List<ForeignKeyEdge>>,
        actualForeignKeys: Set<List<ForeignKeyEdge>>,
    ): Boolean {
        if (expected.keys != actual.keys) return true
        expected.forEach { (name, e) ->
            val a = actual[name] ?: return true
            if (normalizeType(e.type) != normalizeType(a.type)) return true
            if (e.notNull != a.notNull) return true
            if (e.pk != a.pk) return true
            val ed = e.defaultValue?.trim()
            val ad = a.defaultValue?.trim()
            if (ed != ad) return true
        }
        if (expectedForeignKeys != actualForeignKeys) return true
        return false
    }

    private fun normalizeType(type: String?): String = (type ?: "").trim().uppercase().substringBefore(' ')

    private fun tableExists(
        db: SupportSQLiteDatabase,
        name: String,
    ): Boolean = db.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use { it.moveToFirst() }

    private fun readColumns(
        db: SupportSQLiteDatabase,
        table: String,
    ): Map<String, ColumnInfo> {
        val cols = linkedMapOf<String, ColumnInfo>()
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val cidIdx = cursor.getColumnIndex("cid")
            val nameIdx = cursor.getColumnIndex("name")
            val typeIdx = cursor.getColumnIndex("type")
            val notNullIdx = cursor.getColumnIndex("notnull")
            val defaultIdx = cursor.getColumnIndex("dflt_value")
            val pkIdx = cursor.getColumnIndex("pk")
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx)
                cols[name] =
                    ColumnInfo(
                        cid = cursor.getInt(cidIdx),
                        name = name,
                        type = cursor.getString(typeIdx),
                        notNull = cursor.getInt(notNullIdx) == 1,
                        defaultValue = if (cursor.isNull(defaultIdx)) null else cursor.getString(defaultIdx),
                        pk = if (pkIdx >= 0) cursor.getInt(pkIdx) else 0,
                    )
            }
        }
        return cols
    }

    private fun readForeignKeys(
        db: SupportSQLiteDatabase,
        table: String,
    ): Set<List<ForeignKeyEdge>> {
        val grouped = linkedMapOf<Int, MutableList<ForeignKeyEdge>>()
        db.query("PRAGMA foreign_key_list(`$table`)").use { cursor ->
            val idIdx = cursor.getColumnIndex("id")
            val seqIdx = cursor.getColumnIndex("seq")
            val tableIdx = cursor.getColumnIndex("table")
            val fromIdx = cursor.getColumnIndex("from")
            val toIdx = cursor.getColumnIndex("to")
            val onUpdateIdx = cursor.getColumnIndex("on_update")
            val onDeleteIdx = cursor.getColumnIndex("on_delete")
            while (cursor.moveToNext()) {
                val id = cursor.getInt(idIdx)
                grouped.getOrPut(id) { mutableListOf() }.add(
                    ForeignKeyEdge(
                        seq = cursor.getInt(seqIdx),
                        refTable = cursor.getString(tableIdx).orEmpty().lowercase(),
                        fromCol = cursor.getString(fromIdx).orEmpty().lowercase(),
                        toCol = if (cursor.isNull(toIdx)) null else cursor.getString(toIdx).lowercase(),
                        onUpdate = cursor.getString(onUpdateIdx).orEmpty().uppercase(),
                        onDelete = cursor.getString(onDeleteIdx).orEmpty().uppercase(),
                    ),
                )
            }
        }
        return grouped.values.map { it.sortedBy { edge -> edge.seq } }.toSet()
    }

    private fun readMasterEntries(db: SupportSQLiteDatabase): List<MasterEntry> {
        val items = mutableListOf<MasterEntry>()
        db.query("SELECT type, name, tbl_name, sql FROM sqlite_master WHERE sql IS NOT NULL").use { cursor ->
            val typeIdx = cursor.getColumnIndex("type")
            val nameIdx = cursor.getColumnIndex("name")
            val tblIdx = cursor.getColumnIndex("tbl_name")
            val sqlIdx = cursor.getColumnIndex("sql")
            while (cursor.moveToNext()) {
                items.add(
                    MasterEntry(
                        type = cursor.getString(typeIdx),
                        name = cursor.getString(nameIdx),
                        tblName = cursor.getString(tblIdx),
                        sql = cursor.getString(sqlIdx),
                    ),
                )
            }
        }
        return items
    }

    private data class MasterEntry(
        val type: String,
        val name: String,
        val tblName: String,
        val sql: String?,
    )

    private data class ColumnInfo(
        val cid: Int,
        val name: String,
        val type: String?,
        val notNull: Boolean,
        val defaultValue: String?,
        val pk: Int = 0,
    )

    private data class ForeignKeyEdge(
        val seq: Int,
        val refTable: String,
        val fromCol: String,
        val toCol: String?,
        val onUpdate: String,
        val onDelete: String,
    )
}

// =============================================================================
// LEGACY MIGRATION v1 -> v2 (Major schema rewrite, must be kept)
// =============================================================================

private val MIGRATION_1_2 =
    object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            data class OldSong(
                val id: String,
                val title: String,
                val duration: Int,
                val liked: Boolean,
                val totalPlayTime: Long,
                val downloadState: Int,
                val createDate: LocalDateTime,
                val modifyDate: LocalDateTime,
            )

            val converters = Converters()
            val artistMap = mutableMapOf<Int, String>()
            val artists = mutableListOf<ArtistEntity>()

            db.query("SELECT * FROM artist".toSQLiteQuery()).use { cursor ->
                while (cursor.moveToNext()) {
                    val oldId = cursor.getInt(0)
                    val newId = ArtistEntity.generateArtistId()
                    artistMap[oldId] = newId
                    artists.add(ArtistEntity(id = newId, name = cursor.getString(1)))
                }
            }

            val playlistMap = mutableMapOf<Int, String>()
            val playlists = mutableListOf<PlaylistEntity>()
            db.query("SELECT * FROM playlist".toSQLiteQuery()).use { cursor ->
                while (cursor.moveToNext()) {
                    val oldId = cursor.getInt(0)
                    val newId = PlaylistEntity.generatePlaylistId()
                    playlistMap[oldId] = newId
                    playlists.add(PlaylistEntity(id = newId, name = cursor.getString(1)))
                }
            }

            val playlistSongMaps = mutableListOf<PlaylistSongMap>()
            db.query("SELECT * FROM playlist_song".toSQLiteQuery()).use { cursor ->
                while (cursor.moveToNext()) {
                    playlistSongMaps.add(
                        PlaylistSongMap(
                            playlistId = playlistMap[cursor.getInt(1)]!!,
                            songId = cursor.getString(2),
                            position = cursor.getInt(3),
                        ),
                    )
                }
            }
            playlistSongMaps.sortBy { it.position }

            val songs = mutableListOf<OldSong>()
            val songArtistMaps = mutableListOf<SongArtistMap>()
            db.query("SELECT * FROM song".toSQLiteQuery()).use { cursor ->
                while (cursor.moveToNext()) {
                    val songId = cursor.getString(0)
                    songs.add(
                        OldSong(
                            id = songId,
                            title = cursor.getString(1),
                            duration = cursor.getInt(3),
                            liked = cursor.getInt(4) == 1,
                            totalPlayTime = 0,
                            downloadState = 0,
                            createDate = Instant.ofEpochMilli(Date(cursor.getLong(8)).time).atZone(ZoneOffset.UTC).toLocalDateTime(),
                            modifyDate = Instant.ofEpochMilli(Date(cursor.getLong(9)).time).atZone(ZoneOffset.UTC).toLocalDateTime(),
                        ),
                    )
                    songArtistMaps.add(SongArtistMap(songId = songId, artistId = artistMap[cursor.getInt(2)]!!, position = 0))
                }
            }

            // Drop old tables and create new schema
            db.execSQL("DROP TABLE IF EXISTS song")
            db.execSQL("DROP TABLE IF EXISTS artist")
            db.execSQL("DROP TABLE IF EXISTS playlist")
            db.execSQL("DROP TABLE IF EXISTS playlist_song")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `song` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `duration` INTEGER NOT NULL, `thumbnailUrl` TEXT, `albumId` TEXT, `albumName` TEXT, `liked` INTEGER NOT NULL, `totalPlayTime` INTEGER NOT NULL, `isTrash` INTEGER NOT NULL, `download_state` INTEGER NOT NULL, `create_date` INTEGER NOT NULL, `modify_date` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `artist` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `thumbnailUrl` TEXT, `bannerUrl` TEXT, `description` TEXT, `createDate` INTEGER NOT NULL, `lastUpdateTime` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `album` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `year` INTEGER, `thumbnailUrl` TEXT, `songCount` INTEGER NOT NULL, `duration` INTEGER NOT NULL, `createDate` INTEGER NOT NULL, `lastUpdateTime` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `playlist` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `author` TEXT, `authorId` TEXT, `year` INTEGER, `thumbnailUrl` TEXT, `createDate` INTEGER NOT NULL, `lastUpdateTime` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `song_artist_map` (`songId` TEXT NOT NULL, `artistId` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`songId`, `artistId`), FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`artistId`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_songId` ON `song_artist_map` (`songId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_artist_map_artistId` ON `song_artist_map` (`artistId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `song_album_map` (`songId` TEXT NOT NULL, `albumId` TEXT NOT NULL, `index` INTEGER, PRIMARY KEY(`songId`, `albumId`), FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`albumId`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_map_songId` ON `song_album_map` (`songId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_album_map_albumId` ON `song_album_map` (`albumId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `album_artist_map` (`albumId` TEXT NOT NULL, `artistId` TEXT NOT NULL, `order` INTEGER NOT NULL, PRIMARY KEY(`albumId`, `artistId`), FOREIGN KEY(`albumId`) REFERENCES `album`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`artistId`) REFERENCES `artist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_artist_map_albumId` ON `album_artist_map` (`albumId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_artist_map_artistId` ON `album_artist_map` (`artistId`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `playlist_song_map` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` TEXT NOT NULL, `songId` TEXT NOT NULL, `position` INTEGER NOT NULL, FOREIGN KEY(`playlistId`) REFERENCES `playlist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`songId`) REFERENCES `song`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_song_map_playlistId` ON `playlist_song_map` (`playlistId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_song_map_songId` ON `playlist_song_map` (`songId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `download` (`id` INTEGER NOT NULL, `songId` TEXT NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `search_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `query` TEXT NOT NULL)",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_search_history_query` ON `search_history` (`query`)")
            db.execSQL("CREATE VIEW `sorted_song_artist_map` AS SELECT * FROM song_artist_map ORDER BY position")
            db.execSQL("CREATE VIEW `playlist_song_map_preview` AS SELECT * FROM playlist_song_map WHERE position <= 3 ORDER BY position")

            // Insert data
            artists.forEach {
                db.insert(
                    "artist",
                    SQLiteDatabase.CONFLICT_ABORT,
                    contentValuesOf(
                        "id" to it.id,
                        "name" to it.name,
                        "createDate" to converters.dateToTimestamp(it.lastUpdateTime),
                        "lastUpdateTime" to converters.dateToTimestamp(it.lastUpdateTime),
                    ),
                )
            }

            songs.forEach {
                db.insert(
                    "song",
                    SQLiteDatabase.CONFLICT_ABORT,
                    contentValuesOf(
                        "id" to it.id,
                        "title" to it.title,
                        "duration" to it.duration,
                        "liked" to it.liked,
                        "totalPlayTime" to it.totalPlayTime,
                        "isTrash" to false,
                        "download_state" to it.downloadState,
                        "create_date" to converters.dateToTimestamp(it.createDate),
                        "modify_date" to converters.dateToTimestamp(it.modifyDate),
                    ),
                )
            }

            songArtistMaps.forEach {
                db.insert(
                    "song_artist_map",
                    SQLiteDatabase.CONFLICT_ABORT,
                    contentValuesOf("songId" to it.songId, "artistId" to it.artistId, "position" to it.position),
                )
            }

            playlists.forEach {
                db.insert(
                    "playlist",
                    SQLiteDatabase.CONFLICT_ABORT,
                    contentValuesOf(
                        "id" to it.id,
                        "name" to it.name,
                        "createDate" to converters.dateToTimestamp(LocalDateTime.now()),
                        "lastUpdateTime" to converters.dateToTimestamp(LocalDateTime.now()),
                    ),
                )
            }

            playlistSongMaps.forEach {
                db.insert(
                    "playlist_song_map",
                    SQLiteDatabase.CONFLICT_ABORT,
                    contentValuesOf("playlistId" to it.playlistId, "songId" to it.songId, "position" to it.position),
                )
            }
        }
    }

// =============================================================================
// AUTO MIGRATION SPECS (Required by Room's AutoMigration annotations)
// =============================================================================

@DeleteColumn.Entries(
    DeleteColumn(tableName = "song", columnName = "isTrash"),
    DeleteColumn(tableName = "playlist", columnName = "author"),
    DeleteColumn(tableName = "playlist", columnName = "authorId"),
    DeleteColumn(tableName = "playlist", columnName = "year"),
    DeleteColumn(tableName = "playlist", columnName = "thumbnailUrl"),
    DeleteColumn(tableName = "playlist", columnName = "createDate"),
    DeleteColumn(tableName = "playlist", columnName = "lastUpdateTime"),
)
@RenameColumn.Entries(
    RenameColumn(tableName = "song", fromColumnName = "download_state", toColumnName = "downloadState"),
    RenameColumn(tableName = "song", fromColumnName = "create_date", toColumnName = "createDate"),
    RenameColumn(tableName = "song", fromColumnName = "modify_date", toColumnName = "modifyDate"),
)
class Migration5To6 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.query("SELECT id FROM playlist WHERE id NOT LIKE 'LP%'").use { cursor ->
            while (cursor.moveToNext()) {
                db.execSQL("UPDATE playlist SET browseId = '${cursor.getString(0)}' WHERE id = '${cursor.getString(0)}'")
            }
        }
    }
}

class Migration6To7 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.query("SELECT id, createDate FROM song").use { cursor ->
            while (cursor.moveToNext()) {
                db.execSQL("UPDATE song SET inLibrary = ${cursor.getLong(1)} WHERE id = '${cursor.getString(0)}'")
            }
        }
    }
}

@DeleteColumn.Entries(
    DeleteColumn(tableName = "song", columnName = "createDate"),
    DeleteColumn(tableName = "song", columnName = "modifyDate"),
)
class Migration7To8 : AutoMigrationSpec

@DeleteTable.Entries(DeleteTable(tableName = "download"))
class Migration9To10 : AutoMigrationSpec

@DeleteColumn.Entries(
    DeleteColumn(tableName = "song", columnName = "downloadState"),
    DeleteColumn(tableName = "artist", columnName = "bannerUrl"),
    DeleteColumn(tableName = "artist", columnName = "description"),
    DeleteColumn(tableName = "artist", columnName = "createDate"),
)
class Migration10To11 : AutoMigrationSpec

@DeleteColumn.Entries(DeleteColumn(tableName = "album", columnName = "createDate"))
class Migration11To12 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE album SET bookmarkedAt = lastUpdateTime")
        db.query("SELECT DISTINCT albumId, albumName FROM song").use { cursor ->
            while (cursor.moveToNext()) {
                val albumId = cursor.getString(0)
                val albumName = cursor.getString(1)
                db.insert(
                    "album",
                    SQLiteDatabase.CONFLICT_IGNORE,
                    contentValuesOf("id" to albumId, "title" to albumName, "songCount" to 0, "duration" to 0, "lastUpdateTime" to 0),
                )
            }
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_albumId` ON `song` (`albumId`)")
    }
}

class Migration12To13 : AutoMigrationSpec

class Migration13To14 : AutoMigrationSpec {
    @SuppressLint("Range")
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        val now = Converters().dateToTimestamp(LocalDateTime.now())
        db.execSQL("UPDATE playlist SET createdAt = '$now'")
        db.execSQL("UPDATE playlist SET lastUpdateTime = '$now'")
    }
}

@DeleteColumn.Entries(
    DeleteColumn(tableName = "song", columnName = "isLocal"),
    DeleteColumn(tableName = "song", columnName = "localPath"),
    DeleteColumn(tableName = "artist", columnName = "isLocal"),
    DeleteColumn(tableName = "playlist", columnName = "isLocal"),
)
class Migration16To17 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE playlist SET bookmarkedAt = lastUpdateTime")
        db.execSQL("UPDATE playlist SET isEditable = 1 WHERE browseId IS NOT NULL")
    }
}

class Migration18To19 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE song SET explicit = 0 WHERE explicit IS NULL")
    }
}

class Migration19To20 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE song SET explicit = 0 WHERE explicit IS NULL")
    }
}

@DeleteColumn.Entries(DeleteColumn(tableName = "song", columnName = "artistName"))
class Migration20To21 : AutoMigrationSpec

private val MIGRATION_33_34 =
    object : Migration(33, 34) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE format ADD COLUMN bitsPerSample INTEGER DEFAULT NULL")
        }
    }


private val MIGRATION_34_35 =
    object : Migration(34, 35) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE song ADD COLUMN isrc TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE spotify_match ADD COLUMN isrc TEXT DEFAULT NULL")
        }
    }

private val MIGRATION_35_36 =
    object : Migration(35, 36) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE song ADD COLUMN likedYtm INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE song ADD COLUMN likedSpotify INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                """
                UPDATE song
                SET likedSpotify = 1
                WHERE liked != 0 AND EXISTS (SELECT 1 FROM spotify_match WHERE spotify_match.youtubeId = song.id)
                """.trimIndent(),
            )
            db.execSQL(
                """
                UPDATE song
                SET likedYtm = 1
                WHERE liked != 0 AND NOT EXISTS (SELECT 1 FROM spotify_match WHERE spotify_match.youtubeId = song.id)
                """.trimIndent(),
            )
        }
    }

private val MIGRATION_38_39 =
    object : Migration(38, 39) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE track_analysis ADD COLUMN rawJson TEXT NOT NULL DEFAULT ''")
        }
    }

private val MIGRATION_39_40 =
    object : Migration(39, 40) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `song_fts` USING FTS4(`title` TEXT NOT NULL, `albumName` TEXT, content=`song`)",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_BEFORE_UPDATE BEFORE UPDATE ON `song` BEGIN DELETE FROM `song_fts` WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_BEFORE_DELETE BEFORE DELETE ON `song` BEGIN DELETE FROM `song_fts` WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_AFTER_UPDATE AFTER UPDATE ON `song` BEGIN INSERT INTO `song_fts`(`docid`, `title`, `albumName`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`albumName`); END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_AFTER_INSERT AFTER INSERT ON `song` BEGIN INSERT INTO `song_fts`(`docid`, `title`, `albumName`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`albumName`); END",
            )
            db.execSQL("INSERT INTO `song_fts`(`song_fts`) VALUES('rebuild')")
        }
    }

private val MIGRATION_40_41 =
    object : Migration(40, 41) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_isrc` ON `song` (`isrc`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_liked` ON `song` (`liked`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_inLibrary` ON `song` (`inLibrary`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_event_timestamp` ON `event` (`timestamp`)")
        }
    }

private val SONG_FTS_TRIGGERS =
    listOf("BEFORE_UPDATE", "BEFORE_DELETE", "AFTER_UPDATE", "AFTER_INSERT").map { "room_fts_content_sync_song_fts_$it" }

/** Recria `song_fts` com o tokenizer `unicode61` (busca sem acento) e reindexa a partir de `song`. */
private val MIGRATION_41_42 =
    object : Migration(41, 42) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Created by DatabaseCallback.onOpen, not by the Room schema: left in place it fails
            // Room's validation of `playlist`. onOpen creates it again after the upgrade.
            db.execSQL("DROP INDEX IF EXISTS `index_playlist_browseId`")
            SONG_FTS_TRIGGERS.forEach { db.execSQL("DROP TRIGGER IF EXISTS `$it`") }
            db.execSQL("DROP TABLE IF EXISTS `song_fts`")
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `song_fts` USING FTS4(`title` TEXT NOT NULL, `albumName` TEXT, tokenize=unicode61, content=`song`)",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_BEFORE_UPDATE BEFORE UPDATE ON `song` BEGIN DELETE FROM `song_fts` WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_BEFORE_DELETE BEFORE DELETE ON `song` BEGIN DELETE FROM `song_fts` WHERE `docid`=OLD.`rowid`; END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_AFTER_UPDATE AFTER UPDATE ON `song` BEGIN INSERT INTO `song_fts`(`docid`, `title`, `albumName`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`albumName`); END",
            )
            db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_song_fts_AFTER_INSERT AFTER INSERT ON `song` BEGIN INSERT INTO `song_fts`(`docid`, `title`, `albumName`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`albumName`); END",
            )
            db.execSQL("INSERT INTO `song_fts`(`song_fts`) VALUES('rebuild')")
        }
    }

/** Adiciona índices nas colunas quentes de filtro/ordenação (biblioteca, downloads, playlists e sync). */
private val MIGRATION_42_43 =
    object : Migration(42, 43) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Criado fora do schema pelo DatabaseCallback.onOpen; recriado automaticamente na próxima abertura.
            db.execSQL("DROP INDEX IF EXISTS `index_playlist_browseId`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_dateDownload` ON `song` (`dateDownload`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_isLocal` ON `song` (`isLocal`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_likedYtm` ON `song` (`likedYtm`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_song_likedSpotify` ON `song` (`likedSpotify`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_artist_name` ON `artist` (`name`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_artist_blockedAt` ON `artist` (`blockedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_artist_bookmarkedAt` ON `artist` (`bookmarkedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_bookmarkedAt` ON `album` (`bookmarkedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_bookmarkedAt` ON `playlist` (`bookmarkedAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_song_map_playlistId_position` ON `playlist_song_map` (`playlistId`, `position`)")
        }
    }