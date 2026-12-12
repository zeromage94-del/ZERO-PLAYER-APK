package moe.rukamori.archivetune.innertube.pages

import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.innertube.models.MusicResponsiveHeaderRenderer
import moe.rukamori.archivetune.innertube.playback.TranscriptUnavailableException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveHeaderSerializationTest {
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    @Test
    fun headerWithoutButtonsIsAccepted() {
        val header =
            json.decodeFromString<MusicResponsiveHeaderRenderer>(
                """{"title":{"runs":[{"text":"Músicas curtidas"}]},"subtitle":{"runs":[]}}""",
            )
        assertTrue(header.buttons.isEmpty())
        assertEquals("Músicas curtidas", header.title.runs?.firstOrNull()?.text)
    }

    @Test
    fun missingTranscriptErrorCarriesNoUrlNorStackTrace() {
        val error = TranscriptUnavailableException(400)
        assertFalse(error.message.orEmpty().contains("key="))
        assertEquals(0, error.stackTrace.size)
    }
}
