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

        val galaxyBuds = CarAudioProfiles.resolveForDevice(
            deviceName = "Galaxy Buds3 Pro",
            deviceAddress = "11:22:33:44:55:66",
            isKnownCar = false,
            autoEnabled = true,
            defaultProfileId = CarAudioProfiles.SentraBose.id,
        )
        assertEquals(CarAudioProfiles.GalaxyBudsPro.id, galaxyBuds?.id)

        val freeClip2 = CarAudioProfiles.resolveForDevice(
            deviceName = "HUAWEI FreeClip 2",
            deviceAddress = "22:33:44:55:66:77",
            isKnownCar = false,
            autoEnabled = true,
            defaultProfileId = CarAudioProfiles.AUTO_DETECT_ID,
        )
        assertNotNull(freeClip2)
        assertEquals(CarAudioProfiles.HuaweiFreeClip2.id, freeClip2!!.id)
        assertEquals(10, freeClip2.gainsDb.size)
        assertTrue(freeClip2.preampDb <= -4.0f)

        val jblTune = CarAudioProfiles.detectFromDeviceName("JBL Tune 770NC")
        assertEquals(CarAudioProfiles.JblHeadphones.id, jblTune?.id)

        val unknownNonCar = CarAudioProfiles.resolveForDevice(
            deviceName = "Random BT Speaker",
            deviceAddress = "99:88:77:66:55:44",
            isKnownCar = false,
            autoEnabled = true,
            defaultProfileId = CarAudioProfiles.SentraBose.id,
        )
        assertNull(unknownNonCar)
    }

    @Test
    fun `parses playlist, album, radio and download voice commands`() {
        val playlist = CarVoiceCommandParser.parse("Sentra, tocar playlist Tudao", wakeWord = "Sentra")
        assertTrue(playlist is CarVoiceCommand.PlayPlaylist)
        assertEquals("tudao", (playlist as CarVoiceCommand.PlayPlaylist).query)

        val album = CarVoiceCommandParser.parse("Sentra tocar álbum Pablo Honey", wakeWord = "Sentra")
        assertTrue(album is CarVoiceCommand.PlayAlbum)
        assertEquals("pablo honey", (album as CarVoiceCommand.PlayAlbum).query)

        assertEquals(CarVoiceCommand.StartRadio, CarVoiceCommandParser.parse("Sentra, rádio dessa música"))
        assertEquals(CarVoiceCommand.DownloadCurrent, CarVoiceCommandParser.parse("Sentra, baixar essa música"))
        assertEquals(CarVoiceCommand.DownloadCurrent, CarVoiceCommandParser.parse("baixar em flac"))
    }

    @Test
    fun `round-trips custom per-device EQ curves and resolves PhoneSpeaker`() {
        val curve =
            CarAudioProfiles.SavedDeviceEqCurve(
                label = "HUAWEI FreeClip 2",
                preampDb = -4.0f,
                gainsDb = listOf(4.0f, 3.5f, 2.0f, 1.0f, 0.0f, 0.5f, 1.5f, 2.0f, 1.0f, -0.5f),
            )
        val encoded = CarAudioProfiles.encodeCustomCurves(mapOf("22:33:44:55:66:77" to curve))
        val decoded = CarAudioProfiles.decodeCustomCurves(encoded)
        assertEquals(1, decoded.size)
        assertEquals(-4.0f, decoded["22:33:44:55:66:77"]!!.preampDb, 0.01f)
        assertEquals(10, decoded["22:33:44:55:66:77"]!!.gainsDb.size)

        val resolved =
            CarAudioProfiles.resolveForDevice(
                deviceName = "HUAWEI FreeClip 2",
                deviceAddress = "22:33:44:55:66:77",
                isKnownCar = false,
                autoEnabled = true,
                defaultProfileId = CarAudioProfiles.AUTO_DETECT_ID,
                deviceOverrides = mapOf("22:33:44:55:66:77" to CarAudioProfiles.CUSTOM_SAVED_ID),
                customCurves = decoded,
            )
        assertNotNull(resolved)
        assertTrue(resolved!!.displayName.contains("Personalizado"))
        assertEquals(4.0f, resolved.gainsDb[0], 0.01f)

        val speaker =
            CarAudioProfiles.resolveForDevice(
                deviceName = "Alto-falante",
                deviceAddress = CarAudioProfiles.PHONE_SPEAKER_KEY,
                isKnownCar = false,
                autoEnabled = true,
                defaultProfileId = CarAudioProfiles.OFF_ID,
                deviceOverrides = mapOf(CarAudioProfiles.PHONE_SPEAKER_KEY to CarAudioProfiles.PhoneSpeaker.id),
            )
        assertEquals(CarAudioProfiles.PhoneSpeaker.id, speaker?.id)
    }
}
