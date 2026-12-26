/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

@file:Suppress("DEPRECATION")

package re.muwmix.yuma.playback.host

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
import re.muwmix.yuma.constants.AudioQuality
import re.muwmix.yuma.constants.AudioQualityKey
import re.muwmix.yuma.constants.CommunityCustomServerUrlKey
import re.muwmix.yuma.constants.CommunityLosslessBackendKey
import re.muwmix.yuma.constants.EnableCommunityLosslessKey
import re.muwmix.yuma.constants.EnableQobuzKey
import re.muwmix.yuma.constants.FlacStreamingQualityKey
import re.muwmix.yuma.constants.LosslessProviderOrderKey
import re.muwmix.yuma.constants.MemoryCacheToggleKey
import re.muwmix.yuma.constants.MonochromeSessionTokenKey
import re.muwmix.yuma.constants.PlaybackSource
import re.muwmix.yuma.constants.PlaybackSourceKey
import re.muwmix.yuma.constants.PlayerStreamClient
import re.muwmix.yuma.constants.PlayerStreamClientKey
import re.muwmix.yuma.utils.StreamUrlCache
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.FormatEntity
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.spotify.SpotifyPlaceholders
import re.muwmix.yuma.utils.LikeSourceResolver
import re.muwmix.yuma.playback.EqSettings
import re.muwmix.yuma.playback.resolvers.formatForSource
import re.muwmix.yuma.utils.enumPreference
import re.muwmix.yuma.utils.getAsync
import re.muwmix.yuma.utils.preference
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
internal class ServiceConfigCollector(
    private val context: Context,
    private val scope: CoroutineScope,
    private val database: MusicDatabase,
    private val dataStore: DataStore<Preferences>,
    private val actualPlaybackSources: StateFlow<Map<String, PlaybackSource>> = MutableStateFlow(emptyMap()),
    private val onFlacStreamingQualityChanged: () -> Unit = {},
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
        scope.launch(Dispatchers.IO) {
            dataStore.data
                .map { prefs ->
                    listOf(
                        prefs[FlacStreamingQualityKey],
                        prefs[EnableCommunityLosslessKey],
                        prefs[CommunityLosslessBackendKey],
                        prefs[CommunityCustomServerUrlKey],
                        prefs[MonochromeSessionTokenKey],
                        prefs[EnableQobuzKey],
                        prefs[LosslessProviderOrderKey],
                    )
                }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    onFlacStreamingQualityChanged()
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
                // Uma faixa do Spotify toca com o ID do YouTube: a origem fica registrada sob ele, e o par só aparece
                // depois de resolvido, por isso entra na chave (o formato é relido quando ele chega).
                val streamId = SpotifyPlaceholders.streamIdFor(id)
                Triple(id, actualSources[id] ?: actualSources[streamId] ?: selectedSource, streamId)
            }
        }.distinctUntilChanged().flatMapLatest { target ->
            if (target == null) {
                kotlinx.coroutines.flow.flowOf(null)
            } else {
                val rawId = target.first
                val resolvedId =
                    if (SpotifyPlaceholders.isPlaceholder(rawId)) {
                        // Só o par já encontrado: esta leitura roda a cada faixa e não pode disparar busca no YouTube.
                        val ytId = target.third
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
                if (rawId != resolvedId && target.second == PlaybackSource.FLAC) {
                    database.formatForSource(rawId, target.second).flatMapLatest { direct ->
                        if (direct != null) kotlinx.coroutines.flow.flowOf(direct)
                        else database.formatForSource(resolvedId, target.second)
                    }
                } else {
                    database.formatForSource(resolvedId, target.second)
                }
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
