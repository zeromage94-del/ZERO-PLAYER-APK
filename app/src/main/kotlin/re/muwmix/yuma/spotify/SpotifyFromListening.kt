package re.muwmix.yuma.spotify

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.Artist
import re.muwmix.yuma.spotify.api.SpotifyArtistOverview
import re.muwmix.yuma.spotify.api.SpotifyArtistApi
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Linhas da tela inicial feitas do que o usuário ouve AQUI: o feed do Spotify só conhece o que toca no Spotify. O
 * histórico não sai do aparelho; ao Spotify só se pergunta sobre os poucos artistas mais ouvidos, uma vez por dia.
 *
 * Adaptado do Meld (GPL-3.0), https://github.com/FrancescoGrazioso/Meld
 */
@Singleton
class SpotifyFromListening
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) {
        private val json = Json { ignoreUnknownKeys = true }
        private val lock = Mutex()

        @Serializable
        private data class Saved(
            val day: Long,
            val sections: List<SpotifyHomeSection>,
        )

        /** As linhas de hoje ou, enquanto não há, as da última vez. */
        suspend fun saved(): List<SpotifyHomeSection> = withContext(Dispatchers.IO) { lock.withLock { read()?.sections.orEmpty() } }

        /** As linhas de hoje, buscadas se ainda não foram; null se já estavam prontas ou se o Spotify não respondeu. */
        suspend fun refresh(): List<SpotifyHomeSection>? =
            withContext(Dispatchers.IO) {
                lock.withLock {
                    val today = LocalDate.now()
                    if (read()?.day == today.toEpochDay()) return@withLock null
                    val now = LocalDateTime.now()
                    val longer = database.mostPlayedArtists(now.minusMonths(3).millis(), limit = ARTISTS_READ).first()
                    val recent = database.mostPlayedArtists(now.minusWeeks(2).millis(), limit = ARTISTS_READ).first()
                    val names = rank(recent.map { it.listened() }, longer.map { it.listened() })
                    if (names.isEmpty()) return@withLock null
                    val answers = overviews(names.take(MAX_ARTISTS))
                    // Sem nenhuma resposta (rede, limite do Spotify): fica o que havia, e a próxima abertura tenta de novo.
                    if (answers.isEmpty()) return@withLock null
                    val sections = sections(answers, longer.map { it.title }, today)
                    write(Saved(today.toEpochDay(), sections))
                    Timber.i("From listening: %d artists, %d found on Spotify, %d rows", names.size, answers.size, sections.size)
                    sections
                }
            }

        private fun Artist.listened() = title to (timeListened ?: 0).toLong()

        private suspend fun overviews(names: List<String>): List<SpotifyArtistOverview> =
            coroutineScope {
                // Poucas chamadas ao mesmo tempo: rajadas levam a 429 no Spotify.
                val permits = Semaphore(2)
                names.map { name -> async { permits.withPermit { overview(name) } } }.awaitAll().filterNotNull()
            }

        private suspend fun overview(name: String): SpotifyArtistOverview? {
            val found =
                Spotify
                    .search(name, types = listOf("artist"), limit = 5)
                    .getOrElse { return failed(it) }
                    .artists
                    ?.items
                    ?.firstOrNull { SpotifyPageTargets.sameArtist(it.name, name) } ?: return null
            return SpotifyArtistApi.artistOverview(found.id).getOrElse { failed(it) }
        }

        private fun failed(error: Throwable): SpotifyArtistOverview? {
            if (error is CancellationException) throw error
            Timber.w(error, "From listening: an artist was not read")
            return null
        }

        private fun file() = AtomicFile(File(context.filesDir, FILE))

        private fun read(): Saved? =
            try {
                file().takeIf { it.baseFile.exists() }?.let { json.decodeFromString<Saved>(it.readFully().decodeToString()) }
            } catch (e: IOException) {
                Timber.w(e, "From listening: saved rows not read")
                null
            } catch (e: IllegalArgumentException) {
                Timber.w(e, "From listening: saved rows are damaged")
                null
            }

        private fun write(saved: Saved) {
            val file = file()
            val stream = file.startWrite()
            try {
                stream.write(json.encodeToString(saved).encodeToByteArray())
                file.finishWrite(stream)
            } catch (e: IOException) {
                file.failWrite(stream)
                Timber.w(e, "From listening: rows not saved")
            }
        }

        private fun LocalDateTime.millis() = toInstant(ZoneOffset.UTC).toEpochMilli()

        companion object {
            const val NEW_RELEASES = "spotify_from_listening_releases"
            const val SIMILAR_PREFIX = "spotify_because_you_listen:"

            private const val FILE = "spotify_from_listening.json"
            private const val ARTISTS_READ = 50
            private const val MAX_ARTISTS = 6
            private const val MIN_LISTENED_MS = 10 * 60_000L
            private const val RECENT_FACTOR = 3

            /** A linha de parecidos fala de um dos primeiros, outro a cada dia. */
            private const val SUBJECTS = 3
            private const val MIN_CARDS = 3
            private const val NEW_RELEASE_DAYS = 120L
            private const val MAX_RELEASES = 20

            /**
             * Quem foi muito ouvido nas últimas duas semanas passa à frente de quem foi ouvido igual em três meses.
             * O mesmo artista pode estar no banco duas vezes, pelo YouTube e pelo Spotify: o tempo dos dois é somado.
             */
            internal fun rank(
                recent: List<Pair<String, Long>>,
                longer: List<Pair<String, Long>>,
            ): List<String> {
                fun byArtist(times: List<Pair<String, Long>>) = times.groupBy { SpotifyPageTargets.normalizeArtistName(it.first) }
                val lately = byArtist(recent).mapValues { (_, same) -> same.sumOf { it.second } }
                return byArtist(longer)
                    .filterKeys(String::isNotBlank)
                    .mapNotNull { (key, same) ->
                        val ms = same.sumOf { it.second }
                        if (ms >= MIN_LISTENED_MS) same.first().first to ms + RECENT_FACTOR * (lately[key] ?: 0L) else null
                    }.sortedByDescending { it.second }
                    .map { it.first }
            }

            internal fun sections(
                artists: List<SpotifyArtistOverview>,
                heard: List<String>,
                today: LocalDate,
            ): List<SpotifyHomeSection> = listOfNotNull(newReleases(artists, today), similar(artists, heard, today))

            private fun newReleases(
                artists: List<SpotifyArtistOverview>,
                today: LocalDate,
            ): SpotifyHomeSection? {
                val since = today.minusDays(NEW_RELEASE_DAYS)
                val albums =
                    artists
                        .flatMap { it.albums }
                        .mapNotNull { album -> releaseDay(album.releaseDate)?.takeIf { it >= since }?.let { album to it } }
                        .sortedByDescending { it.second }
                        .map { it.first }
                        .distinctBy { it.id }
                        .take(MAX_RELEASES)
                return albums.takeIf { it.size >= MIN_CARDS }?.let { SpotifyHomeSection(NEW_RELEASES, SectionType.ALBUMS, albums = it) }
            }

            private fun similar(
                artists: List<SpotifyArtistOverview>,
                heard: List<String>,
                today: LocalDate,
            ): SpotifyHomeSection? {
                // Quem o usuário já ouve não é sugestão.
                val known = heard.mapTo(HashSet()) { SpotifyPageTargets.normalizeArtistName(it) }
                val subjects = artists.take(SUBJECTS)
                return subjects.indices.firstNotNullOfOrNull { step ->
                    val subject = subjects[(today.toEpochDay() + step).mod(subjects.size)]
                    subject.relatedArtists
                        .filterNot { SpotifyPageTargets.normalizeArtistName(it.name) in known }
                        .distinctBy { it.id }
                        .takeIf { it.size >= MIN_CARDS }
                        ?.let { SpotifyHomeSection(SIMILAR_PREFIX + subject.artist.name, SectionType.ARTISTS, artists = it) }
                }
            }

            /** Só o ano não serve: não separa um lançamento do mês passado de um do começo do ano. */
            private fun releaseDay(date: String?): LocalDate? =
                try {
                    date?.takeIf { it.length >= 10 }?.let { LocalDate.parse(it.take(10)) }
                } catch (_: DateTimeParseException) {
                    null
                }

            /** Depois das primeiras linhas, sem repetir as que já estavam. */
            internal fun place(
                sections: List<SpotifyHomeSection>,
                rows: List<SpotifyHomeSection>,
            ): List<SpotifyHomeSection> {
                val others = sections.filterNot { it.title == NEW_RELEASES || it.title.startsWith(SIMILAR_PREFIX) }
                val at = minOf(2, others.size)
                return others.take(at) + rows + others.drop(at)
            }
        }
    }
