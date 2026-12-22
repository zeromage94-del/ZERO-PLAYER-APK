/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.library

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import re.muwmix.yuma.ai.AiServiceException
import re.muwmix.yuma.ai.AiTask
import re.muwmix.yuma.ai.AiTextService
import re.muwmix.yuma.ai.readAiConfig
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.pages.SearchResult
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.playlistcopy.CopyTrack
import re.muwmix.yuma.playlistcopy.PlaylistCopyWriter
import re.muwmix.yuma.utils.dataStore
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

/** O que a IA sugeriu para o pedido. [minutes] e [count] só vêm quando o pedido diz a duração ou a quantidade. */
internal data class AiPlaylistPlan(
    val name: String,
    val songs: List<AiPlaylistSong>,
    val minutes: Int?,
    val count: Int?,
)

internal data class AiPlaylistSong(
    val title: String,
    val artist: String,
)

data class AiPlaylistResult(
    val playlistId: String,
    val name: String,
    val songCount: Int,
)

/** Cria uma playlist do app a partir de um pedido escrito, ex.: "sertanejo animado para viagem, 2 horas". */
class CreateAiPlaylistUseCase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val playlistWriter: PlaylistCopyWriter,
    ) {
        /** Null se nenhuma música sugerida existe no YouTube Music. Falha se a IA não responder. */
        suspend operator fun invoke(
            request: String,
            onSearchProgress: (searched: Int, total: Int) -> Unit,
        ): AiPlaylistResult? {
            val plan = requestPlan(request)
            val hideExplicit = context.dataStore.data.first()[HideExplicitKey] ?: false
            val found = searchSongs(plan, hideExplicit, onSearchProgress)
            val selected = trimToRequest(found, plan)
            if (selected.isEmpty()) return null

            val name = plan.name.ifBlank { request.trim().take(MaxNameLength) }
            val created =
                playlistWriter.createPersonal(
                    name = name,
                    sourceSpotifyId = null,
                    thumbnailUrl = null,
                    tracks = selected.map { CopyTrack(songId = it.id, metadata = it.toMediaMetadata()) },
                )
            return AiPlaylistResult(playlistId = created.playlistId, name = name, songCount = selected.size)
        }

        private suspend fun requestPlan(request: String): AiPlaylistPlan {
            val language = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH)
            val response =
                AiTextService.complete(
                    config = context.readAiConfig(),
                    systemPrompt =
                        """
                        You are a music curator who builds playlists from a listener's request.
                        Suggest only real, released songs that you are sure exist, with the exact official title and the main artist.
                        Follow the genre, mood, language, era, occasion and artists the request asks for.
                        If the request does not ask for one artist, use at most 3 songs per artist.
                        If the request gives a duration, set "minutes" to it and suggest enough songs to fill it, counting 3 minutes per song.
                        If the request gives a number of songs, set "count" to it. Otherwise leave both null and suggest $DefaultSongCount songs.
                        Always suggest about 50% more songs than needed, never more than $MaxSuggestions, best matches first, without repeats.
                        Write a short playlist name in $language.
                        Return JSON only: {"name":"...","minutes":null,"count":null,"songs":[{"title":"...","artist":"..."}]}.
                        """.trimIndent(),
                    userPrompt = request.trim().take(MaxRequestLength),
                    temperature = 0.5,
                    maxTokens = 8192,
                    jsonMode = true,
                    task = AiTask.SMART,
                )
            return parseAiPlaylistPlan(response) ?: throw AiServiceException("AI response did not contain any song")
        }

        /** Para assim que o pedido estiver completo: a IA sugere músicas a mais para cobrir as que não existem. */
        private suspend fun searchSongs(
            plan: AiPlaylistPlan,
            hideExplicit: Boolean,
            onSearchProgress: (searched: Int, total: Int) -> Unit,
        ): List<SongItem> {
            val permits = Semaphore(SearchParallelism)
            val searched = AtomicInteger()
            val total = plan.songs.size
            onSearchProgress(0, total)
            return coroutineScope {
                val searches =
                    plan.songs.map { song ->
                        async {
                            val results =
                                permits.withPermit {
                                    searchSong("${song.title} ${song.artist}")
                                        ?.items
                                        .orEmpty()
                                        .filterIsInstance<SongItem>()
                                        .filter { !hideExplicit || !it.explicit }
                                }
                            onSearchProgress(searched.incrementAndGet(), total)
                            FoundSongs(
                                match = results.firstOrNull { it.isSuggested(song) },
                                sameArtist = results.filter { it.isBy(song.artist) }.take(MaxSameArtistFillers),
                            )
                        }
                    }
                val found = mutableListOf<FoundSongs>()
                for (search in searches) {
                    found += search.await()
                    if (plan.isFilledBy(found.mapNotNull { it.match }.distinctBy { it.id })) break
                }
                searches.forEach { it.cancel() }
                pickSongs(found, plan)
            }
        }

        /** Com várias buscas ao mesmo tempo uma ou outra falha; repetir evita perder a música. */
        private suspend fun searchSong(query: String): SearchResult? =
            YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                ?: run {
                    delay(SearchRetryDelayMs)
                    YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                }

        private companion object {
            const val MaxSameArtistFillers = 4
            const val SearchRetryDelayMs = 500L
            const val SearchParallelism = 12
            const val MaxRequestLength = 500
        }
    }

