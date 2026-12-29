package re.muwmix.yuma.download

import re.muwmix.yuma.flaccore.match.TitleParts
import java.text.Normalizer

/**
 * Regras puras (sem Android) para evitar downloads repetidos e verificar a biblioteca.
 * Portadas do Zero Music para Windows (library_tools.py) para as duas versões decidirem igual.
 */
object LibraryCheck {
    private val FEAT = Regex("""[\(\[]\s*(feat\.?|ft\.?|featuring|com|part\.?)\s[^\)\]]*[\)\]]|\s+(feat\.?|ft\.?|featuring)\s.*$""", RegexOption.IGNORE_CASE)
    private val BRACKETS = Regex("""[\(\[][^\)\]]*[\)\]]""")
    private val DASH_TAIL = Regex("""\s+[-–—]\s+([^-–—]+)$""")
    private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val MARKS = Regex("""\p{Mn}+""")

    /** Etiquetas que tornam duas faixas DIFERENTES (remaster ≠ original, ao vivo ≠ estúdio). */
    private val VERSION_TAGS = linkedMapOf(
        "remaster" to Regex("""remaster""", RegexOption.IGNORE_CASE),
        "live" to Regex("""\blive\b|ao vivo|en vivo""", RegexOption.IGNORE_CASE),
        "acoustic" to Regex("""acoustic|ac[uú]stic""", RegexOption.IGNORE_CASE),
        "remix" to Regex("""\bremix\b|\b(?:main|club|extended|original|radio|dub|vip|vocal|dance|house|festival|acoustic|remix)\s+mix\b|\bmix[\)\]]""", RegexOption.IGNORE_CASE),
        "instrumental" to Regex("""instrumental""", RegexOption.IGNORE_CASE),
        "deluxe" to Regex("""deluxe""", RegexOption.IGNORE_CASE),
        "explicit" to Regex("""explicit""", RegexOption.IGNORE_CASE),
        "clean" to Regex("""\bclean\b""", RegexOption.IGNORE_CASE),
        "radio" to Regex("""radio edit""", RegexOption.IGNORE_CASE),
        "demo" to Regex("""\bdemo\b""", RegexOption.IGNORE_CASE),
        "cover" to Regex("""\bcover\b""", RegexOption.IGNORE_CASE),
        "session" to Regex("""\bsession\b|\bbbc\b""", RegexOption.IGNORE_CASE),
    )

    /** Entre parênteses, só isto é enfeite; o resto ("Reprise", "Interlúdio") é outra faixa do álbum. */
    private val DECORATION = Regex(
        """\b(official|oficial|video|clipe?|audio|lyrics?|letra|visuali[sz]er|hd|hq|4k|version|versao|edit|from|with|prod|""" +
            """original|single|album|bonus|mono|stereo|soundtrack|trilha)\b|^\d{1,4}$""",
    )

    private fun fold(s: String): String =
        MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase()

    /** Chave de comparação: sem acento, sem "feat.", sem parênteses nem sufixo de versão após hífen. */
    fun normalizedKey(title: String): String {
        val withoutBrackets = BRACKETS.replace(FEAT.replace(title, ""), " ").trim()
        val dashTail = DASH_TAIL.find(withoutBrackets)?.groupValues?.getOrNull(1)
        val base =
            if (dashTail != null && versionTags(dashTail).isNotEmpty()) {
                DASH_TAIL.replace(withoutBrackets, " ")
            } else {
                withoutBrackets
            }
        return NON_WORD.replace(fold(base), " ").trim()
    }

    /** Só letras e números, sem acento, com tudo o que está entre parênteses. */
    fun wordsKey(text: String): String = NON_WORD.replace(fold(text), " ").trim()

    private const val LIVE_WORDS = """live|ao vivo|en vivo|acoustic|ac[uú]stic[oa]?|unplugged"""

    /** "(Live)", "[Ao Vivo]", "- Acoustic Version": a marca vem entre parênteses ou depois de " - ". */
    private val LIVE_IN_TITLE =
        Regex("""[\(\[][^\)\]]*\b($LIVE_WORDS)\b[^\)\]]*[\)\]]|\s[-–]\s.*\b($LIVE_WORDS)\b""", RegexOption.IGNORE_CASE)

    /** Álbum ao vivo/acústico: "Live at Wembley", "MTV Unplugged", "Acústico MTV", "Ao Vivo no Rio". */
    private val LIVE_ALBUM =
        Regex("""\blive (at|in|from|on|em|no|na)\b|\b(ao vivo|en vivo|unplugged|ac[uú]stico|acoustic)\b""", RegexOption.IGNORE_CASE)

