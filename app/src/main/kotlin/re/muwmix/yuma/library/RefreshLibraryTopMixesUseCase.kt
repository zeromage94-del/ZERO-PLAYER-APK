/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.library

import android.content.Context
import com.google.common.collect.ImmutableList
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import re.muwmix.yuma.R
import re.muwmix.yuma.ai.AiServiceConfig
import re.muwmix.yuma.ai.AiTask
import re.muwmix.yuma.ai.AiTextService
import re.muwmix.yuma.ai.readAiConfig
import re.muwmix.yuma.constants.AiApiValidationStatus
import re.muwmix.yuma.constants.AiApiValidationStatusKey
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.extensions.toEnum
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.toMediaMetadata
import re.muwmix.yuma.repository.LibraryTopMixRepository
import re.muwmix.yuma.utils.dataStore
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

private const val TopMixCountLimit = 5
private const val TopMixCandidateLimit = 100
private const val TopMixSongsPerMix = 25
private const val TopMixPromptCandidateLimit = 80
private const val TopMixRecentInPrompt = 40
private const val TopMixPoolLimit = 400
private const val TopMixMinSongs = 8

class RefreshLibraryTopMixesUseCase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val repository: LibraryTopMixRepository,
    ) {
        suspend operator fun invoke(): RefreshLibraryTopMixesResult {
            val config = readAiConfig()
            val pool = songPool()
            if (!config.canCallApi || isAiValidationFailed()) {
                // Sem IA configurada: usa o mesmo algoritmo de Mix diário da versão Windows.
                return replaceWithDailyMixes(pool)
                    ?: RefreshLibraryTopMixesResult.Failure(TopMixGenerationFailure.AI_NOT_CONFIGURED)
            }

            val candidates =
                pool
                    .promptCandidates()
                    .validateWithYtm()
                    .distinctBy { it.id }
                    .take(TopMixPromptCandidateLimit)
            if (candidates.isEmpty()) {
                return RefreshLibraryTopMixesResult.Failure(TopMixGenerationFailure.NO_RECENT_HISTORY)
            }

            return try {
                val mixes = requestAiMixes(config = config, candidates = candidates)
                if (mixes.isEmpty()) {
                    replaceWithDailyMixes(pool)
                        ?: RefreshLibraryTopMixesResult.Failure(TopMixGenerationFailure.NO_VALID_MIXES)
                } else {
                    // A IA às vezes devolve menos mixes que o pedido: o algoritmo local completa a lista.
                    val used = mixes.flatMapTo(mutableSetOf()) { mix -> mix.tracks.map { it.id } }
                    val extra = dailyMixes(pool.filter { it.id !in used }, limit = TopMixCountLimit - mixes.size)
                    repository.replaceTopMixes(mixes + extra)
                    RefreshLibraryTopMixesResult.Success
                }
            } catch (e: CancellationException) {
                throw e
            } catch (throwable: Throwable) {
                Timber.w(throwable, "AI top mixes failed; using the local daily mixes")
                // IA falhou (sem saldo, fora do ar...): os mixes ainda saem pelo algoritmo local.
                replaceWithDailyMixes(pool) ?: RefreshLibraryTopMixesResult.Failure(
                    reason = TopMixGenerationFailure.AI_REQUEST_FAILED,
                    cause = throwable,
                )
            }
        }

        /** Histórico recente e, em seguida, a biblioteca: só o histórico mal enche um mix de quem ouve poucas faixas. */
        private suspend fun songPool(): List<Song> =
            (repository.recentSongsForTopMixes(TopMixCandidateLimit * 3) + repository.librarySongsForTopMixes(TopMixPoolLimit))
                .distinctBy { it.id }
                .take(TopMixPoolLimit)

        /** As mais recentes sempre entram; o resto é sorteado, para atualizar trazer mixes diferentes. */
        private fun List<Song>.promptCandidates(): List<Song> =
            take(TopMixRecentInPrompt) +
                drop(TopMixRecentInPrompt).shuffled().take(TopMixPromptCandidateLimit - TopMixRecentInPrompt)

        /** Mix diário sem IA e sem rede. Null se não há músicas o bastante. */
        private suspend fun replaceWithDailyMixes(pool: List<Song>): RefreshLibraryTopMixesResult? {
            val mixes = dailyMixes(pool, limit = TopMixCountLimit)
            if (mixes.isEmpty()) return null
            repository.replaceTopMixes(mixes)
            return RefreshLibraryTopMixesResult.Success
        }

        private fun dailyMixes(
            songs: List<Song>,
            limit: Int,
        ): List<GeneratedLibraryTopMix> {
            if (limit <= 0) return emptyList()
            val stamp = System.currentTimeMillis()
            return DailyMixBuilder
                .build(
                    tracks = songs.map { song ->
                        DailyMixBuilder.Track(
                            key = song.id,
                            artists = song.artists.map { it.name },
                            payload = song,
                        )
                    },
                    maxMixes = limit,
                    mixSize = TopMixSongsPerMix,
                    minSize = TopMixMinSongs,
                    variation = stamp,
                    mixTitle = { context.getString(R.string.daily_mix_title, it) },
                    favoritesTitle = { context.getString(R.string.daily_mix_favorites, it) },
                ).mapIndexed { index, mix ->
                    GeneratedLibraryTopMix(
                        id = "daily_mix_${stamp}_$index",
                        title = mix.title,
                        description = mix.description,
                        tracks = ImmutableList.copyOf(mix.tracks.map { it.toMediaMetadata() }),
                    )
                }
        }

        private suspend fun readAiConfig(): AiServiceConfig = context.readAiConfig()

        private suspend fun isAiValidationFailed(): Boolean =
            context.dataStore.data
                .first()[AiApiValidationStatusKey]
                .toEnum(AiApiValidationStatus.UNKNOWN) == AiApiValidationStatus.FAILED

        private suspend fun requestAiMixes(
            config: AiServiceConfig,
            candidates: List<ValidatedTopMixSong>,
        ): List<GeneratedLibraryTopMix> {
            // Números no lugar dos ids do YouTube: a resposta fica várias vezes menor, e a IA grátis é lenta.
            val candidateById = candidates.withIndex().associate { (index, candidate) -> "${index + 1}" to candidate }
            val candidatePayload =
                JSONArray().apply {
                    candidates.forEachIndexed { index, candidate ->
                        put(
                            JSONObject()
                                .put("id", index + 1)
                                .put("title", candidate.title)
                                .put("artists", candidate.artists.joinToString(", ")),
                        )
                    }
                }
            val response =
                AiTextService.complete(
                    config = config,
                    systemPrompt =
                        """
                        You are a music curator for Zero Player.
                        Build $TopMixCountLimit different personal mixes using only the provided candidate song ids.
                        Return JSON only with this schema: {"mixes":[{"title":"short title containing Mix","description":"short genre and mood description","songIds":[1,2]}]}.
                        Every title must contain the word Mix.
                        Every description must describe the genre, mood, or sound of the selected songs.
                        Select $TopMixMinSongs to $TopMixSongsPerMix songs per mix, never use a song in two mixes, and prioritize coherence.
                        Write titles and descriptions in ${Locale.getDefault().getDisplayLanguage(Locale.ENGLISH)}.
                        The candidates come from the user's listening history and library, most recent first.
                        """.trimIndent(),
                    userPrompt =
                        JSONObject()
                            .put("basis", "listening history and library")
                            .put("maxMixes", TopMixCountLimit)
                            .put("maxSongsPerMix", TopMixSongsPerMix)
                            .put("candidates", candidatePayload)
                            .toString(),
                    temperature = 0.35,
                    maxTokens = 4096,
                    jsonMode = true,
                    // Só agrupa músicas que já vão no pedido: não precisa do repertório dos modelos maiores, que demoram.
                    task = AiTask.FAST,
                )
            return parseGeneratedMixes(
                response = response,
                candidateById = candidateById,
            )
        }

        internal fun parseGeneratedMixes(
            response: String,
            candidateById: Map<String, ValidatedTopMixSong>,
        ): List<GeneratedLibraryTopMix> {
            val cleaned = AiTextService.stripThinkingAndCodeFences(response)
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) return emptyList()
            val json = runCatching { JSONObject(cleaned.substring(start, end + 1)) }.getOrNull() ?: return emptyList()
            val globalSongIds = LinkedHashSet<String>()
            val mixes = json.optJSONArray("mixes") ?: JSONArray()
            return buildList {
                for (index in 0 until mixes.length()) {
                    if (size >= TopMixCountLimit) break
                    val mixJson = mixes.optJSONObject(index) ?: continue
                    val selected =
                        mixJson
                            .optJSONArray("songIds")
                            .toStringList()
                            .mapNotNull(candidateById::get)
                            .filter { globalSongIds.add(it.id) }
                            .distinctBy { it.id }
                            .take(TopMixSongsPerMix)
                    if (selected.isEmpty()) continue

                    add(
                        GeneratedLibraryTopMix(
                            id = "ai_top_mix_${System.currentTimeMillis()}_$index",
                            title = mixJson.optString("title").sanitizeMixTitle(),
                            description = mixJson.optString("description").sanitizeMixDescription(),
                            tracks = ImmutableList.copyOf(selected.map { it.mediaMetadata }),
                        ),
                    )
                }
            }
        }
    }

