/*
 * Zero Player Android — Portable Library Sync (PC <-> Android)
 * Schema compatível com library_sync.py do Zero Music PC (ZeroMusicSync v1).
 */
package moe.rukamori.archivetune.library

import org.json.JSONArray
import org.json.JSONObject

data class PortableSyncTrack(
    val title: String,
    val artist: String,
    val album: String = "",
    val isrc: String = "",
    val url: String = "",
) {
    fun dedupKey(): String {
        val cleanIsrc = isrc.trim().uppercase()
        if (cleanIsrc.isNotEmpty()) return "isrc:$cleanIsrc"
        return "txt:${artist.trim().lowercase()}|${title.trim().lowercase()}"
    }
}

data class PortableSyncPlaylist(
    val name: String,
    val tracks: List<PortableSyncTrack>,
)

data class PortableSyncBundle(
    val version: Int = SyncVersion,
    val source: String = "android",
    val favorites: List<PortableSyncTrack>,
    val playlists: List<PortableSyncPlaylist> = emptyList(),
)

private const val SyncAppId = "ZeroMusicSync"
private const val SyncVersion = 1

object LibrarySyncPort {
    fun exportJson(
        favorites: List<PortableSyncTrack>,
        playlists: List<PortableSyncPlaylist> = emptyList(),
        exportedAtEpochSec: Long = System.currentTimeMillis() / 1000L,
    ): String {
        val seenFav = LinkedHashSet<String>()
        val favArray = JSONArray()
        favorites.forEach { raw ->
            val t = raw.normalized()
            if (t.title.isNotEmpty() && seenFav.add(t.dedupKey())) {
                favArray.put(t.toJson())
            }
        }

        val plArray = JSONArray()
        playlists.forEach { pl ->
            val cleanName = pl.name.trim()
            if (cleanName.isEmpty()) return@forEach
            val seenTrack = LinkedHashSet<String>()
            val trArray = JSONArray()
            pl.tracks.forEach { raw ->
                val t = raw.normalized()
                if (t.title.isNotEmpty() && seenTrack.add(t.dedupKey())) {
                    trArray.put(t.toJson())
                }
            }
            plArray.put(
                JSONObject()
                    .put("name", cleanName)
                    .put("tracks", trArray),
            )
        }

        return JSONObject()
            .put("app", SyncAppId)
            .put("version", SyncVersion)
            .put("source", "android")
            .put("exportedAt", exportedAtEpochSec)
            .put("favorites", favArray)
            .put("playlists", plArray)
            .toString(2)
    }

    fun parseImportJson(rawJson: String): PortableSyncBundle {
        val root = JSONObject(rawJson)
        require(root.optString("app") == SyncAppId) {
            "Arquivo não é um pacote compatível ZeroMusicSync."
        }
        val favs = parseTracksArray(root.optJSONArray("favorites"))
        val playlists = buildList {
            val arr = root.optJSONArray("playlists") ?: return@buildList
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                add(PortableSyncPlaylist(name = name, tracks = parseTracksArray(obj.optJSONArray("tracks"))))
            }
        }
        return PortableSyncBundle(
            version = root.optInt("version", SyncVersion),
            source = root.optString("source", ""),
            favorites = favs,
            playlists = playlists,
        )
    }

    /** Mescla não destrutiva: preserva sempre todos os favoritos atuais do usuário. */
    fun mergeFavoritesNonDestructive(
        existing: List<PortableSyncTrack>,
        incoming: List<PortableSyncTrack>,
    ): Pair<List<PortableSyncTrack>, Int> {
        val out = existing.toMutableList()
        val seen = existing.map { it.normalized().dedupKey() }.toMutableSet()
        var added = 0
        incoming.forEach { raw ->
            val norm = raw.normalized()
            if (norm.title.isNotEmpty() && seen.add(norm.dedupKey())) {
                out.add(norm)
                added += 1
            }
        }
        return out to added
    }

    private fun parseTracksArray(arr: JSONArray?): List<PortableSyncTrack> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                if (title.isEmpty()) continue
                add(
                    PortableSyncTrack(
                        title = title,
                        artist = obj.optString("artist").trim(),
                        album = obj.optString("album").trim(),
                        isrc = obj.optString("isrc").trim().uppercase(),
                        url = obj.optString("url").trim(),
                    ),
                )
            }
        }
    }

    private fun PortableSyncTrack.normalized() =
        copy(
            title = title.trim(),
            artist = artist.trim(),
            album = album.trim(),
            isrc = isrc.trim().uppercase(),
            url = url.trim(),
        )

    private fun PortableSyncTrack.toJson(): JSONObject =
        JSONObject()
            .put("title", title)
            .put("artist", artist)
            .put("album", album)
            .put("isrc", isrc)
            .put("url", url)
}