    /**
     * Gravação ao vivo ou acústica, não a original de estúdio. Só a marca explícita conta: "Live Forever" e
     * o álbum "Live Through This" são músicas e álbuns de estúdio.
     */
    fun isLiveOrAcoustic(title: String, album: String = ""): Boolean =
        LIVE_IN_TITLE.containsMatchIn(title) || LIVE_IN_TITLE.containsMatchIn(album) || LIVE_ALBUM.containsMatchIn(album)

    fun versionTags(title: String): Set<String> =
        VERSION_TAGS.filterValues { it.containsMatchIn(title) }.keys

    /** O que está entre parênteses e separa duas faixas de mesmo nome: a parte, "Reprise", "Interlúdio"... */
    private fun detailKeys(title: String): Set<String> {
        val parts = TitleParts.of(title)
        val details =
            BRACKETS.findAll(FEAT.replace(title, "")).map { it.value }
                .filter { versionTags(it).isEmpty() && TitleParts.of(it).isEmpty() }
                .map(::wordsKey)
                .filterTo(mutableSetOf()) { it.isNotEmpty() && !DECORATION.containsMatchIn(it) }
        return if (parts.isEmpty()) details else details + "parts ${parts.joinToString("-")}"
    }

    private val ARTIST_SPLIT = Regex("""\s*(?:,|;|&|/|\bfeat\.?|\bft\.?|\bfeaturing\b)\s*""", RegexOption.IGNORE_CASE)

    /** Artista principal sem acento: "Wiz Khalifa, Snoop Dogg" e "Wiz Khalifa feat. X" viram "wiz khalifa". */
    fun primaryArtistKey(artist: String): String = wordsKey(artist.split(ARTIST_SPLIT).firstOrNull().orEmpty())

    /**
     * A mesma faixa em qualquer pasta: título (com versão e detalhes entre parênteses) + artista principal.
     * null quando falta título ou artista: sem os dois não dá para afirmar que é a mesma música.
     */
    fun trackIdentity(title: String, artist: String): String? {
        val titleKey = normalizedKey(title)
        val artistKey = primaryArtistKey(artist)
        if (titleKey.isEmpty() || artistKey.isEmpty()) return null
        return artistKey + "|" + titleKey + "|" + versionTags(title).sorted().joinToString(",") +
            "|" + detailKeys(title).sorted().joinToString(",")
    }

    private val MEDIA_STORE_ITEM = Regex("""^content://media/([^/]+)/(audio|file|video|images)/(?:media/)?(\d+)(?:[/?#].*)?$""", RegexOption.IGNORE_CASE)

    /**
     * Chave única de um arquivo do MediaStore: `content://media/external/audio/media/42` e
     * `content://media/external_primary/audio/media/42` são o MESMO arquivo (o `_ID` é único entre os
     * volumes externos). Outros URIs (SAF, file://) voltam como estão.
     */
    fun canonicalMediaKey(uri: String): String {
        val match = MEDIA_STORE_ITEM.matchEntire(uri.trim()) ?: return uri.trim()
        return "media:" + match.groupValues[3]
    }

    /** Qualidade do arquivo para escolher a cópia que fica: FLAC 24-bit > FLAC 16-bit > MP3/M4A 320 > resto. */
    fun qualityRank(codec: String, bitsPerSample: Int?): Int =
        when {
            codec.equals("flac", ignoreCase = true) -> 2_000 + (bitsPerSample ?: 16).coerceIn(0, 64)
            codec.equals("mp3", ignoreCase = true) -> 1_000
            codec.equals("m4a", ignoreCase = true) || codec.equals("aac", ignoreCase = true) -> 950
            else -> 0
        }

    /** Mesma faixa só quando as durações conhecidas não divergem além de [toleranceSec] (0 = desconhecida). */
    fun durationsMatch(aSec: Int, bSec: Int, toleranceSec: Int = DURATION_TOLERANCE_SEC): Boolean =
        aSec <= 0 || bSec <= 0 || kotlin.math.abs(aSec - bSec) <= toleranceSec

    const val DURATION_TOLERANCE_SEC = 3

    /** Assinatura pré-computada de uma faixa para comparações O(1) em lotes grandes. */
    data class TrackSignature(
        val normalizedKey: String,
        val versionTags: Set<String>,
        val detailKeys: Set<String>,
    )

    fun trackSignature(title: String): TrackSignature? {
        val key = normalizedKey(title)
        if (key.isEmpty()) return null
        return TrackSignature(
            normalizedKey = key,
            versionTags = versionTags(title),
            detailKeys = detailKeys(title),
        )
    }

    fun sameTrack(a: String, b: String): Boolean {
        val keyA = normalizedKey(a)
        return keyA.isNotEmpty() && keyA == normalizedKey(b) &&
            versionTags(a) == versionTags(b) && detailKeys(a) == detailKeys(b)
    }

    /** Abaixo disso um "MP3" é cabeçalho ou prévia, não a faixa. */
    const val MIN_AUDIO_BYTES = 200_000L

