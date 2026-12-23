package re.muwmix.yuma.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarVoiceAndAudioTest {
    @Test
    fun `parses wake word Sentra with natural Portuguese song request`() {
        val cmd = CarVoiceCommandParser.parse("Sentra, tocar Creep do Radiohead", wakeWord = "Sentra", requireWakeWord = true)
        assertTrue(cmd is CarVoiceCommand.PlayQuery)
        val play = cmd as CarVoiceCommand.PlayQuery
        assertEquals("creep radiohead", play.query)
        assertTrue(play.hadWakeWord)
        assertFalse(play.preferOnline)
        assertFalse(play.offlineOnly)
        assertFalse(play.playNext)

        // Variações fonéticas comuns do SODA pt-BR para "Sentra"
        val phonetic = CarVoiceCommandParser.parse("centra tocar Sunsetz", wakeWord = "Sentra", requireWakeWord = true)
        assertTrue(phonetic is CarVoiceCommand.PlayQuery)
        assertEquals("sunsetz", (phonetic as CarVoiceCommand.PlayQuery).query)
    }

    @Test
    fun `ignores conversation without wake word when hands-free requires wake word`() {
        val cmd = CarVoiceCommandParser.parse("olha que trânsito pesado hoje", wakeWord = "Sentra", requireWakeWord = true)
        assertNull(cmd)
    }

    @Test
    fun `parses YouTube modifier, downloads modifier, playNext and direct transport commands`() {
        val yt = CarVoiceCommandParser.parse("Ei Sentra, colocar Tree Among Shrubs no YouTube") as CarVoiceCommand.PlayQuery
        assertEquals("tree among shrubs", yt.query)
        assertTrue(yt.preferOnline)

        val dl = CarVoiceCommandParser.parse("Sentra tocar Lauren nos meus downloads") as CarVoiceCommand.PlayQuery
        assertEquals("lauren", dl.query)
        assertTrue(dl.offlineOnly)

        val queue = CarVoiceCommandParser.parse("Sentra colocar na fila Sunsetz") as CarVoiceCommand.PlayQuery
        assertEquals("sunsetz", queue.query)
        assertTrue(queue.playNext)

        assertEquals(CarVoiceCommand.Next, CarVoiceCommandParser.parse("Sentra, próxima"))
        assertEquals(CarVoiceCommand.Pause, CarVoiceCommandParser.parse("Ok Sentra pausar"))
        assertEquals(CarVoiceCommand.Like, CarVoiceCommandParser.parse("curtir"))
    }

    @Test
    fun `matches downloaded tracks across title and artist tokens prioritizing FLAC`() {
        val flacScore = CarVoiceCommandParser.matchDownloadedScore(
            query = "creep radiohead",
            title = "Creep",
            artist = "Radiohead",
            codec = "flac",
        )
        val mp3Score = CarVoiceCommandParser.matchDownloadedScore(
            query = "creep radiohead",
            title = "Creep",
            artist = "Radiohead",
            codec = "mp3",
        )
        val missScore = CarVoiceCommandParser.matchDownloadedScore(
            query = "creep radiohead",
            title = "Sunsetz",
            artist = "Cigarettes After Sex",
            codec = "flac",
        )
        assertTrue(flacScore > mp3Score)
        assertTrue(mp3Score > 0)
        assertEquals(0, missScore)
    }

    @Test
    fun `detects Nissan Sentra Bose automatically from Bluetooth name and respects overrides`() {
        val sentra = CarAudioProfiles.resolveForDevice(
            deviceName = "MY-CAR",
            deviceAddress = "AA:BB:CC:11:22:33",
            isKnownCar = true,
            autoEnabled = true,
            defaultProfileId = CarAudioProfiles.AUTO_DETECT_ID,
        )
        assertNotNull(sentra)
        assertEquals(CarAudioProfiles.SentraBose.id, sentra!!.id)
        assertEquals(10, sentra.gainsDb.size)

        val nissan = CarAudioProfiles.detectFromDeviceName("Nissan Sentra 2024")
        assertEquals(CarAudioProfiles.SentraBose.id, nissan?.id)

        val overridden = CarAudioProfiles.resolveForDevice(
            deviceName = "MY-CAR",
            deviceAddress = "AA:BB:CC:11:22:33",
            isKnownCar = true,
            autoEnabled = true,
            defaultProfileId = CarAudioProfiles.AUTO_DETECT_ID,
            deviceOverrides = mapOf("AA:BB:CC:11:22:33" to CarAudioProfiles.JblAuto.id),
        )
        assertEquals(CarAudioProfiles.JblAuto.id, overridden?.id)

        val headphones = CarAudioProfiles.resolveForDevice(
            deviceName = "Galaxy Buds3 Pro",
            deviceAddress = "11:22:33:44:55:66",
            isKnownCar = false,
            autoEnabled = true,
            defaultProfileId = CarAudioProfiles.SentraBose.id,
        )
        assertNull(headphones)
    }
}
