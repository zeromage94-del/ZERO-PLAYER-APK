package re.muwmix.yuma.localmedia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalFileRulesTest {
    private val primary = "external_primary"
    private val card = "1234-abcd"

    private fun song(id: Long) = "content://media/external/audio/media/$id"

    private fun reading(
        vararg seen: Pair<Long, String>,
        volumes: Set<String>,
    ) = MediaStoreReading(volumeById = mapOf(*seen), readVolumes = volumes)

    private fun state(
        uri: String,
        reading: MediaStoreReading?,
        known: Map<Long, String> = emptyMap(),
    ) = LocalFileRules.mediaStoreState(uri, reading, known::get)

    @Test
    fun `a file deleted from a mounted volume is gone`() {
        val reading = reading(1L to primary, volumes = setOf(primary))

        assertEquals(FileState.PRESENT, state(song(1), reading))
        assertEquals(FileState.GONE, state(song(2), reading, known = mapOf(2L to primary)))
    }

    @Test
    fun `without a reading nothing is known`() {
        assertEquals(FileState.UNKNOWN, state(song(1), reading = null, known = mapOf(1L to primary)))
    }

    @Test
    fun `a file of a card that is out is unknown`() {
        val reading = reading(1L to primary, volumes = setOf(primary))

        assertEquals(FileState.UNKNOWN, state(song(2), reading, known = mapOf(2L to card)))
    }

    @Test
    fun `a missing file whose volume was never seen is unknown`() {
        assertEquals(FileState.UNKNOWN, state(song(2), reading(1L to primary, volumes = setOf(primary))))
    }

    @Test
    fun `the volume written in the address is enough`() {
        val reading = reading(volumes = setOf(primary))

        assertEquals(FileState.GONE, state("content://media/external_primary/audio/media/7", reading))
        assertEquals(FileState.UNKNOWN, state("content://media/$card/audio/media/7", reading))
    }

    @Test
    fun `an address that is not a MediaStore audio is unknown`() {
        val reading = reading(volumes = setOf(primary))

        assertEquals(FileState.UNKNOWN, state("content://media/external/file/7", reading, known = mapOf(7L to primary)))
        assertEquals(FileState.UNKNOWN, state("content://media/external/audio/media/", reading))
    }

    @Test
    fun `a document is gone only when its folder still answers`() {
        fun state(
            document: DocumentAnswer,
            treeRoot: DocumentAnswer,
        ) = LocalFileRules.documentState(document) { treeRoot }

        assertEquals(FileState.GONE, state(DocumentAnswer.NOT_FOUND, treeRoot = DocumentAnswer.FOUND))
        assertEquals(FileState.UNKNOWN, state(DocumentAnswer.NOT_FOUND, treeRoot = DocumentAnswer.NOT_FOUND))
        assertEquals(FileState.UNKNOWN, state(DocumentAnswer.NOT_FOUND, treeRoot = DocumentAnswer.NO_ANSWER))
        assertEquals(FileState.UNKNOWN, state(DocumentAnswer.NO_ANSWER, treeRoot = DocumentAnswer.FOUND))
        assertEquals(FileState.PRESENT, state(DocumentAnswer.FOUND, treeRoot = DocumentAnswer.NO_ANSWER))
    }

    @Test
    fun `the scan removes deleted songs and songs left out by the user filter`() {
        val reading = reading(1L to primary, volumes = setOf(primary))
        val known = mapOf(2L to primary)

        val removable = LocalFileRules.removableAfterScan(listOf(song(1), song(2)), reading) { state(it, reading, known) }

        assertEquals(listOf(song(1), song(2)), removable)
    }

    @Test
    fun `an empty scan removes nothing without a reading of the volumes`() {
        val known = mapOf(1L to primary, 2L to card)

        assertEquals(
            emptyList<String>(),
            LocalFileRules.removableAfterScan(listOf(song(1), song(2)), reading = null) { state(it, reading = null, known) },
        )
    }

    @Test
    fun `the scan keeps songs of a card that is out or that came in halfway`() {
        // O cartão apareceu na leitura, mas não estava montado desde o começo da varredura.
        val reading = reading(1L to primary, 3L to card, volumes = setOf(primary))
        val known = mapOf(2L to card)
        val document = "content://com.android.externalstorage.documents/document/primary%3Aa.mp3"

        val removable =
            LocalFileRules.removableAfterScan(listOf(song(2), song(3), document), reading) { uri ->
                if (uri == document) FileState.PRESENT else state(uri, reading, known)
            }

        assertEquals(emptyList<String>(), removable)
    }

    @Test
    fun `the record of a card that is out is kept`() {
        val stored = mapOf(primary to "1,2", card to "8,9")

        val records = LocalFileRules.volumeRecords(reading(1L to primary, 3L to primary, volumes = setOf(primary)), stored, dropMissing = true)

        assertEquals(mapOf(primary to "1,3", card to "8,9"), records)
        assertEquals(mapOf(1L to primary, 3L to primary, 8L to card, 9L to card), LocalFileRules.knownVolumes(records))
    }

    @Test
    fun `the record keeps missing files until their entries are removed`() {
        val stored = mapOf(primary to "1,2")

        val records = LocalFileRules.volumeRecords(reading(3L to primary, volumes = setOf(primary)), stored, dropMissing = false)

        assertEquals(mapOf(primary to "1,2,3"), records)
    }

    @Test
    fun `old Android paths use the MediaStore volume names`() {
        val root = "/storage/emulated/0"

        assertEquals(primary, LocalFileRules.volumeOfPath("$root/Music/a.mp3", root))
        assertEquals(card, LocalFileRules.volumeOfPath("/storage/1234-ABCD/Music/a.mp3", root))
        assertNull(LocalFileRules.volumeOfPath("/data/a.mp3", root))
    }
}
