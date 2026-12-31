package re.muwmix.yuma.library

import java.time.LocalDate
import kotlin.random.Random

/**
 * Mesmo algoritmo de "Mix diário" do Zero Music para Windows (spotify_web.build_daily_mixes):
 * agrupa artistas por família de estilo, intercala artistas, não repete faixa entre mixes
 * e muda uma vez por dia (semente = data + família). Não precisa de IA nem de rede.
 * Aqui, ao contrário do PC, quem toca em atualizar recebe outra combinação no mesmo dia.
 */
object DailyMixBuilder {
    data class Track<T>(
        val key: String,
        val artists: List<String>,
        val payload: T,
    )

    data class Mix<T>(
        val title: String,
        val description: String,
        val family: String,
        val tracks: List<T>,
    )

    private val FAMILIES = listOf(
        "Rock" to listOf("rock", "punk", "grunge", "metal"),
        "Indie" to listOf("indie", "alternative", "shoegaze"),
        "Hip-Hop" to listOf("hip hop", "rap", "trap", "drill"),
        "Funk & Phonk" to listOf("funk", "phonk"),
        "Eletrônica" to listOf("house", "techno", "edm", "electro", "dance", "trance", "dubstep"),
        "MPB & Brasil" to listOf("mpb", "samba", "bossa", "sertanejo", "pagode", "forro", "brazil"),
        "Pop" to listOf("pop"),
        "R&B & Soul" to listOf("r&b", "soul"),
        "Anime & J-Pop" to listOf("anime", "j-pop", "j-rock", "japan"),
        "K-Pop" to listOf("k-pop", "korean"),
        "Jazz" to listOf("jazz"),
        "Clássica" to listOf("classical", "orchestra"),
    )

    fun genreFamily(genres: List<String>): String {
        val g = genres.joinToString(" ").lowercase()
        return FAMILIES.firstOrNull { (_, keys) -> keys.any { it in g } }?.first ?: "Variados"
    }

    /**
     * @param tracks histórico/curtidas, do mais ouvido/recente para o menos.
     * @param artistGenres gêneros por artista quando conhecidos (Spotify); sem gêneros, os artistas
     *   mais ouvidos são divididos em grupos de [artistsPerMix] na ordem de preferência; o grupo cresce
     *   enquanto não tiver [minSize] faixas, para artistas de poucas faixas também formarem mixes.
     * @param variation 0 mantém os mixes do dia; outro valor sorteia nova combinação de artistas e faixas.
     */
    fun <T> build(
        tracks: List<Track<T>>,
        artistGenres: Map<String, List<String>> = emptyMap(),
        maxMixes: Int = 6,
        mixSize: Int = 30,
        minSize: Int = 12,
        artistsPerMix: Int = 6,
        day: LocalDate = LocalDate.now(),
        variation: Long = 0L,
        mixTitle: (Int) -> String = { "Mix diário $it" },
        favoritesTitle: (Int) -> String = { "Seus favoritos $it" },
    ): List<Mix<T>> {
        // artistas na ordem de preferência (quantas faixas do usuário aparecem)
        val trackCount = tracks.flatMap { it.artists.take(1) }
            .filter { it.isNotBlank() }
            .groupingBy { it }.eachCount()
        val preferred = trackCount.entries.sortedByDescending { it.value }.map { it.key }
        if (preferred.isEmpty()) return emptyList()
        // só os preferidos trocam de lugar: os mixes mudam sem perder o gosto do usuário
        val artistRank =
            if (variation == 0L) {
                preferred
            } else {
                val top = maxMixes * artistsPerMix
                preferred.take(top).shuffled(Random(variation)) + preferred.drop(top)
            }

        val groups: List<Pair<String, List<String>>> =
            if (artistGenres.isNotEmpty()) {
                artistRank.groupBy { genreFamily(artistGenres[it].orEmpty()) }
                    .entries.sortedByDescending { it.value.size }
                    .map { it.key to it.value.take(artistsPerMix) }
            } else {
                // sem gêneros, junta artistas que costumam aparecer juntos: blocos por preferência
                artistRank.groupsWithEnoughTracks(trackCount, artistsPerMix, minSize)
                    .mapIndexed { i, chunk -> favoritesTitle(i + 1) to chunk }
            }

        val used = HashSet<String>()
        val mixes = mutableListOf<Mix<T>>()
        for ((family, artists) in groups) {
            if (mixes.size >= maxMixes) break
            val rng = Random("$day|$family".hashCode() + variation)
            val perArtist = artists.map { a ->
                ArrayDeque(tracks.filter { it.artists.firstOrNull() == a }.shuffled(rng))
            }
            val picked = mutableListOf<Track<T>>()
            while (picked.size < mixSize && perArtist.any { it.isNotEmpty() }) {
                for (queue in perArtist) {
                    while (queue.isNotEmpty()) {
                        val t = queue.removeFirst()
                        if (used.add(t.key)) {
                            picked += t
                            break
                        }
                    }
                    if (picked.size >= mixSize) break
                }
            }
            if (picked.size < minSize) {
                // devolve as faixas para outro mix poder usar
                picked.forEach { used.remove(it.key) }
                continue
            }
            val names = artists.take(3).filter { it.isNotBlank() }
            mixes += Mix(
                title = mixTitle(mixes.size + 1),
                description = "$family • ${names.joinToString(", ")}",
                family = family,
                tracks = picked.shuffled(rng).map { it.payload },
            )
        }
        return mixes
    }

    private fun List<String>.groupsWithEnoughTracks(
        trackCount: Map<String, Int>,
        artistsPerMix: Int,
        minSize: Int,
    ): List<List<String>> {
        val groups = mutableListOf<List<String>>()
        var group = mutableListOf<String>()
        for (artist in this) {
            group += artist
            if (group.size >= artistsPerMix && group.sumOf { trackCount[it] ?: 0 } >= minSize) {
                groups += group
                group = mutableListOf()
            }
        }
        if (group.isNotEmpty()) groups += group
        return groups
    }
}
