package moe.rukamori.archivetune.download

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Etiqueta ID3v2.3 (título, artista, álbum, capa...) para os MP3 do Qobuz, que chegam sem nenhuma.
 * Os quadros de áudio são copiados byte a byte depois dela. Um MP3 que já traz ID3 fica como está.
 */
object Mp3TagWriter {
    private const val UTF_16 = 1
    private const val FRONT_COVER = 3

    fun write(input: InputStream, output: OutputStream, tags: FlacMetadataWriter.Tags, cover: ByteArray? = null) {
        val start = ByteArray(3)
        var read = 0
        while (read < start.size) {
            val n = input.read(start, read, start.size - read)
            if (n < 0) break
            read += n
        }
        val alreadyTagged = read == 3 && String(start, Charsets.ISO_8859_1) == "ID3"
        if (!alreadyTagged) output.write(buildTag(tags, cover))
        output.write(start, 0, read)
        input.copyTo(output, 256 * 1024)
        output.flush()
    }

    /** A etiqueta inteira, ou nada quando não há o que gravar. */
    internal fun buildTag(tags: FlacMetadataWriter.Tags, cover: ByteArray?): ByteArray {
        val frames = ByteArrayOutputStream()
        val values = tags.toComments().groupBy({ it.first }, { it.second })

        fun text(id: String, value: String?) {
            if (!value.isNullOrBlank()) frames.frame(id, byteArrayOf(UTF_16.toByte()) + utf16(value))
        }
        text("TIT2", values["TITLE"]?.first())
        text("TPE1", values["ARTIST"]?.joinToString(", "))
        text("TPE2", values["ALBUMARTIST"]?.first())
        text("TALB", values["ALBUM"]?.first())
        text("TYER", values["DATE"]?.first()?.take(4))
        text("TRCK", values["TRACKNUMBER"]?.first()?.let { n -> values["TRACKTOTAL"]?.first()?.let { "$n/$it" } ?: n })
        text("TPOS", values["DISCNUMBER"]?.first())
        text("TCON", values["GENRE"]?.first())
        text("TSRC", values["ISRC"]?.first())
        val mime = cover?.let(FlacMetadataWriter::imageMime)
        if (cover != null && mime != null) {
            val header = byteArrayOf(0) + mime.toByteArray(Charsets.US_ASCII) + byteArrayOf(0, FRONT_COVER.toByte(), 0)
            frames.frame("APIC", header + cover)
        }
        val body = frames.toByteArray()
        if (body.isEmpty()) return body
        // Tamanho "synchsafe": 7 bits por byte, para nunca parecer o início de um quadro de áudio.
        val size = ByteArray(4) { i -> ((body.size ushr (7 * (3 - i))) and 0x7F).toByte() }
        return "ID3".toByteArray(Charsets.US_ASCII) + byteArrayOf(3, 0, 0) + size + body
    }

    private fun utf16(value: String): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + value.toByteArray(Charsets.UTF_16LE)

    private fun ByteArrayOutputStream.frame(id: String, data: ByteArray) {
        write(id.toByteArray(Charsets.US_ASCII))
        for (shift in intArrayOf(24, 16, 8, 0)) write((data.size ushr shift) and 0xFF)
        write(0)
        write(0)
        write(data)
    }
}
