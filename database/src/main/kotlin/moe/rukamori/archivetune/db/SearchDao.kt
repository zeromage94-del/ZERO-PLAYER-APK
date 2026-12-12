/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RoomWarnings
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.Song

@Dao
interface SearchDao {
    @Transaction
    @Query("SELECT * FROM song WHERE title LIKE '%' || :query || '%' AND inLibrary IS NOT NULL LIMIT :previewSize")
    fun searchSongsInternal(
        query: String,
        previewSize: Int = Int.MAX_VALUE,
    ): Flow<List<Song>>

    /**
     * Título por FTS4 `unicode61` (ignora acento: "cafe" acha "Café"), título por substring (como
     * antes) ou nome de qualquer artista da faixa.
     */
    @Transaction
    @Query(
        """
        SELECT song.* FROM song
        WHERE song.inLibrary IS NOT NULL AND (
            song.rowid IN (SELECT docid FROM song_fts WHERE song_fts MATCH :ftsQuery)
            OR song.title LIKE '%' || :query || '%'
            OR EXISTS (
                SELECT 1 FROM song_artist_map JOIN artist ON artist.id = song_artist_map.artistId
                WHERE song_artist_map.songId = song.id AND artist.name LIKE '%' || :query || '%'
            )
        )
        LIMIT :previewSize
        """,
    )
    fun searchSongsFtsInternal(
        query: String,
        ftsQuery: String,
        previewSize: Int = Int.MAX_VALUE,
    ): Flow<List<Song>>

    fun searchSongs(
        query: String,
        previewSize: Int = Int.MAX_VALUE,
    ): Flow<List<Song>> {
        val ftsQuery = FtsQuerySanitizer.toFtsPrefixQuery(query) ?: return searchSongsInternal(query, previewSize)
        return searchSongsFtsInternal(query, ftsQuery, previewSize)
    }

    @Query("SELECT COUNT(1) FROM song WHERE title LIKE '%' || :query || '%' AND inLibrary IS NOT NULL")
    suspend fun searchSongsCountInternal(query: String): Int

    @Query(
        """
        SELECT COUNT(1) FROM song
        WHERE song.inLibrary IS NOT NULL AND (
            song.rowid IN (SELECT docid FROM song_fts WHERE song_fts MATCH :ftsQuery)
            OR song.title LIKE '%' || :query || '%'
            OR EXISTS (
                SELECT 1 FROM song_artist_map JOIN artist ON artist.id = song_artist_map.artistId
                WHERE song_artist_map.songId = song.id AND artist.name LIKE '%' || :query || '%'
            )
        )
        """,
    )
    suspend fun searchSongsFtsCountInternal(
        query: String,
        ftsQuery: String,
    ): Int

    suspend fun searchSongsCount(query: String): Int {
        val ftsQuery = FtsQuerySanitizer.toFtsPrefixQuery(query) ?: return searchSongsCountInternal(query)
        return searchSongsFtsCountInternal(query, ftsQuery)
    }

    @Transaction
    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        "SELECT *, (SELECT COUNT(1) FROM song_artist_map JOIN song ON song_artist_map.songId = song.id WHERE artistId = artist.id AND song.inLibrary IS NOT NULL) AS songCount FROM artist WHERE name LIKE '%' || :query || '%' AND songCount > 0 LIMIT :previewSize",
    )
    fun searchArtists(
        query: String,
        previewSize: Int = Int.MAX_VALUE,
    ): Flow<List<Artist>>

    @Query(
        "SELECT COUNT(1) FROM artist WHERE name LIKE '%' || :query || '%' AND EXISTS(SELECT 1 FROM song_artist_map JOIN song ON song_artist_map.songId = song.id WHERE artistId = artist.id AND song.inLibrary IS NOT NULL)",
    )
    suspend fun searchArtistsCount(query: String): Int

    @Transaction
    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        "SELECT * FROM album WHERE title LIKE '%' || :query || '%' AND EXISTS(SELECT * FROM song WHERE song.albumId = album.id AND song.inLibrary IS NOT NULL) LIMIT :previewSize",
    )
    fun searchAlbums(
        query: String,
        previewSize: Int = Int.MAX_VALUE,
    ): Flow<List<Album>>

    @Query(
        "SELECT COUNT(1) FROM album WHERE title LIKE '%' || :query || '%' AND EXISTS(SELECT 1 FROM song WHERE song.albumId = album.id AND song.inLibrary IS NOT NULL)",
    )
    suspend fun searchAlbumsCount(query: String): Int

    @Transaction
    @Query(
        "SELECT *, (SELECT COUNT(*) FROM playlist_song_map WHERE playlistId = playlist.id) AS songCount FROM playlist WHERE name LIKE '%' || :query || '%' LIMIT :previewSize",
    )
    fun searchPlaylists(
        query: String,
        previewSize: Int = Int.MAX_VALUE,
    ): Flow<List<Playlist>>

    @Query("SELECT COUNT(1) FROM playlist WHERE name LIKE '%' || :query || '%'")
    suspend fun searchPlaylistsCount(query: String): Int
}
