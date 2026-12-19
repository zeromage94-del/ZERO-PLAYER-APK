package re.muwmix.yuma.playback.queue

import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.models.PersistQueue
import re.muwmix.yuma.models.QueueData
import re.muwmix.yuma.models.QueueType
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.time.LocalDateTime

/**
 * Reads a `queue.bin` written by a Release build up to 2.0.0, where R8 had renamed
 * [MediaMetadata], its nested classes and the [QueueData]/[QueueType] subclasses. Those names
 * differ in every build, so `ObjectInputStream` cannot resolve them.
 *
 * Only the names changed: R8 hands out field names in declaration order, so sorting the fields
 * by name restores that order. Each class is accepted only when its field types match exactly.
 * The serialized models are identical in every release that wrote this file.
 */
internal object LegacyQueueReader {
    // queue.bin files were written before the package moved from moe.rukamori.archivetune.
    private val PERSIST_QUEUE_NAMES =
        setOf(PersistQueue::class.java.name, "moe.rukamori.archivetune.models.PersistQueue")

    /** Throws when the payload is not a legacy queue with the expected structure. */
    fun read(input: InputStream): PersistQueue {
        val root = JavaStreamParser(DataInputStream(input.buffered())).parse() as ParsedObject
        require(root.desc.name in PERSIST_QUEUE_NAMES) { "Unexpected root ${root.desc.name}" }
        val data = (root.named("queueData") as ParsedObject?)?.toQueueData()
        return PersistQueue(
            title = root.named("title") as String?,
            items = (root.named("items") as ParsedObject).elements().map { (it as ParsedObject).toMediaMetadata() },
            mediaItemIndex = root.named("mediaItemIndex") as Int,
            position = root.named("position") as Long,
            // QueueType objects have no fields to tell them apart; each one has its own QueueData.
            queueType =
                when (data) {
                    null -> QueueType.LIST
                    is QueueData.YouTubeData -> QueueType.YOUTUBE
                    is QueueData.YouTubeAlbumRadioData -> QueueType.YOUTUBE_ALBUM_RADIO
                    is QueueData.LocalAlbumRadioData -> QueueType.LOCAL_ALBUM_RADIO
                },
            queueData = data,
        )
    }

    private const val STRING = "Ljava/lang/String;"
    private const val LIST = "Ljava/util/List;"
    private const val DATE = "Ljava/time/LocalDateTime;"

    /** Stands for a reference to another renamed class. */
    private const val RENAMED = "L?;"

    private val METADATA_TYPES =
        listOf(STRING, STRING, LIST, "I", STRING, RENAMED, STRING, STRING, STRING, "Z", "Z", DATE, DATE, "Z")

    private fun ParsedObject.toMediaMetadata(): MediaMetadata {
        val v = declaredValues()
        require(v.matches(METADATA_TYPES)) { "Unexpected metadata fields in ${desc.name}" }
        return MediaMetadata(
            id = v.at(0),
            title = v.at(1),
            artists = v.at<ParsedObject>(2).elements().map { (it as ParsedObject).toArtist() },
            duration = v.at(3),
            thumbnailUrl = v.at(4),
            album = v.at<ParsedObject?>(5)?.toAlbum(),
            setVideoId = v.at(6),
            spotifyTrackId = v.at(7),
            isrc = v.at(8),
            explicit = v.at(9),
            liked = v.at(10),
            likedDate = v.at<ParsedObject?>(11)?.toLocalDateTime(),
            inLibrary = v.at<ParsedObject?>(12)?.toLocalDateTime(),
            isMusicVideo = v.at(13),
        )
    }

    private fun ParsedObject.toArtist(): MediaMetadata.Artist {
        val v = declaredValues()
        require(v.matches(listOf(STRING, STRING, STRING))) { "Unexpected artist fields in ${desc.name}" }
        return MediaMetadata.Artist(id = v.at(0), name = v.at(1), thumbnailUrl = v.at(2))
    }

