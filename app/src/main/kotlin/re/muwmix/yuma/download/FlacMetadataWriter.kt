package re.muwmix.yuma.download

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import re.muwmix.yuma.flaccore.streaming.FlacTrackInfo

/**
 * Grava metadados em FLAC nativo sem tocar no áudio (Kotlin puro, sem dependências Android).
 *
 * Reescreve só o cabeçalho: STREAMINFO, SEEKTABLE, CUESHEET e APPLICATION são copiados como estão,
 * o bloco VORBIS_COMMENT é mesclado (tags da fonte são mantidas; só campos vazios são preenchidos),
 * uma capa (PICTURE tipo 3) é adicionada quando o arquivo não tem nenhuma, e os quadros de áudio são
 * copiados byte a byte. Nunca inventa valores: campos vazios não são gravados.
 */
object FlacMetadataWriter {
    private const val TYPE_STREAMINFO = 0
    private const val TYPE_PADDING = 1
    private const val TYPE_VORBIS_COMMENT = 4
    private const val TYPE_PICTURE = 6
    private const val MAX_BLOCK = 0xFFFFFF
    private const val MAX_METADATA_BLOCK_BYTES = 16 * 1024 * 1024
    private const val MAX_TOTAL_METADATA_BYTES = 24L * 1024 * 1024
    private const val MAX_PICTURE_BYTES = 12 * 1024 * 1024
    private const val MAX_VORBIS_COMMENT_BYTES = 2 * 1024 * 1024
    private const val PADDING_BYTES = 4096

    class InvalidFlacException(message: String) : Exception(message)

    data class Tags(
        val title: String? = null,
        val artists: List<String> = emptyList(),
        val album: String? = null,
        val albumArtist: String? = null,
        val date: String? = null,
        val trackNumber: String? = null,
        val trackTotal: String? = null,
        val discNumber: String? = null,
        val genre: String? = null,
        val isrc: String? = null,
        val comment: String? = null,
        val lyrics: String? = null,
    ) {
        /** Pares (CHAVE, valor) não vazios, no padrão Vorbis Comment. Vários artistas = várias tags ARTIST. */
        fun toComments(): List<Pair<String, String>> {
            val out = mutableListOf<Pair<String, String>>()
            fun add(key: String, v: String?) {
                val s = v?.trim().orEmpty()
                if (s.isNotEmpty() && s != "0") out += key to s
            }
            add("TITLE", title)
            artists.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { out += "ARTIST" to it }
            add("ALBUM", album)
            add("ALBUMARTIST", albumArtist)
            add("DATE", date)
            add("TRACKNUMBER", trackNumber)
            add("TRACKTOTAL", trackTotal)
            add("DISCNUMBER", discNumber)
            add("GENRE", genre)
            add("ISRC", isrc?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf { ISRC_RE.matches(it) })
            add("COMMENT", comment)
            add("LYRICS", lyrics)
            return out
        }

        /**
         * Preenche o que falta com o catálogo da fonte. Número da faixa, do disco e data dependem do
         * álbum: só valem quando a fonte escolheu a faixa do mesmo álbum (não de uma coletânea).
         */
        fun completedWith(info: FlacTrackInfo?): Tags {
            if (info == null) return this
            val sameAlbum =
                album.isNullOrBlank() || info.album?.let { LibraryCheck.normalizedKey(it) == LibraryCheck.normalizedKey(album) } == true
            return copy(
                album = album?.takeIf(String::isNotBlank) ?: info.album,
                trackNumber = trackNumber ?: info.trackNumber?.takeIf { sameAlbum }?.toString(),
                discNumber = discNumber ?: info.discNumber?.takeIf { sameAlbum }?.toString(),
                date = date ?: info.releaseDate?.takeIf { sameAlbum },
                genre = genre ?: info.genre,
                isrc = isrc ?: info.isrc,
            )
        }
    }

    private val ISRC_RE = Regex("^[A-Z]{2}[A-Z0-9]{3}\\d{7}$")
    private val REPLAYGAIN_DB_RE = Regex("""([+-]?\d+(?:\.\d+)?)""")

    /** Metadados extraídos de um arquivo FLAC em uma única leitura sequencial do cabeçalho. */
    data class FlacScanMetadata(
        val streamInfo: LibraryCheck.FlacInfo?,
        val lyrics: String?,
        val pictureBytes: ByteArray?,
    )

