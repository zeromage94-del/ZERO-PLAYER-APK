/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:Suppress("DEPRECATION")

package moe.rukamori.archivetune.playback.host

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.MemoryCacheToggleKey
import moe.rukamori.archivetune.constants.PlaybackSource
import moe.rukamori.archivetune.constants.PlaybackSourceKey
import moe.rukamori.archivetune.constants.PlayerStreamClient
import moe.rukamori.archivetune.constants.PlayerStreamClientKey
import moe.rukamori.archivetune.utils.StreamUrlCache
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.spotify.SpotifyPlaceholders
import moe.rukamori.archivetune.utils.LikeSourceResolver
import moe.rukamori.archivetune.playback.EqSettings
import moe.rukamori.archivetune.playback.resolvers.formatForSource
import moe.rukamori.archivetune.utils.enumPreference
import moe.rukamori.archivetune.utils.getAsync
import moe.rukamori.archivetune.utils.preference
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
internal class ServiceConfigCollector(
    private val context: Context,
    private val scope: CoroutineScope,
    private val database: MusicDatabase,
    private val dataStore: DataStore<Preferences>,
    private val actualPlaybackSources: StateFlow<Map<String, PlaybackSource>> = MutableStateFlow(emptyMap()),
) {
    val audioQuality by enumPreference(
        context,
        AudioQualityKey,
        AudioQuality.AUTO,
    )
    val preferredStreamClient by enumPreference(
        context,
        PlayerStreamClientKey,
        PlayerStreamClient.ANDROID_VR,
    )
    val enableMemoryCache by preference(
        context,
        MemoryCacheToggleKey,
        true,
    )

    init {
        scope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[AudioQualityKey] }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    StreamUrlCache.clearStreamUrls()
                }
        }
    }

    val currentMediaMetadata = MutableStateFlow<MediaMetadata?>(null)

    val currentSong: StateFlow<Song?> =
        currentMediaMetadata
            .flatMapLatest { mediaMetadata ->
                if (mediaMetadata == null) {
                    kotlinx.coroutines.flow.flowOf(null)
                } else {
                    val cleanSpotifyId = LikeSourceResolver.extractCleanSpotifyId(mediaMetadata.spotifyTrackId ?: mediaMetadata.id)
                    database.songByMetadata(
                        songId = mediaMetadata.id,
                        spotifyId = cleanSpotifyId,
                        isrc = mediaMetadata.isrc?.takeIf { it.isNotBlank() },
                    )
                }
            }.flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Lazily, null)

    val currentFormat: Flow<FormatEntity?> =
        combine(
            currentMediaMetadata,
            dataStore.data.map { it[PlaybackSourceKey]?.toEnum(PlaybackSource.YT_MUSIC) ?: PlaybackSource.YT_MUSIC },
            actualPlaybackSources,
        ) { metadata, selectedSource, actualSources ->
            val id = metadata?.id
            if (id == null) {
                null
            } else {
                val effective = actualSources[id] ?: selectedSource
                id to effective
            }
        }.distinctUntilChanged().flatMapLatest { target ->
            if (target == null) {
                kotlinx.coroutines.flow.flowOf(null)
            } else {
                val rawId = target.first
                val resolvedId =
                    if (SpotifyPlaceholders.isPlaceholder(rawId)) {
                        val ytId = SpotifyPlaceholders.youtubeIdFor(rawId)
                        if (ytId != rawId) {
                            ytId
                        } else {
                            val cleanSpotifyId = LikeSourceResolver.extractCleanSpotifyId(rawId) ?: rawId
                            database.getSpotifyMatch(cleanSpotifyId)?.youtubeId
                                ?: database.getSpotifyMatch(rawId)?.youtubeId
                                ?: rawId
                        }
                    } else {
                        rawId
                    }
                database.formatForSource(resolvedId, target.second)
            }
        }.flowOn(Dispatchers.IO)

    val desiredEqSettings =
        MutableStateFlow(
            EqSettings(
                enabled = false,
                bandLevelsMb = emptyList(),
                outputGainEnabled = false,
                outputGainMb = 0,
                bassBoostEnabled = false,
                bassBoostStrength = 0,
                virtualizerEnabled = false,
                virtualizerStrength = 0,
            ),
        )
}