    /** Bitrate médio real mínimo (kbps) para aceitar MP3/M4A em alta qualidade (exclui 128/192 kbps). */
    const val MIN_HIGH_QUALITY_LOSSY_KBPS = 240
    private const val MIN_DURATION_FOR_LOSSY_BITRATE_CHECK_SEC = 15

    /**
     * Valida se o arquivo lossy (MP3/M4A) tem bitrate real compatível com alta qualidade (≥ 240 kbps).
     * Durações ausentes ou muito curtas (< 15s) validam apenas por [MIN_AUDIO_BYTES].
     */
    fun isHighQualityLossyBitrate(sizeBytes: Long, durationSec: Int?): Boolean {
        if (sizeBytes < MIN_AUDIO_BYTES) return false
        if (durationSec == null || durationSec < MIN_DURATION_FOR_LOSSY_BITRATE_CHECK_SEC) return true
        val avgKbps = (sizeBytes * 8L) / (durationSec * 1000L)
        return avgKbps >= MIN_HIGH_QUALITY_LOSSY_KBPS
    }

    /** [fileName] é o MP3 desta faixa (mesmo título e mesma versão)? */
    fun isMp3Of(title: String, fileName: String): Boolean =
        fileName.endsWith(".mp3", ignoreCase = true) && sameTrack(title, fileName.substringBeforeLast('.'))

    /** [fileName] é um arquivo de alta qualidade lossy (MP3/M4A) desta faixa? */
    fun isLossyAudioOf(title: String, fileName: String): Boolean =
        (fileName.endsWith(".mp3", ignoreCase = true) ||
            fileName.endsWith(".m4a", ignoreCase = true)) &&
            sameTrack(title, fileName.substringBeforeLast('.'))

    /** Procura entre os nomes de arquivo já existentes um que seja a mesma faixa. */
    fun findExisting(title: String, fileNames: Collection<String>): String? =
        fileNames.firstOrNull { name -> isFlacOf(title, name) }

    /** [fileName] é o FLAC desta faixa (mesmo título e mesma versão)? */
    fun isFlacOf(title: String, fileName: String): Boolean =
        fileName.endsWith(".flac", ignoreCase = true) && sameTrack(title, fileName.substringBeforeLast('.'))

    enum class Problem { OK, EMPTY, TOO_SMALL, NOT_FLAC, BAD_STREAMINFO, TRUNCATED }

    data class FlacInfo(val sampleRate: Int, val bitsPerSample: Int, val channels: Int, val totalSamples: Long) {
        val seconds: Double get() = if (sampleRate > 0) totalSamples.toDouble() / sampleRate else 0.0
        val label: String get() = "$bitsPerSample-bit / ${"%.1f".format(sampleRate / 1000.0)} kHz"
    }

    /** Lê o bloco STREAMINFO (primeiros 42 bytes). Não decodifica o áudio. */
    fun parseStreamInfo(header: ByteArray): FlacInfo? {
        if (header.size < 42 || header[0] != 'f'.code.toByte() || header[1] != 'L'.code.toByte() ||
            header[2] != 'a'.code.toByte() || header[3] != 'C'.code.toByte()
        ) return null
        if ((header[4].toInt() and 0x7F) != 0) return null // primeiro bloco precisa ser STREAMINFO
        val b = IntArray(42) { header[it].toInt() and 0xFF }
        val o = 8 + 10 // depois do cabeçalho do bloco + min/max block/frame size
        val sampleRate = (b[o] shl 12) or (b[o + 1] shl 4) or (b[o + 2] shr 4)
        val channels = ((b[o + 2] shr 1) and 0x07) + 1
        val bits = (((b[o + 2] and 0x01) shl 4) or (b[o + 3] shr 4)) + 1
        val total = ((b[o + 3] and 0x0F).toLong() shl 32) or (b[o + 4].toLong() shl 24) or
            (b[o + 5].toLong() shl 16) or (b[o + 6].toLong() shl 8) or b[o + 7].toLong()
        if (sampleRate !in 8000..768000 || bits !in 4..32) return null
        return FlacInfo(sampleRate, bits, channels, total)
    }

    fun classify(size: Long, header: ByteArray): Problem {
        if (size <= 0L) return Problem.EMPTY
        if (size < 64 * 1024) return Problem.TOO_SMALL
        if (header.size < 4 || String(header, 0, 4, Charsets.ISO_8859_1) != "fLaC") return Problem.NOT_FLAC
        val info = parseStreamInfo(header) ?: return Problem.BAD_STREAMINFO
        // Integridade profunda: detecta FLAC truncado quando o cabeçalho anuncia >= 30s mas o tamanho
        // real fica abaixo do mínimo físico plausível (~120 kbps 16-bit / ~320 kbps 24-bit).
        if (info.seconds >= 30.0) {
            val minBytesPerSecond = if (info.bitsPerSample >= 24) 40_000.0 else 15_000.0
            if (size.toDouble() / info.seconds < minBytesPerSecond) {
                return Problem.TRUNCATED
            }
        }
        return Problem.OK
    }