    /**
     * Lê STREAMINFO (bits/sampleRate/duração), VORBIS_COMMENT (letras) e opcionalmente PICTURE (capa)
     * em uma única abertura do stream FLAC, sem instanciar MediaMetadataRetriever nativo.
     */
    fun readScanMetadata(
        input: InputStream,
        extractPicture: Boolean = false,
    ): FlacScanMetadata? =
        runCatching {
            val magic = input.readExactly(4)
            if (!(magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                    magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte())
            ) {
                return@runCatching null
            }
            var streamInfo: LibraryCheck.FlacInfo? = null
            var syncedLyrics: String? = null
            var unsyncedLyrics: String? = null
            var frontCover: ByteArray? = null
            var fallbackCover: ByteArray? = null
            var count = 0
            while (count++ < 1024) {
                val h = input.readExactly(4)
                val last = (h[0].toInt() and 0x80) != 0
                val type = h[0].toInt() and 0x7F
                val len = ((h[1].toInt() and 0xFF) shl 16) or ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
                if (type == 127) return@runCatching null
                when {
                    type == TYPE_STREAMINFO && len == 34 -> {
                        val payload = input.readExactly(34)
                        val header42 = ByteArray(42)
                        magic.copyInto(header42, 0)
                        h.copyInto(header42, 4)
                        payload.copyInto(header42, 8)
                        streamInfo = LibraryCheck.parseStreamInfo(header42)
                    }
                    type == TYPE_VORBIS_COMMENT && len in 8..MAX_VORBIS_COMMENT_BYTES -> {
                        val (_, comments) = parseVorbisComment(input.readExactly(len))
                        for ((k, v) in comments) {
                            val trimmed = v.trim()
                            if (trimmed.isEmpty()) continue
                            when (k) {
                                "SYNCEDLYRICS", "SYNCLYRICS" -> syncedLyrics = trimmed
                                "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS" -> unsyncedLyrics = trimmed
                            }
                        }
                    }
                    extractPicture && type == TYPE_PICTURE && len in 33..MAX_PICTURE_BYTES -> {
                        val d = input.readExactly(len)
                        val extracted = extractPicturePayload(d)
                        if (extracted != null) {
                            if (readBe32(d, 0) == 3 && frontCover == null) {
                                frontCover = extracted
                            } else if (fallbackCover == null) {
                                fallbackCover = extracted
                            }
                        }
                    }
                    else -> input.skipExactly(len)
                }
                if (last) break
            }
            FlacScanMetadata(
                streamInfo = streamInfo,
                lyrics = syncedLyrics ?: unsyncedLyrics,
                pictureBytes = frontCover ?: fallbackCover,
            )
        }.getOrNull()

    /**
     * Extrai os bytes brutos da capa (bloco PICTURE tipo 6) lendo apenas o cabeçalho do FLAC,
     * pulando blocos irrelevantes sem alocar memória extra e limitando tamanho para prevenir OOM.
     */
    fun readPictureBytes(input: InputStream): ByteArray? =
        runCatching {
            val magic = input.readExactly(4)
            if (!(magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                    magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte())
            ) {
                return@runCatching null
            }
            var fallbackPic: ByteArray? = null
            var count = 0
            while (count++ < 1024) {
                val h = input.readExactly(4)
                val last = (h[0].toInt() and 0x80) != 0
                val type = h[0].toInt() and 0x7F
                val len = ((h[1].toInt() and 0xFF) shl 16) or ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
                if (type == 127) return@runCatching null
                if (type == TYPE_PICTURE && len in 33..MAX_PICTURE_BYTES) {
                    val d = input.readExactly(len)
                    val extracted = extractPicturePayload(d)
                    if (extracted != null) {
                        if (readBe32(d, 0) == 3) return@runCatching extracted
                        if (fallbackPic == null) fallbackPic = extracted
                    }
                } else {
                    input.skipExactly(len)
                }
                if (last) break
            }
            fallbackPic
        }.getOrNull()

    private fun extractPicturePayload(d: ByteArray): ByteArray? {
        if (d.size <= 32) return null
        var p = 4 // picture type (4 bytes)
        if (p + 4 > d.size) return null
        val mimeLen = readBe32(d, p)
        p += 4
        if (mimeLen < 0 || mimeLen > d.size - p - 4) return null
        p += mimeLen
        val descLen = readBe32(d, p)
        p += 4
        if (descLen < 0 || descLen > d.size - p - 20) return null
        p += descLen
        p += 16 // width, height, depth, colors
        val dataLen = readBe32(d, p)
        p += 4
        if (dataLen <= 0 || dataLen > MAX_PICTURE_BYTES || dataLen > d.size - p) return null
        return d.copyOfRange(p, p + dataLen)
    }

