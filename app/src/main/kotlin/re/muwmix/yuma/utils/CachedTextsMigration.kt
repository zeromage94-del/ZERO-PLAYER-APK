/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import re.muwmix.yuma.spotify.library.SpotifyCacheStore
import java.io.File

/**
 * Tira dos ajustes o que era só cópia de páginas da rede e enchia o arquivo (de 750 KB para menos de 10 KB).
 * Nenhum ajuste, login ou chave passa por aqui.
 */
internal class CachedTextsMigration(
    cacheDirectory: File,
) : DataMigration<Preferences> {
    constructor(context: Context) : this(context.cacheDir)

    private val releases = ReleasesCache(cacheDirectory)
    private val pages = PageCache(cacheDirectory)

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = moved.any { it in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences {
        currentData[StableReleases]?.let { releases.write(isPreview = false, json = it) }
        currentData[PreviewReleases]?.let { releases.write(isPreview = true, json = it) }
        currentData[SpotifyPlaylists]?.let { pages.saveText(PageSource.SPOTIFY, SpotifyCacheStore.PLAYLISTS, it) }
        currentData[SpotifyLikedSongs]?.let { pages.saveText(PageSource.SPOTIFY, SpotifyCacheStore.LIKED_SONGS, it) }
        return currentData.toMutablePreferences().apply { moved.forEach { remove(it) } }
    }

    override suspend fun cleanUp() = Unit

    private companion object {
        val StableReleases = stringPreferencesKey("github_releases_json")
        val PreviewReleases = stringPreferencesKey("github_canary_releases_json")
        val SpotifyPlaylists = stringPreferencesKey("spotify_library_playlists_cache")
        val SpotifyLikedSongs = stringPreferencesKey("spotify_liked_songs_cache")

        val moved: List<Preferences.Key<*>> =
            listOf(
                StableReleases,
                PreviewReleases,
                stringPreferencesKey("github_releases_fingerprint"),
                stringPreferencesKey("github_canary_releases_fingerprint"),
                SpotifyPlaylists,
                SpotifyLikedSongs,
                stringPreferencesKey("spotify_profile_recent_items_json"),
                stringPreferencesKey("spotify_profile_top_tracks_json"),
                stringPreferencesKey("spotify_profile_artists_json"),
                stringPreferencesKey("spotify_profile_sections_json"),
                longPreferencesKey("spotify_profile_cache_ts"),
            )
    }
}