    private fun ParsedObject.toAlbum(): MediaMetadata.Album {
        val v = declaredValues()
        require(v.matches(listOf(STRING, STRING))) { "Unexpected album fields in ${desc.name}" }
        return MediaMetadata.Album(id = v.at(0), title = v.at(1))
    }

    private fun ParsedObject.toQueueData(): QueueData {
        val v = declaredValues()
        return when {
            v.matches(listOf(STRING, STRING, STRING, "Z")) ->
                QueueData.YouTubeData(v.at(0), v.at(1), v.at(2), v.at(3))
            v.matches(listOf(STRING, "I", STRING, "Z")) ->
                QueueData.YouTubeAlbumRadioData(v.at(0), v.at(1), v.at(2), v.at(3))
            v.matches(listOf(STRING, "I", STRING, STRING, "Z")) ->
                QueueData.LocalAlbumRadioData(v.at(0), v.at(1), v.at(2), v.at(3), v.at(4))
            else -> error("Unexpected queue data fields in ${desc.name}")
        }
    }

    /** Fields of the object's own class, in the order the source declared them. */
    private fun ParsedObject.declaredValues(): List<Pair<String, Any?>> =
        desc.fields
            .sortedWith(compareBy({ it.name.length }, { it.name }))
            .map { it.type to fields[desc to it.name] }

    private fun List<Pair<String, Any?>>.matches(types: List<String>): Boolean =
        size == types.size &&
            indices.all { i ->
                val type = this[i].first
                if (types[i] == RENAMED) type.startsWith("L") && !type.startsWith("Ljava/") else type == types[i]
            }

    @Suppress("UNCHECKED_CAST")
    private fun <T> List<Pair<String, Any?>>.at(index: Int): T = this[index].second as T

    private fun ParsedObject.named(name: String): Any? {
        require(desc to name in fields) { "Missing field $name" }
        return fields[desc to name]
    }

    private fun ParsedObject.elements(): List<Any?> =
        when {
            desc.name == "java.util.ArrayList" -> contents.filter { it !is ByteArray }
            desc.name == "java.util.Collections\$SingletonList" -> listOf(named("element"))
            desc.name == "java.util.Arrays\$ArrayList" -> (named("a") as List<*>)
            // Kotlin's EmptyList: renamed as well, and the only list without any state.
            fields.isEmpty() && contents.isEmpty() -> emptyList()
            else -> error("Unsupported list ${desc.name}")
        }

    /** Mirrors `java.time.Ser`, the external form of [LocalDateTime]. */
    private fun ParsedObject.toLocalDateTime(): LocalDateTime {
        require(desc.name == "java.time.Ser") { "Unexpected date ${desc.name}" }
        val data = DataInputStream(ByteArrayInputStream(contents.single() as ByteArray))
        require(data.readByte().toInt() == LOCAL_DATE_TIME_TYPE) { "Unexpected java.time type" }
        val year = data.readInt()
        val month = data.readByte().toInt()
        val day = data.readByte().toInt()
        // Trailing zero units are omitted; the last unit written is then bit-inverted.
        val time = IntArray(3)
        var complete = true
        for (i in time.indices) {
            val value = data.readByte().toInt()
            time[i] = if (value < 0) value.inv() else value
            if (value < 0) {
                complete = false
                break
            }
        }
        val nano = if (complete) data.readInt() else 0
        return LocalDateTime.of(year, month, day, time[0], time[1], time[2], nano)
    }

    private const val LOCAL_DATE_TIME_TYPE = 5
}

private class ParsedField(
    val name: String,
    val type: String,
)

private class ParsedClass(
    val name: String,
) {
    var flags = 0
    var fields: List<ParsedField> = emptyList()
    var parent: ParsedClass? = null
}

private class ParsedObject(
    val desc: ParsedClass,
) {
    val fields = HashMap<Pair<ParsedClass, String>, Any?>()

    /** What custom `writeObject`/`writeExternal` methods wrote: raw [ByteArray] blocks and objects. */
    val contents = ArrayList<Any?>()
}