    private fun readBe32(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    /**
     * Lê apenas o bloco VORBIS_COMMENT do cabeçalho FLAC (pulando capas/padding sem alocar RAM)
     * e extrai REPLAYGAIN_TRACK_GAIN (ou ALBUM_GAIN) em dB.
     */
    fun readReplayGainTrackDb(input: InputStream): Float? =
        runCatching {
            val magic = input.readExactly(4)
            if (!(magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                    magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte())
            ) {
                return@runCatching null
            }
            var count = 0
            while (count++ < 1024) {
                val h = input.readExactly(4)
                val last = (h[0].toInt() and 0x80) != 0
                val type = h[0].toInt() and 0x7F
                val len = ((h[1].toInt() and 0xFF) shl 16) or ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
                if (type == 127) return@runCatching null
                if (type == TYPE_VORBIS_COMMENT && len in 8..MAX_VORBIS_COMMENT_BYTES) {
                    val (_, comments) = parseVorbisComment(input.readExactly(len))
                    val raw =
                        comments.firstOrNull { it.first == "REPLAYGAIN_TRACK_GAIN" }?.second
                            ?: comments.firstOrNull { it.first == "REPLAYGAIN_ALBUM_GAIN" }?.second
                            ?: return@runCatching null
                    val parsed = REPLAYGAIN_DB_RE.find(raw.trim())?.groupValues?.getOrNull(1)?.toFloatOrNull()
                    return@runCatching parsed?.takeIf { it.isFinite() && it in -24f..24f }
                } else {
                    input.skipExactly(len)
                }
                if (last) break
            }
            null
        }.getOrNull()

    /**
     * Converte REPLAYGAIN_TRACK_GAIN (referência -18 LUFS) para loudnessDb compatível com o YouTube (-14 LUFS):
     * assim FLAC local e streaming do YouTube tocam no mesmo volume real sem sustos ao trocar de faixa.
     */
    fun replayGainToYoutubeLoudnessDb(replayGainTrackGainDb: Float): Float =
        -(replayGainTrackGainDb + 4.0f)

    private class Block(val type: Int, val data: ByteArray)

    /** Lê os blocos de metadados; o stream fica posicionado no primeiro quadro de áudio. */
    private fun readBlocks(input: InputStream): List<Block> {
        val magic = input.readExactly(4)
        if (!(magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte())
        ) {
            throw InvalidFlacException("Não é um FLAC nativo (assinatura fLaC ausente)")
        }
        val blocks = mutableListOf<Block>()
        var totalMetadataBytes = 0L
        while (true) {
            val h = input.readExactly(4)
            val last = (h[0].toInt() and 0x80) != 0
            val type = h[0].toInt() and 0x7F
            val len = ((h[1].toInt() and 0xFF) shl 16) or ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
            if (type == 127) throw InvalidFlacException("Bloco de metadados inválido")
            if (len > MAX_METADATA_BLOCK_BYTES) {
                throw InvalidFlacException("Bloco de metadados excede o limite permitido ($len bytes)")
            }
            totalMetadataBytes += len
            if (totalMetadataBytes > MAX_TOTAL_METADATA_BYTES) {
                throw InvalidFlacException("Metadados excedem o limite total permitido ($totalMetadataBytes bytes)")
            }
            blocks += Block(type, input.readExactly(len))
            if (last) break
            if (blocks.size > 1024) throw InvalidFlacException("Metadados em excesso")
        }
        if (blocks.firstOrNull()?.type != TYPE_STREAMINFO || blocks.first().data.size != 34) {
            throw InvalidFlacException("STREAMINFO ausente ou inválido")
        }
        return blocks
    }

    /** Comentários Vorbis existentes (chave em maiúsculas). */
    fun parseVorbisComment(data: ByteArray): Pair<String, List<Pair<String, String>>> {
        var p = 0
        fun le32(): Int {
            if (p + 4 > data.size) throw InvalidFlacException("VORBIS_COMMENT truncado")
            val v = (data[p].toInt() and 0xFF) or ((data[p + 1].toInt() and 0xFF) shl 8) or
                ((data[p + 2].toInt() and 0xFF) shl 16) or ((data[p + 3].toInt() and 0xFF) shl 24)
            p += 4
            return v
        }
        fun str(n: Int): String {
            if (n < 0 || p + n > data.size) throw InvalidFlacException("VORBIS_COMMENT truncado")
            val s = String(data, p, n, Charsets.UTF_8)
            p += n
            return s
        }
        val vendor = str(le32())
        val count = le32()
        val out = mutableListOf<Pair<String, String>>()
        repeat(count.coerceIn(0, 10_000)) {
            val kv = str(le32())
            val i = kv.indexOf('=')
            if (i > 0) out += kv.substring(0, i).uppercase() to kv.substring(i + 1)
        }
        return vendor to out
    }

    fun buildVorbisComment(vendor: String, comments: List<Pair<String, String>>): ByteArray {
        val bos = ByteArrayOutputStream()
        fun le32(v: Int) {
            bos.write(v and 0xFF); bos.write((v ushr 8) and 0xFF); bos.write((v ushr 16) and 0xFF); bos.write((v ushr 24) and 0xFF)
        }
        val vb = vendor.toByteArray(Charsets.UTF_8)
        le32(vb.size); bos.write(vb)
        le32(comments.size)
        for ((k, v) in comments) {
            val b = "$k=$v".toByteArray(Charsets.UTF_8)
            le32(b.size); bos.write(b)
        }
        return bos.toByteArray()
    }

    fun imageMime(data: ByteArray): String? = when {
        data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte() -> "image/jpeg"
        data.size > 8 && data[0] == 0x89.toByte() && data[1] == 'P'.code.toByte() && data[2] == 'N'.code.toByte() -> "image/png"
        else -> null
    }

    fun buildPicture(image: ByteArray): ByteArray? {
        val mime = imageMime(image) ?: return null
        val bos = ByteArrayOutputStream()
        fun be32(v: Int) {
            bos.write((v ushr 24) and 0xFF); bos.write((v ushr 16) and 0xFF); bos.write((v ushr 8) and 0xFF); bos.write(v and 0xFF)
        }
        be32(3) // capa frontal
        val m = mime.toByteArray(Charsets.US_ASCII)
        be32(m.size); bos.write(m)
        val d = "Cover".toByteArray(Charsets.UTF_8)
        be32(d.size); bos.write(d)
        be32(0); be32(0); be32(24); be32(0) // largura/altura desconhecidas são permitidas (0)
        be32(image.size); bos.write(image)
        return bos.toByteArray().takeIf { it.size <= MAX_BLOCK }
    }

    /** Resultado da reescrita: campos gravados e se a capa foi adicionada. */
    data class Result(val writtenKeys: List<String>, val coverAdded: Boolean, val audioBytes: Long)

    /**
     * Copia [input] (FLAC nativo) para [output] com os metadados mesclados.
     * Lança [InvalidFlacException] se a entrada não for FLAC nativo — nada deve ser salvo nesse caso.
     */
    fun rewrite(input: InputStream, output: OutputStream, tags: Tags, cover: ByteArray? = null): Result {
        val blocks = readBlocks(input)
        val existingVc = blocks.firstOrNull { it.type == TYPE_VORBIS_COMMENT }
        val (vendor, existing) = existingVc?.let { parseVorbisComment(it.data) } ?: ("Zero Player" to emptyList())
        val existingKeys = existing.filter { it.second.isNotBlank() }.map { it.first }.toSet()
        val additions = tags.toComments().filter { (k, _) -> k !in existingKeys }
        val merged = existing + additions
        val hasPicture = blocks.any { it.type == TYPE_PICTURE }
        val picture = if (!hasPicture && cover != null) buildPicture(cover) else null

        val kept = blocks.filter { it.type != TYPE_VORBIS_COMMENT && it.type != TYPE_PADDING }
        val vcData = buildVorbisComment(vendor, merged)
        if (vcData.size > MAX_BLOCK) throw InvalidFlacException("Tags grandes demais")
        val outBlocks = mutableListOf<Block>()
        outBlocks += kept.first() // STREAMINFO sempre primeiro
        outBlocks += Block(TYPE_VORBIS_COMMENT, vcData)
        outBlocks += kept.drop(1)
        if (picture != null) outBlocks += Block(TYPE_PICTURE, picture)
        outBlocks += Block(TYPE_PADDING, ByteArray(PADDING_BYTES))

        output.write(byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()))
        outBlocks.forEachIndexed { i, b ->
            val last = i == outBlocks.lastIndex
            output.write((if (last) 0x80 else 0) or (b.type and 0x7F))
            output.write((b.data.size ushr 16) and 0xFF)
            output.write((b.data.size ushr 8) and 0xFF)
            output.write(b.data.size and 0xFF)
            output.write(b.data)
        }
        val audio = input.copyTo(output, 512 * 1024)
        output.flush()
        if (audio <= 0L) throw InvalidFlacException("FLAC sem quadros de áudio")
        return Result(additions.map { it.first }.distinct(), picture != null, audio)
    }

    private fun InputStream.readExactly(n: Int): ByteArray {
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = read(buf, read, n - read)
            if (r < 0) throw EOFException("Fim inesperado do arquivo FLAC")
            read += r
        }
        return buf
    }

    private fun InputStream.skipExactly(n: Int) {
        var remaining = n.toLong()
        val scratch = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val r = read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
                if (r < 0) throw EOFException("Fim inesperado do arquivo FLAC")
                remaining -= r
            }
        }
    }

    /** Tipo real do conteúdo pelos primeiros bytes (para não chamar de FLAC o que não é). */
    fun sniffContainer(header: ByteArray): String = when {
        header.size >= 4 && header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte() -> "flac"
        header.size >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte() -> "m4a"
        header.size >= 4 && header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte() -> "ogg"
        header.size >= 3 && header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte() -> "mp3"
        header.size >= 2 && header[0] == 0xFF.toByte() && (header[1].toInt() and 0xE0) == 0xE0 -> "mp3"
        else -> "desconhecido"
    }
}
