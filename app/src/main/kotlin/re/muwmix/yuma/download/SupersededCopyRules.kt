package re.muwmix.yuma.download

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Regras puras para APAGAR uma cópia antiga depois que a nova foi gravada. São mais exigentes do que a
 * busca de [DownloadedTracks], que serve para tocar: uma busca errada toca outra versão, uma exclusão
 * errada perde o arquivo. Sem prova de que as duas são a mesma gravação, a antiga fica.
 */
internal object SupersededCopyRules {
    const val DURATION_TOLERANCE_SEC = 2

    /** Mesmo limite de [LibraryCheck.classify]: abaixo dele não há gravação nenhuma no arquivo. */
    private const val NO_RECORDING_BYTES = 64 * 1024L

    fun durationSec(info: LibraryCheck.FlacInfo?): Int? = info?.seconds?.roundToInt()?.takeIf { it > 0 }

    /**
     * Mesmo título e versão em todos os nomes conhecidos da outra cópia, um artista em comum e a duração
     * conhecida dos dois lados, com até [DURATION_TOLERANCE_SEC] s de diferença.
     */
    fun isSameRecording(
        title: String,
        artist: String,
        durationSec: Int?,
        otherTitles: List<String>,
        otherArtist: String,
        otherDurationSec: Int?,
    ): Boolean {
        if (durationSec == null || durationSec <= 0 || otherDurationSec == null || otherDurationSec <= 0) return false
        if (abs(durationSec - otherDurationSec) > DURATION_TOLERANCE_SEC) return false
        if (otherTitles.isEmpty() || !otherTitles.all { LibraryCheck.sameTrack(title, it) }) return false
        val artists = DownloadedTracks.artistKeys(artist)
        return DownloadedTracks.artistKeys(otherArtist).any(artists::contains)
    }

    /**
     * [entry], da pasta do álbum onde o arquivo novo entra, pode dar lugar a ele? O artista é o mesmo,
     * porque a pasta tem o nome dele.
     */
    fun canReplace(
        entry: AudioEntry,
        title: String,
        artist: String,
        newDurationSec: Int?,
        durationOf: (AudioEntry) -> Int?,
    ): Boolean =
        entry.length < NO_RECORDING_BYTES ||
            isSameRecording(title, artist, newDurationSec, listOf(entry.name.substringBeforeLast('.')), artist, durationOf(entry))

    /** [baseName], ou "[baseName] (2)", "(3)"... quando outra gravação da pasta já usa o nome. */
    fun freeBaseName(
        baseName: String,
        ext: String,
        taken: Collection<String>,
    ): String {
        fun isFree(name: String): Boolean = taken.none { it.equals("$name.$ext", ignoreCase = true) }
        if (isFree(baseName)) return baseName
        return generateSequence(2) { it + 1 }.map { "$baseName ($it)" }.first(::isFree)
    }

    /**
     * Entre as cópias parecidas ([matches]), as que o FLAC novo torna dispensáveis: FLAC de qualidade menor,
     * MP3 e download do YouTube Music, sempre da mesma gravação. [flacInfoOf] devolve null quando o
     * cabeçalho não pôde ser lido, e isso nunca é motivo para apagar.
     */
    fun select(
        matches: List<DownloadedTrack>,
        title: String,
        artist: String,
        newFlacInfo: LibraryCheck.FlacInfo?,
        savedKey: String?,
        flacInfoOf: (DownloadedTrack) -> LibraryCheck.FlacInfo?,
        measuredDurationOf: (DownloadedTrack) -> Int?,
    ): ExistingDownloadLookup.SupersededCopies {
        val newDurationSec = durationSec(newFlacInfo)

        fun isSame(
            track: DownloadedTrack,
            durationSec: Int?,
        ): Boolean =
            isSameRecording(title, artist, newDurationSec, listOfNotNull(track.title, track.alternateTitle), track.artist, durationSec)

        fun isLocalCopy(track: DownloadedTrack): Boolean =
            track.uri != null && (savedKey == null || LibraryCheck.canonicalMediaKey(track.uri.toString()) != savedKey)

        val lowerFlacs =
            matches.filter { track ->
                if (!isLocalCopy(track) || !track.codec.equals("flac", ignoreCase = true)) return@filter false
                val info = flacInfoOf(track) ?: return@filter false
                newFlacInfo != null && isSame(track, durationSec(info)) && isBetter(newFlacInfo, info)
            }
        val mp3s =
            matches.filter { track ->
                isLocalCopy(track) && track.codec.equals("mp3", ignoreCase = true) &&
                    isSame(track, track.durationSec ?: measuredDurationOf(track))
            }
        val youtubeIds = matches.filter { isSame(it, it.durationSec) }.mapNotNull { it.youtubeId?.takeIf(String::isNotBlank) }
        return ExistingDownloadLookup.SupersededCopies(
            lowerFlacUris = lowerFlacs.mapNotNull { it.uri }.distinctBy { LibraryCheck.canonicalMediaKey(it.toString()) },
            mp3Uris = mp3s.mapNotNull { it.uri }.distinctBy { LibraryCheck.canonicalMediaKey(it.toString()) },
            youtubeIds = youtubeIds.distinct(),
        )
    }

    private fun isBetter(
        new: LibraryCheck.FlacInfo,
        old: LibraryCheck.FlacInfo,
    ): Boolean =
        new.bitsPerSample > old.bitsPerSample ||
            (new.bitsPerSample == old.bitsPerSample && new.sampleRate > old.sampleRate)
}
