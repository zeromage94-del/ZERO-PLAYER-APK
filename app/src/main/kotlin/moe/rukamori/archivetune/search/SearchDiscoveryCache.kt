/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.search

import android.content.Context
import com.google.common.collect.ImmutableList
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.BrowseEndpoint
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.pages.MoodAndGenres
import moe.rukamori.archivetune.utils.reportException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CachedMoodAndGenreItem(
    val title: String,
    val stripeColor: Long,
    val endpoint: BrowseEndpoint,
)

@Serializable
data class SearchDiscoverySnapshot(
    val moodAndGenres: List<CachedMoodAndGenreItem> = emptyList(),
    val suggestedSongs: List<SongItem> = emptyList(),
    val trendingAlbums: List<AlbumItem> = emptyList(),
    val suggestedArtists: List<ArtistItem> = emptyList(),
) {
    fun toUiModel(): SearchDiscoveryUiModel =
        SearchDiscoveryUiModel(
            moodAndGenres =
                ImmutableList.copyOf(
                    moodAndGenres.map { item ->
                        MoodAndGenres.Item(
                            title = item.title,
                            stripeColor = item.stripeColor,
                            endpoint = item.endpoint,
                        )
                    },
                ),
            suggestedSongs = ImmutableList.copyOf(suggestedSongs),
            trendingAlbums = ImmutableList.copyOf(trendingAlbums),
            suggestedArtists = ImmutableList.copyOf(suggestedArtists),
        )

    companion object {
        fun fromUiModel(model: SearchDiscoveryUiModel): SearchDiscoverySnapshot =
            SearchDiscoverySnapshot(
                moodAndGenres =
                    model.moodAndGenres.map { item ->
                        CachedMoodAndGenreItem(
                            title = item.title,
                            stripeColor = item.stripeColor,
                            endpoint = item.endpoint,
                        )
                    },
                suggestedSongs = model.suggestedSongs.toList(),
                trendingAlbums = model.trendingAlbums.toList(),
                suggestedArtists = model.suggestedArtists.toList(),
            )
    }
}

@Singleton
class SearchDiscoveryCache
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val prefs by lazy {
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        }

        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        suspend fun load(): SearchDiscoveryUiModel? =
            withContext(Dispatchers.IO) {
                val raw =
                    try {
                        prefs.getString(KEY_SNAPSHOT, null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                        return@withContext null
                    } ?: return@withContext null

                try {
                    val snapshot = json.decodeFromString(SearchDiscoverySnapshot.serializer(), raw)
                    snapshot.toUiModel().takeUnless { it.isEmpty }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                    clear()
                    null
                }
            }

        suspend fun save(model: SearchDiscoveryUiModel) =
            withContext(Dispatchers.IO) {
                if (model.isEmpty) return@withContext
                try {
                    val encoded =
                        json.encodeToString(
                            SearchDiscoverySnapshot.serializer(),
                            SearchDiscoverySnapshot.fromUiModel(model),
                        )
                    prefs.edit().putString(KEY_SNAPSHOT, encoded).apply()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                }
            }

        suspend fun clear() =
            withContext(Dispatchers.IO) {
                try {
                    prefs.edit().remove(KEY_SNAPSHOT).apply()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportException(e)
                }
            }

        companion object {
            private const val PREFERENCES_NAME = "search_discovery_cache"
            private const val KEY_SNAPSHOT = "cached_search_discovery_snapshot"
        }
    }