private const val DefaultSongCount = 30
private const val MaxSuggestions = 100
private const val MaxNameLength = 60
private const val UnknownDurationSeconds = 210

/** Lê a resposta da IA; null se não houver nenhuma música nela. */
internal fun parseAiPlaylistPlan(response: String): AiPlaylistPlan? {
    val cleaned = AiTextService.stripThinkingAndCodeFences(response)
    val start = cleaned.indexOf('{')
    val end = cleaned.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    val json = runCatching { JSONObject(cleaned.substring(start, end + 1)) }.getOrNull() ?: return null
    val items = json.optJSONArray("songs") ?: return null
    val songs =
        List(items.length()) { items.optJSONObject(it) }
            .mapNotNull { item ->
                val title = item?.optString("title").orEmpty().trim()
                val artist = item?.optString("artist").orEmpty().trim()
                AiPlaylistSong(title, artist).takeIf { title.isNotBlank() && artist.isNotBlank() }
            }.distinctBy { it.title.normalizedForMatch() to it.artist.normalizedForMatch() }
            .take(MaxSuggestions)
    if (songs.isEmpty()) return null
    return AiPlaylistPlan(
        name = json.optString("name").lineSequence().firstOrNull().orEmpty().trim().take(MaxNameLength),
        songs = songs,
        minutes = json.optInt("minutes", 0).takeIf { it > 0 },
        count = json.optInt("count", 0).takeIf { it > 0 },
    )
}

/** Tira as sugestões extras, respeitando a quantidade ou a duração pedida. */
internal fun trimToRequest(
    songs: List<SongItem>,
    plan: AiPlaylistPlan,
): List<SongItem> {
    plan.count?.let { return songs.take(it) }
    val targetSeconds = (plan.minutes ?: return songs.take(DefaultSongCount)) * 60
    var total = 0
    return songs.takeWhile { song ->
        val fits = total < targetSeconds
        total += song.duration ?: UnknownDurationSeconds
        fits
    }
}

internal fun AiPlaylistPlan.isFilledBy(songs: Collection<SongItem>): Boolean =
    when {
        count != null -> songs.size >= count
        minutes != null -> songs.sumOf { it.duration ?: UnknownDurationSeconds } >= minutes * 60
        else -> songs.size >= DefaultSongCount
    }

/** O que a busca de uma sugestão trouxe: a própria música e outras do mesmo artista. */
internal class FoundSongs(
    val match: SongItem?,
    val sameArtist: List<SongItem>,
)

/**
 * As músicas sugeridas que existem. Se não bastam para o pedido (a IA às vezes inventa títulos), completa com
 * outras dos mesmos artistas, uma de cada por vez, sem repetir música em outra gravação.
 */
internal fun pickSongs(
    found: List<FoundSongs>,
    plan: AiPlaylistPlan,
): List<SongItem> {
    val picked = found.mapNotNull { it.match }.distinctBy { it.id }.toMutableList()
    val titles = picked.mapTo(mutableSetOf()) { it.baseTitle() }
    val rounds = found.maxOfOrNull { it.sameArtist.size } ?: 0
    for (round in 0 until rounds) {
        for (songs in found) {
            if (plan.isFilledBy(picked)) return picked
            val filler = songs.sameArtist.getOrNull(round) ?: continue
            if (titles.add(filler.baseTitle())) picked += filler
        }
    }
    return picked
}

/** "Infiel (Ao Vivo)" e "Infiel - Acústico" são a mesma música. */
private fun SongItem.baseTitle(): Pair<String, String> =
    title.substringBefore(" (").substringBefore(" - ").normalizedForMatch() to artists.firstOrNull()?.name.orEmpty().normalizedForMatch()

/** O resultado da busca é mesmo a música sugerida (e não outra do mesmo artista ou um cover). */
internal fun SongItem.isSuggested(song: AiPlaylistSong): Boolean =
    title.normalizedForMatch().isSameOrContains(song.title.normalizedForMatch()) &&
        isBy(song.artist)

private fun SongItem.isBy(artist: String): Boolean =
    artists.any { it.name.normalizedForMatch().isSameOrContains(artist.normalizedForMatch()) }

private fun String.isSameOrContains(other: String): Boolean {
    if (isBlank() || other.isBlank()) return false
    if (this == other) return true
    // Palavras inteiras: "Ana" não casa com "Banana".
    val self = " $this "
    val target = " $other "
    return self.contains(target) || target.contains(self)
}

/** Sem acento, pontuação, maiúsculas nem "e"/"and": "Henrique e Juliano" é o "Henrique & Juliano" do catálogo. */
private fun String.normalizedForMatch(): String =
    Normalizer
        .normalize(this, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .split(' ')
        .filter { it.isNotEmpty() && it != "e" && it != "and" }
        .joinToString(" ")
