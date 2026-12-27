package re.muwmix.yuma.spotify

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import re.muwmix.yuma.models.SpotifyRecentItem
import re.muwmix.yuma.spotify.models.SpotifyArtist
import re.muwmix.yuma.spotify.models.SpotifyTrack
import re.muwmix.yuma.utils.PageCache
import re.muwmix.yuma.utils.PageSource
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class SpotifyProfileCachedData(
    val recentItems: List<SpotifyRecentItem> = emptyList(),
    val topTracks: List<SpotifyTrack> = emptyList(),
    val frequentArtists: List<SpotifyArtist> = emptyList(),
    val sections: List<SpotifyHomeSection> = emptyList(),
    val timestamp: Long = 0L,
)

/** O último Início do Spotify, inteiro: reabrir mostra a mesma tela, e não um resumo dela. */
@Singleton
class SpotifyProfileCache @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val pages by lazy { PageCache(context.cacheDir) }

    suspend fun restore(): SpotifyProfileCachedData =
        pages.load(PageSource.SPOTIFY, HOME, SpotifyProfileCachedData.serializer()) ?: SpotifyProfileCachedData()

    suspend fun persist(data: SpotifyProfileCachedData) =
        pages.save(PageSource.SPOTIFY, HOME, SpotifyProfileCachedData.serializer(), data)

    /** Sair da conta apaga todas as páginas do Spotify guardadas, não só o Início. */
    suspend fun clearCache() = pages.clear(PageSource.SPOTIFY)

    private companion object {
        const val HOME = "home"
    }
}
