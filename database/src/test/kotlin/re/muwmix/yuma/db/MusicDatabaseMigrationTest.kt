package re.muwmix.yuma.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.json.JSONObject
import re.muwmix.yuma.db.entities.AlbumArtistMap
import re.muwmix.yuma.db.entities.AlbumEntity
import re.muwmix.yuma.db.entities.ArtistEntity
import re.muwmix.yuma.db.entities.SongArtistMap
import re.muwmix.yuma.innertube.models.AlbumItem
import re.muwmix.yuma.innertube.models.Artist
import re.muwmix.yuma.innertube.pages.AlbumPage
import java.io.File

/**
 * Upgrades real on-disk databases created from the exported Room schemas to the current
 * version through [InternalDatabase.newInstance] (the production path), and checks that
 * user data survives (no destructive fallback), FTS4 search works (v42: unicode61, sem acento)
 * and v41 indices exist.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MusicDatabaseMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var database: MusicDatabase? = null

    @Before
    fun setUp() {
        deleteDatabaseFiles()
    }

    @After
    fun tearDown() {
        database?.close()
        deleteDatabaseFiles()
    }

    @Test
    fun everyVersionFrom1ToCurrentHasContinuousMigrationChain() {
        val currentVersion = InternalDatabase.SCHEMA_VERSION
        val migrationsByStart = InternalDatabase.allMigrations(context).groupBy { it.startVersion }
        for (start in 1 until currentVersion) {
            var current = start
            var steps = 0
            while (current < currentVersion && steps < 50) {
                val next = migrationsByStart[current]?.maxByOrNull { it.endVersion }
                assertNotNull("Missing migration path from version $current (starting from $start)", next)
                current = next!!.endVersion
                steps++
            }
            assertEquals("Migration chain from $start did not reach $currentVersion", currentVersion, current)
        }
    }

    @Test
    fun version37UpgradesToCurrentWithoutDataLoss() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(37) { seedLibrary() }

            assertMigratedLibrary(openMigratedDatabase())
        }

    @Test
    fun version39UpgradesToCurrentThroughExplicitFtsMigration() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(39) { seedLibrary() }

            assertMigratedLibrary(openMigratedDatabase())
        }

    @Test
    fun version40UpgradesToCurrentAddingIndices() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(40) { seedLibrary() }

            assertMigratedLibrary(openMigratedDatabase())
        }

    @Test
    fun version41UpgradesToCurrentRebuildingFtsWithUnicode61() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(41) { seedLibrary() }

            assertMigratedLibrary(openMigratedDatabase())
        }

    @Test
    fun version42UpgradesToCurrentAddingHotQueryIndices() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(42) { seedLibrary() }

            assertMigratedLibrary(openMigratedDatabase())
        }

    /** Every real installation has this index: DatabaseCallback.onOpen creates it outside the Room schema. */
    @Test
    fun upgradeWithRuntimePlaylistIndexDoesNotNeedSchemaRepair() =
        runBlocking(Dispatchers.IO) {
            listOf(38, 39, 40, 41, 42).forEach { version ->
                ShadowLog.clear()
                createDatabaseFromSchema(version) {
                    seedLibrary()
                    execSQL(
                        "CREATE UNIQUE INDEX index_playlist_browseId ON playlist (browseId) WHERE browseId IS NOT NULL",
                    )
                }

                assertMigratedLibrary(openMigratedDatabase())

                val errors = ShadowLog.getLogsForTag("MusicDatabase").filter { it.type == Log.ERROR }.map { it.msg }
                assertEquals("v$version must migrate without the repair fallback", emptyList<String>(), errors)
                database?.close()
                database = null
                deleteDatabaseFiles()
            }
        }

    @Test
    fun localSearchIgnoresAccentsAndMatchesArtistNames() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(41) { seedLibrary() }
            val db = openMigratedDatabase()
            val sqlite = db.openHelper.writableDatabase
            sqlite.execSQL("UPDATE song SET inLibrary = 1")
            sqlite.execSQL("INSERT INTO artist (id, name, lastUpdateTime, isLocal) VALUES ('a1', 'Zeca Pagodinho', 0, 0)")
            sqlite.execSQL("INSERT INTO song_artist_map (songId, artistId, position) VALUES ('s3', 'a1', 0)")

            assertEquals(listOf("s0"), db.searchSongs("cafe").first().map { it.id })
            assertEquals(listOf("s0"), db.searchSongs("CAFÉ").first().map { it.id })
            assertEquals(listOf("s3"), db.searchSongs("pagodinho").first().map { it.id })
            assertEquals(1, db.searchSongsCount("cafe"))
            // Substring no meio da palavra continua funcionando (LIKE), como antes do FTS.
            assertEquals(listOf("s3"), db.searchSongs("amma").first().map { it.id })
        }

    @Test
    fun upgradeKeepsABackupOfThePreviousDatabaseFile() {
        createDatabaseFromSchema(39) { seedLibrary() }

        openMigratedDatabase()

        val backup = context.getDatabasePath(InternalDatabase.DB_NAME + InternalDatabase.UPGRADE_BACKUP_SUFFIX)
        assertTrue("backup file should exist after an upgrade", backup.exists() && backup.length() > 0)
    }

    @Test
    fun schemaRepairRebuildsTableWithoutCorruptingChildForeignKeys() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(42) {
                seedLibrary()
                execSQL("INSERT INTO artist (id, name, lastUpdateTime, isLocal) VALUES ('a1', 'Artist One', 0, 0)")
                execSQL("INSERT INTO song_artist_map (songId, artistId, position) VALUES ('s1', 'a1', 0)")
                // Trigger SchemaTools repair on parent table `song` by adding an unexpected column.
                execSQL("ALTER TABLE song ADD COLUMN unexpected_stale_col TEXT")
            }

            val db = openMigratedDatabase()
            assertMigratedLibrary(db)

            val sqlite = db.openHelper.writableDatabase
            assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM song_artist_map WHERE songId = 's1' AND artistId = 'a1'"))
            assertNoCorruptedForeignKeys(sqlite)
        }

    @Test
    fun updateAlbumDoesNotDeleteArtistEntityOrCascadeOtherSongs() =
        runBlocking(Dispatchers.IO) {
            createDatabaseFromSchema(42) { seedLibrary() }
            val db = openMigratedDatabase()
            val sqlite = db.openHelper.writableDatabase

            val artist1 = ArtistEntity(id = "art1", name = "Primary Artist")
            val artist2 = ArtistEntity(id = "art2", name = "Featured Artist")
            val album = AlbumEntity(id = "alb1", title = "Collab Album", songCount = 1, duration = 180)
            db.insert(artist1)
            db.insert(artist2)
            db.insert(album)
            db.insert(AlbumArtistMap(albumId = "alb1", artistId = "art1", order = 0))
            db.insert(AlbumArtistMap(albumId = "alb1", artistId = "art2", order = 1))
            db.insert(SongArtistMap(songId = "s2", artistId = "art2", position = 0))

            val updatedPage = AlbumPage(
                album = AlbumItem(
                    browseId = "alb1",
                    playlistId = "PL_alb1",
                    title = "Collab Album",
                    artists = listOf(Artist(name = "Primary Artist", id = "art1")),
                    thumbnail = "https://example.com/thumb.jpg",
                ),
                songs = emptyList(),
                otherVersions = emptyList(),
            )

            db.update(album, updatedPage, listOf(artist1, artist2))

            assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM artist WHERE id = 'art2'"))
            assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM song_artist_map WHERE songId = 's2' AND artistId = 'art2'"))
            assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM album_artist_map WHERE albumId = 'alb1' AND artistId = 'art1'"))
            assertEquals(0L, sqlite.longFor("SELECT COUNT(*) FROM album_artist_map WHERE albumId = 'alb1' AND artistId = 'art2'"))
        }

    /**
     * Builds an on-disk database exactly as Room would have at [version], from the exported
     * schema JSON (same steps as room-testing's MigrationTestHelper.createDatabase, which
     * rejects Windows paths in room-testing 2.8.4).
     */
    private fun createDatabaseFromSchema(
        version: Int,
        seed: SQLiteDatabase.() -> Unit,
    ) {
        val schema =
            JSONObject(File("schemas/${InternalDatabase::class.java.canonicalName}/$version.json").readText())
                .getJSONObject("database")
        val file = context.getDatabasePath(InternalDatabase.DB_NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    for (j in 0 until indices.length()) {
                        db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                }
                entity.optJSONArray("contentSyncTriggers")?.let { triggers ->
                    for (j in 0 until triggers.length()) db.execSQL(triggers.getString(j))
                }
            }
            schema.optJSONArray("views")?.let { views ->
                for (i in 0 until views.length()) {
                    val view = views.getJSONObject(i)
                    db.execSQL(view.getString("createSql").replace("\${VIEW_NAME}", view.getString("viewName")))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = version
            db.seed()
        }
    }

    private fun SQLiteDatabase.seedLibrary() {
        listOf(
            Triple("s0", "Café Noir", null),
            Triple("s1", "Alpha Song", "ISRC0001"),
            Triple("s2", "Beta Song", "ISRC0002"),
            Triple("s3", "Gamma Tune", null),
        ).forEach { (id, title, isrc) ->
            execSQL(
                "INSERT INTO song (id, title, duration, liked, totalPlayTime, albumName, isrc) VALUES (?, ?, 180, 1, 0, 'Greek Album', ?)",
                arrayOf<Any?>(id, title, isrc),
            )
        }
        execSQL("INSERT INTO playlist (id, name, browseId) VALUES ('local', 'Mine', 'PL1')")
        execSQL(
            "INSERT INTO playlist_song_map (playlistId, songId, position) VALUES ('local', 's2', 0), ('local', 's1', 1)",
        )
        execSQL("INSERT INTO event (songId, timestamp, playTime) VALUES ('s1', 1700000000000, 42000)")
    }

    private suspend fun assertMigratedLibrary(db: MusicDatabase) {
        val sqlite = db.openHelper.writableDatabase
        assertEquals(InternalDatabase.SCHEMA_VERSION, sqlite.version)

        // No destructive fallback: everything seeded before the upgrade is still there.
        assertEquals(4L, sqlite.longFor("SELECT COUNT(*) FROM song"))
        assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM event"))
        val playlist = db.getPlaylistById("local")
        assertNotNull(playlist)
        assertEquals("Mine", playlist!!.playlist.name)
        assertEquals(listOf("s2", "s1"), db.playlistSongMaps("local", 0).map { it.songId })

        // FTS4 index rebuilt from existing rows.
        assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'Alpha'"))
        assertEquals(4L, sqlite.longFor("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'Greek'"))
        // unicode61 remove acentos: "cafe" acha "Café".
        assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'cafe'"))

        // Content-sync triggers keep FTS current for new rows.
        sqlite.execSQL("INSERT INTO song (id, title, duration, liked, totalPlayTime) VALUES ('s4', 'Delta Track', 200, 0, 0)")
        assertEquals(1L, sqlite.longFor("SELECT COUNT(*) FROM song_fts WHERE song_fts MATCH 'Delta'"))

        val indices =
            sqlite.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        listOf(
            "index_song_isrc",
            "index_song_liked",
            "index_song_inLibrary",
            "index_song_dateDownload",
            "index_song_isLocal",
            "index_song_likedYtm",
            "index_song_likedSpotify",
            "index_artist_name",
            "index_artist_blockedAt",
            "index_artist_bookmarkedAt",
            "index_album_bookmarkedAt",
            "index_playlist_bookmarkedAt",
            "index_playlist_song_map_playlistId_position",
            "index_event_timestamp",
        ).forEach {
            assertTrue("missing $it in $indices", it in indices)
        }
        assertNoCorruptedForeignKeys(sqlite)
    }

    private fun assertNoCorruptedForeignKeys(sqlite: SupportSQLiteDatabase) {
        val tables =
            sqlite.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        for (table in tables) {
            sqlite.query("PRAGMA foreign_key_list(`$table`)").use { cursor ->
                val tableCol = cursor.getColumnIndex("table")
                while (cursor.moveToNext()) {
                    val target = cursor.getString(tableCol)
                    assertTrue(
                        "Table $table has corrupted FK target '$target'",
                        !target.startsWith("_old_") && !target.startsWith("_new_"),
                    )
                }
            }
        }
    }

    private fun SupportSQLiteDatabase.longFor(sql: String): Long =
        query(sql).use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }

    private fun openMigratedDatabase(): MusicDatabase = InternalDatabase.newInstance(context).also { database = it }

    private fun deleteDatabaseFiles() {
        context.deleteDatabase(InternalDatabase.DB_NAME)
        listOf("", "-wal", "-shm").forEach { suffix ->
            context.getDatabasePath(InternalDatabase.DB_NAME + suffix + InternalDatabase.UPGRADE_BACKUP_SUFFIX).delete()
        }
    }
}