    /** Arquivo saudável já existente? Um arquivo quebrado não deve impedir um novo download. */
    fun isHealthy(size: Long, header: ByteArray): Boolean = classify(size, header) == Problem.OK

    /** Agrupa nomes (com caminho) que representam a mesma faixa: duplicatas. */
    fun duplicateGroups(paths: Collection<String>): List<List<String>> =
        paths.groupBy(::duplicateKey).values.filter { it.size > 1 }

    /** Mesma chave = mesma faixa na mesma pasta (nome com variação mínima: "(1)", acento, caixa). */
    fun duplicateKey(path: String): String {
        val stem = path.substringAfterLast('/').substringBeforeLast('.')
        val dir = path.substringBeforeLast('/', "")
        return dir.lowercase() + "|" + normalizedKey(stem) + "|" + versionTags(stem).sorted().joinToString(",") +
            "|" + detailKeys(stem).sorted().joinToString(",")
    }

    /**
     * Qualidade pedida já atendida? Evita baixar de novo quando o arquivo existente é igual
     * ou melhor; só baixa de novo se pediram mais do que o arquivo tem.
     */
    fun existingIsAdequate(existing: FlacInfo?, requestedBits: Int, requestedRate: Int): Boolean =
        existing != null && existing.bitsPerSample >= requestedBits && existing.sampleRate >= requestedRate

    /** O que a fonte oferece não passa do que o arquivo já tem? Qualidade desconhecida: baixa. */
    fun sourceIsNoBetter(existing: FlacInfo, sourceBits: Int?, sourceRate: Int?): Boolean =
        sourceBits != null && sourceRate != null && sourceBits > 0 && sourceRate > 0 &&
            existingIsAdequate(existing, sourceBits, sourceRate)

    data class Spectral(val cutoffKhz: Double, val ratioDb: Double, val verdict: String) {
        /** Corte abaixo de ~17 kHz num FLAC: provavelmente veio de MP3/AAC convertido. */
        val suspicious: Boolean get() = cutoffKhz < 17.0
    }

    /**
     * Mesmo critério do Zero Music Windows (audio_engine.spectral_lossless_check): média do espectro
     * em janelas de 8192, compara 16–18, 18–20 e 20+ kHz com a faixa de 2–10 kHz.
     */
    fun spectralCheck(samples: FloatArray, sampleRate: Int): Spectral {
        val n = 8192
        if (samples.size < n || sampleRate < 32000) return Spectral(sampleRate / 2000.0, -99.0, "Amostra curta")
        val window = DoubleArray(n) { 0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * it / (n - 1)) }
        val acc = DoubleArray(n / 2 + 1)
        var count = 0
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        var start = 0
        while (start + n <= samples.size && count < 64) {
            for (k in 0 until n) { re[k] = samples[start + k] * window[k]; im[k] = 0.0 }
            fft(re, im)
            for (k in acc.indices) acc[k] += re[k] * re[k] + im[k] * im[k]
            count++
            start += n / 2
        }
        val binHz = sampleRate.toDouble() / n
        fun bandDb(lo: Double, hi: Double): Double {
            val a = (lo / binHz).toInt().coerceIn(0, acc.size - 1)
            val b = (hi / binHz).toInt().coerceIn(0, acc.size)
            if (b <= a) return -120.0
            var sum = 0.0
            for (k in a until b) sum += acc[k] / count
            return 10 * kotlin.math.log10(maxOf(sum / (b - a), 1e-18))
        }
        val mid = bandDb(2000.0, 10000.0)
        val b16 = bandDb(16000.0, 18000.0)
        val b18 = bandDb(18000.0, 20000.0)
        val b20 = bandDb(20000.0, minOf(22050.0, sampleRate * 0.49))
        val cutoff = when {
            b20 - mid > -58 -> minOf(22.05, sampleRate / 2000.0)
            b18 - mid > -60 -> 19.5
            b16 - mid > -62 -> 17.5
            else -> 15.8
        }
        val verdict = when {
            cutoff >= 19.5 -> "Lossless genuíno"
            cutoff >= 17.0 -> "Atenção (~%.1f kHz)".format(cutoff)
            else -> "Suspeita de conversão de MP3/AAC (~%.1f kHz)".format(cutoff)
        }
        return Spectral(cutoff, b20 - mid, verdict)
    }

    /** FFT radix-2 in-place (n potência de 2). */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * Math.PI / len
            val wr = kotlin.math.cos(ang); val wi = kotlin.math.sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