/** Minimal reader of the Java Object Serialization protocol that never loads the named classes. */
private class JavaStreamParser(
    private val input: DataInputStream,
) {
    private val handles = ArrayList<Any?>()

    fun parse(): Any? {
        require(input.readUnsignedShort() == 0xACED && input.readUnsignedShort() == 5) { "Not a Java stream" }
        return readContent(input.readUnsignedByte())
    }

    private fun readContent(tag: Int): Any? =
        when (tag) {
            TC_NULL -> null
            TC_REFERENCE -> handles[input.readInt() - BASE_HANDLE]
            TC_STRING -> input.readUTF().also(handles::add)
            TC_OBJECT -> readObject()
            TC_ARRAY -> readArray()
            TC_BLOCKDATA -> ByteArray(input.readUnsignedByte()).also(input::readFully)
            else -> error("Unsupported stream tag $tag")
        }

    private fun readClassDesc(): ParsedClass? =
        when (val tag = input.readUnsignedByte()) {
            TC_NULL -> null
            TC_REFERENCE -> handles[input.readInt() - BASE_HANDLE] as ParsedClass
            TC_CLASSDESC -> {
                val desc = ParsedClass(input.readUTF())
                input.readLong()
                handles.add(desc)
                desc.flags = input.readUnsignedByte()
                desc.fields =
                    List(input.readUnsignedShort()) {
                        val code = input.readUnsignedByte().toChar()
                        val name = input.readUTF()
                        val isReference = code == 'L' || code == '['
                        ParsedField(name, if (isReference) readContent(input.readUnsignedByte()) as String else "$code")
                    }
                readUntilEnd { }
                desc.parent = readClassDesc()
                desc
            }
            else -> error("Unsupported class descriptor tag $tag")
        }

    private fun readObject(): ParsedObject {
        val desc = requireNotNull(readClassDesc())
        val result = ParsedObject(desc)
        handles.add(result)
        generateSequence(desc) { it.parent }.toList().asReversed().forEach { current ->
            if (current.flags and SC_EXTERNALIZABLE != 0) {
                require(current.flags and SC_BLOCK_DATA != 0) { "Unsupported externalizable ${current.name}" }
                readUntilEnd(result.contents::add)
            } else {
                current.fields.forEach { result.fields[current to it.name] = readValue(it.type) }
                if (current.flags and SC_WRITE_METHOD != 0) readUntilEnd(result.contents::add)
            }
        }
        return result
    }

    private fun readArray(): List<Any?> {
        val desc = requireNotNull(readClassDesc())
        val result = ArrayList<Any?>()
        handles.add(result)
        repeat(input.readInt()) { result.add(readValue(desc.name.substring(1))) }
        return result
    }

    private fun readValue(type: String): Any? =
        when (type[0]) {
            'B' -> input.readByte()
            'C' -> input.readChar()
            'D' -> input.readDouble()
            'F' -> input.readFloat()
            'I' -> input.readInt()
            'J' -> input.readLong()
            'S' -> input.readShort()
            'Z' -> input.readBoolean()
            else -> readContent(input.readUnsignedByte())
        }

    private inline fun readUntilEnd(onContent: (Any?) -> Unit) {
        while (true) {
            val tag = input.readUnsignedByte()
            if (tag == TC_ENDBLOCKDATA) return
            onContent(readContent(tag))
        }
    }

    private companion object {
        const val BASE_HANDLE = 0x7E0000
        const val TC_NULL = 0x70
        const val TC_REFERENCE = 0x71
        const val TC_CLASSDESC = 0x72
        const val TC_OBJECT = 0x73
        const val TC_STRING = 0x74
        const val TC_ARRAY = 0x75
        const val TC_BLOCKDATA = 0x77
        const val TC_ENDBLOCKDATA = 0x78
        const val SC_WRITE_METHOD = 0x01
        const val SC_EXTERNALIZABLE = 0x04
        const val SC_BLOCK_DATA = 0x08
    }
}
