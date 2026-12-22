package re.muwmix.yuma.library

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import re.muwmix.yuma.constants.HideExplicitKey
import re.muwmix.yuma.constants.HideVideoKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.models.SongItem
import re.muwmix.yuma.innertube.models.WatchEndpoint
import re.muwmix.yuma.innertube.models.filterExplicit
import re.muwmix.yuma.innertube.models.filterVideo
import re.muwmix.yuma.utils.dataStore
import java.text.Normalizer
import java.time.LocalDateTime
import javax.inject.Inject

/**
 * Monta uma fila só com músicas que ainda não foram ouvidas nem curtidas, a partir das relacionadas do
 * YouTube Music às que o usuário mais ouve. Não usa IA.
 *
 * A escolha das músicas de partida vem do MuSicX (GPL-3.0, https://github.com/ufoptg/MuSicX).
 */
class DiscoverUnheardUseCase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) {
        /** Vazia quando não há histórico nem curtidas, ou quando o YouTube Music não respondeu. */
        suspend operator fun invoke(count: Int = DefaultCount): List<SongItem> =
            withContext(Dispatchers.IO) {
                val heard = database.recentSongs(limit = Int.MAX_VALUE).first()
                val liked = database.likedSongsByCreateDateAsc().first()
                val mostPlayed =
                    database.mostPlayedSongs(
                        fromTimeStamp = 0L,
                        limit = MostPlayedPool,
                        toTimeStamp = LocalDateTime.now().plusDays(1).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
                    ).first()
                val seeds = pickSeeds(recent = heard, mostPlayed = mostPlayed, liked = liked)
                if (seeds.isEmpty()) return@withContext emptyList()

                val prefs = context.dataStore.data.first()
                val hideExplicit = prefs[HideExplicitKey] ?: false
                val hideVideo = prefs[HideVideoKey] ?: false
                val requests = Semaphore(ParallelRequests)
                val related =
                    coroutineScope {
                        seeds.map { seed ->
                            async { requests.withPermit { relatedTo(seed) } }
                        }.awaitAll()
                    }.map { it.filterExplicit(hideExplicit).filterVideo(hideVideo) }

                pickUnheard(related = related, known = heard + liked, count = count)
            }

        private suspend fun relatedTo(songId: String): List<SongItem> {
            val next = YouTube.next(WatchEndpoint(videoId = songId)).getOrNull() ?: return emptyList()
            val related = next.relatedEndpoint?.let { YouTube.related(it).getOrNull()?.songs }.orEmpty()
            return related.ifEmpty { next.items }
        }

        companion object {
            private const val DefaultCount = 40
            private const val ParallelRequests = 4
            private const val RecentPool = 40
            private const val MostPlayedPool = 40
            private const val SeedsPerGroup = 5
            private const val MaxSongsPerArtist = 3
            private val YouTubeId = Regex("[A-Za-z0-9_-]{11}")

            internal fun pickSeeds(
                recent: List<Song>,
                mostPlayed: List<Song>,
                liked: List<Song>,
            ): List<String> {
                val used = mutableSetOf<String>()
                return listOf(recent.take(RecentPool), mostPlayed, liked).flatMap { group ->
                    group.map { it.id }
                        .filter { YouTubeId.matches(it) && it !in used }
                        .shuffled()
                        .take(SeedsPerGroup)
                        .onEach { used += it }
                }
            }

            /** Uma música de cada lista por vez, para nenhuma música de partida dominar a fila. */
            internal fun pickUnheard(
                related: List<List<SongItem>>,
                known: List<Song>,
                count: Int,
            ): List<SongItem> {
                val seenIds = known.mapTo(mutableSetOf()) { it.id }
                // A mesma gravação tem vários IDs (clipe, álbum, single): título e artista decidem.
                val seenSongs = known.mapTo(mutableSetOf()) { songKey(it.title, it.artists.firstOrNull()?.name) }
                val perArtist = mutableMapOf<String, Int>()
                val picked = mutableListOf<SongItem>()
                for (round in 0 until (related.maxOfOrNull { it.size } ?: 0)) {
                    for (list in related) {
                        if (picked.size >= count) return picked
                        val song = list.getOrNull(round) ?: continue
                        val artist = song.artists.firstOrNull()?.name
                        val artistKey = fold(artist.orEmpty())
                        if ((perArtist[artistKey] ?: 0) >= MaxSongsPerArtist) continue
                        if (!seenIds.add(song.id) || !seenSongs.add(songKey(song.title, artist))) continue
                        perArtist[artistKey] = (perArtist[artistKey] ?: 0) + 1
                        picked += song
                    }
                }
                return picked
            }

            private fun songKey(
                title: String,
                artist: String?,
            ): String = fold(title.replace(Bracketed, " ").ifBlank { title }) + "|" + fold(artist.orEmpty())

            private val Bracketed = Regex("""\([^)]*\)|\[[^]]*]""")

            private fun fold(text: String): String =
                Normalizer.normalize(text, Normalizer.Form.NFD).lowercase().filter { it.isLetterOrDigit() }
        }
    }