sealed interface RefreshLibraryTopMixesResult {
    data object Success : RefreshLibraryTopMixesResult

    data class Failure(
        val reason: TopMixGenerationFailure,
        val cause: Throwable? = null,
    ) : RefreshLibraryTopMixesResult
}

enum class TopMixGenerationFailure {
    AI_NOT_CONFIGURED,
    NO_RECENT_HISTORY,
    NO_VALID_MIXES,
    AI_REQUEST_FAILED,
}

internal data class ValidatedTopMixSong(
    val id: String,
    val title: String,
    val artists: List<String>,
    val mediaMetadata: MediaMetadata,
)

private const val YtmValidationParallelism = 4
private const val MaxYtmValidationLookups = 15
private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

private fun Song.hasKnownYouTubeMetadata(): Boolean =
    !song.isLocal && YOUTUBE_VIDEO_ID_REGEX.matches(id) && song.title.isNotBlank()

private suspend fun List<Song>.validateWithYtm(): List<ValidatedTopMixSong> {
    val localSongs = distinctBy { it.id }
    val permits = Semaphore(YtmValidationParallelism)
    var remoteLookupsUsed = 0
    return coroutineScope {
        localSongs
            .map { song ->
                if (song.hasKnownYouTubeMetadata()) {
                    async {
                        ValidatedTopMixSong(
                            id = song.id,
                            title = song.song.title,
                            artists = song.artists.map { it.name },
                            mediaMetadata = song.toMediaMetadata(),
                        )
                    }
                } else if (remoteLookupsUsed < MaxYtmValidationLookups) {
                    remoteLookupsUsed++
                    async {
                        permits.withPermit {
                            song.validateWithYtm()
                                ?: song.takeIf { it.song.title.isNotBlank() }?.let {
                                    ValidatedTopMixSong(
                                        id = it.id,
                                        title = it.song.title,
                                        artists = it.artists.map { artist -> artist.name },
                                        mediaMetadata = it.toMediaMetadata(),
                                    )
                                }
                        }
                    }
                } else {
                    async {
                        song.takeIf { it.song.title.isNotBlank() }?.let {
                            ValidatedTopMixSong(
                                id = it.id,
                                title = it.song.title,
                                artists = it.artists.map { artist -> artist.name },
                                mediaMetadata = it.toMediaMetadata(),
                            )
                        }
                    }
                }
            }.awaitAll()
            .filterNotNull()
    }
}

private suspend fun Song.validateWithYtm(): ValidatedTopMixSong? {
    val query = ytmValidationQuery()
    if (query.isBlank()) return null
    val songs =
        YouTube
            .search(query, YouTube.SearchFilter.FILTER_SONG)
            .getOrNull()
            ?.items
            .orEmpty()
            .filterIsInstance<SongItem>()
    val match =
        songs.firstOrNull { it.id == id }
            ?: songs.firstOrNull { it.matchesLocalIdentity(this) }
    return match?.let { songItem ->
        ValidatedTopMixSong(
            id = songItem.id,
            title = songItem.title,
            artists = songItem.artists.map { it.name },
            mediaMetadata = songItem.toMediaMetadata(),
        )
    }
}

private fun Song.ytmValidationQuery(): String =
    buildString {
        append(song.title)
        val artistNames = artists.joinToString(" ") { it.name }
        if (artistNames.isNotBlank()) {
            append(' ')
            append(artistNames)
        }
    }.trim()

private fun SongItem.matchesLocalIdentity(song: Song): Boolean =
    title.matchesComparableTitle(song.song.title) && artists.matchesAnyLocalArtist(song)

private fun String.matchesComparableTitle(other: String): Boolean {
    val self = normalizedForMixMatch()
    val target = other.normalizedForMixMatch()
    return self.isNotBlank() &&
        target.isNotBlank() &&
        (self == target || (self.length > 3 && target.contains(self)) || (target.length > 3 && self.contains(target)))
}

private fun List<re.muwmix.yuma.innertube.models.Artist>.matchesAnyLocalArtist(song: Song): Boolean {
    val remoteArtists = map { it.name.normalizedForMixMatch() }.filter { it.isNotBlank() }
    val localArtists = song.artists.map { it.name.normalizedForMixMatch() }.filter { it.isNotBlank() }
    if (remoteArtists.isEmpty() || localArtists.isEmpty()) return false
    return localArtists.any { localArtist ->
        remoteArtists.any { remoteArtist ->
            localArtist == remoteArtist ||
                (localArtist.length > 3 && remoteArtist.contains(localArtist)) ||
                (remoteArtist.length > 3 && localArtist.contains(remoteArtist))
        }
    }
}

private fun JSONArray?.toStringList(): List<String> =
    if (this == null) {
        emptyList()
    } else {
        List(length()) { index -> optString(index) }.filter { it.isNotBlank() }
    }

private fun String.sanitizeMixTitle(): String {
    val title =
        lineSequence()
            .firstOrNull()
            .orEmpty()
            .trim()
            .take(80)
            .ifBlank { "Recent Listening Mix" }
    return if (title.contains("mix", ignoreCase = true)) title else "$title Mix"
}

private fun String.sanitizeMixDescription(): String =
    lineSequence()
        .firstOrNull()
        .orEmpty()
        .trim()
        .take(120)
        .ifBlank { "A genre-focused mix based on your recent listening history." }

private fun String.normalizedForMixMatch(): String =
    lowercase(Locale.getDefault())
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")
