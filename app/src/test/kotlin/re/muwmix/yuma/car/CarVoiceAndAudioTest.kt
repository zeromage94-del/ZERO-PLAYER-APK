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
        assertNotNull(speaker)
        assertEquals(CarAudioProfiles.PhoneSpeaker.id, speaker?.id)
    }

    @Test
    fun `detects wake word anywhere in noisy utterance, wake-word-only trigger, and natural playlist phrases`() {
        // Ruído/letra de fundo antes de "Sentra" no carro
        val noisy = CarVoiceCommandParser.parse("a musica tocando sentra tocar Creep do Radiohead", wakeWord = "Sentra", requireWakeWord = true)
        assertTrue(noisy is CarVoiceCommand.PlayQuery)
        assertEquals("creep radiohead", (noisy as CarVoiceCommand.PlayQuery).query)

        // Apenas palavra de ativação -> dispara abertura do Google Voz
        assertTrue(CarVoiceCommandParser.isWakeWordOnly("Sentra", wakeWord = "Sentra"))
        assertTrue(CarVoiceCommandParser.isWakeWordOnly("Ei Centra", wakeWord = "Sentra"))
        assertTrue(CarVoiceCommandParser.isWakeWordOnly("som de fundo sentra", wakeWord = "Sentra"))
        assertFalse(CarVoiceCommandParser.isWakeWordOnly("Sentra tocar Creep", wakeWord = "Sentra"))
        assertFalse(CarVoiceCommandParser.isWakeWordOnly("conversa normal no carro", wakeWord = "Sentra"))

        // Frases naturais de playlist
        val myPlaylist = CarVoiceCommandParser.parse("Sentra tocar minha playlist de rock", wakeWord = "Sentra", requireWakeWord = true)
        assertTrue(myPlaylist is CarVoiceCommand.PlayPlaylist)
        assertEquals("rock", (myPlaylist as CarVoiceCommand.PlayPlaylist).query)
        assertEquals("tocar playlist rock", CarVoiceCommandParser.toPlaybackSearchText(myPlaylist))

        // Comando de playlist sem nome abre seletor rápido de playlists
        assertEquals(
            CarVoiceCommand.ShowPlaylists,
            CarVoiceCommandParser.parse("Sentra tocar playlist", wakeWord = "Sentra", requireWakeWord = true),
        )

        // Seleção do melhor candidato dentre alternativas do Google Voz
        val picked = CarVoiceCommandParser.selectBestCandidate(
            candidates = listOf("sentra tocar play list tudão", "sentra tocar playlist tudão"),
            wakeWord = "Sentra",
            requireWakeWord = true,
        )
        assertNotNull(picked)
        assertTrue(picked!!.second is CarVoiceCommand.PlayPlaylist)
        assertEquals("tudao", (picked.second as CarVoiceCommand.PlayPlaylist).query)
    }

    @Test
    fun `wave detector triggers on both IR proximity wave and Galaxy S25 ambient light shadow wave without false positives`() {
        val detector = CarWaveDetector()

        // 1) Aceno no sensor de proximidade (5cm -> 0cm -> 5cm em 120ms) dispara
        assertFalse(detector.onProximitySample(distanceCm = 5f, maxRangeCm = 5f, nowMs = 1_000L))
        assertFalse(detector.onProximitySample(distanceCm = 0f, maxRangeCm = 5f, nowMs = 1_100L))
        assertTrue(detector.onProximitySample(distanceCm = 5f, maxRangeCm = 5f, nowMs = 1_220L))

        // Cooldown evita disparo duplicado logo em seguida
        assertFalse(detector.onProximitySample(distanceCm = 0f, maxRangeCm = 5f, nowMs = 1_500L))
        assertFalse(detector.onProximitySample(distanceCm = 5f, maxRangeCm = 5f, nowMs = 1_650L))

        // 2) Cobertura prolongada (bolso / suporte por 2s) NÃO dispara
        assertFalse(detector.onProximitySample(distanceCm = 0f, maxRangeCm = 5f, nowMs = 5_000L))
        assertFalse(detector.onProximitySample(distanceCm = 5f, maxRangeCm = 5f, nowMs = 7_000L))

        // 3) Aceno por sombra no sensor de luz (Galaxy S25+ com proximidade virtual): 120 lux -> 18 lux -> 115 lux em 180ms
        val lightDetector = CarWaveDetector()
        assertFalse(lightDetector.onLightSample(lux = 120f, nowMs = 1_000L))
        assertFalse(lightDetector.onLightSample(lux = 120f, nowMs = 1_100L))
        assertFalse(lightDetector.onLightSample(lux = 18f, nowMs = 1_200L))
        assertTrue(lightDetector.onLightSample(lux = 115f, nowMs = 1_380L))

        // 4) Entrar em túnel (escurece por >2s e só clareia depois) NÃO dispara
        assertFalse(lightDetector.onLightSample(lux = 120f, nowMs = 5_000L))
        assertFalse(lightDetector.onLightSample(lux = 8f, nowMs = 5_100L))
        assertFalse(lightDetector.onLightSample(lux = 8f, nowMs = 7_000L))
        assertFalse(lightDetector.onLightSample(lux = 120f, nowMs = 7_200L))

        // 5) Cabine escura à noite (5 lux -> 1 lux -> 5 lux) NÃO gera falso positivo
        val nightDetector = CarWaveDetector()
        assertFalse(nightDetector.onLightSample(lux = 5f, nowMs = 1_000L))
        assertFalse(nightDetector.onLightSample(lux = 1f, nowMs = 1_100L))
        assertFalse(nightDetector.onLightSample(lux = 5f, nowMs = 1_250L))
    }

    @Test
    fun `voice music filter blocks podcasts, commentary, Arabic or Hindi shows, fan edits, and slowed remixes while keeping real songs`() {
        // Casos reais dos logs do usuário
        assertFalse(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "Diljit Dosanjh ने Coldplay को लेकर उठाए सवाल! Indian Artists पर ही पाबंदी क्यों? | EP 06",
                artist = "26 de nov.",
                album = "Filmy Pol Khol",
                durationSec = null,
                query = "coldplay",
            ),
        )
        assertFalse(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "بودكاست عن أغنية Coldplay Fix You",
                artist = "قناة بودكاست",
                album = null,
                durationSec = 240,
                query = "fix you coldplay",
            ),
        )
        assertFalse(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "Chris Martin, Dakota at Oval Maidan | Cyrus ft. Punit Pania #comedypodcast #coldplay #chrismartin",
                artist = "22 de jan. de 2025",
                album = "Ask Me Anything - Cyrus Says",
                durationSec = null,
                query = "coldplay",
            ),
        )
        assertFalse(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "Fix You: A História da música do Coldplay",
                artist = "20 de set. de 2024",
                album = "Supertramp Revelado: A Profunda Mensagem de The Logical Song",
                durationSec = 420,
                query = "fix you coldplay",
            ),
        )
        assertFalse(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "Best of Coldplay ♡ [Coldplay Concert Setlist]",
                artist = "𝓯𝓪𝓷 𝓮𝓭𝓲𝓽𝓼",
                album = null,
                durationSec = 3600,
                query = "coldplay",
            ),
        )
        assertFalse(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "montagem tudao (extreme slowed)",
                artist = "benzo, pxtrick",
                album = null,
                durationSec = 97,
                query = "tudao",
            ),
        )
        // Se o usuário pediu explicitamente slowed, permite
        assertTrue(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "montagem tudao (extreme slowed)",
                artist = "benzo, pxtrick",
                album = null,
                durationSec = 97,
                query = "montagem tudao slowed",
            ),
        )

        // Músicas reais sempre passam
        assertTrue(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "Fix You",
                artist = "Coldplay",
                album = "X&Y",
                durationSec = 295,
                musicVideoType = "MUSIC_VIDEO_TYPE_ATV",
                query = "fix you coldplay",
            ),
        )
        assertTrue(
            CarVoiceMusicFilter.isValidMusicTrack(
                title = "Fluorescent Adolescent",
                artist = "Arctic Monkeys",
                album = "Favourite Worst Nightmare",
                durationSec = 183,
                musicVideoType = "MUSIC_VIDEO_TYPE_ATV",
                query = "fluorescent adolescent",
            ),
        )

        // Prateleiras permitidas vs bloqueadas
        assertTrue(CarVoiceMusicFilter.isAllowedSummaryShelf("", isTopResults = true))
        assertTrue(CarVoiceMusicFilter.isAllowedSummaryShelf("Músicas", isTopResults = false))
        assertTrue(CarVoiceMusicFilter.isAllowedSummaryShelf("Songs", isTopResults = false))
        assertFalse(CarVoiceMusicFilter.isAllowedSummaryShelf("Episódios", isTopResults = false))
        assertFalse(CarVoiceMusicFilter.isAllowedSummaryShelf("Podcasts", isTopResults = false))
        assertFalse(CarVoiceMusicFilter.isAllowedSummaryShelf("Vídeos", isTopResults = false))

        // Limpeza de título para casar YouTube com FLAC baixado
        assertEquals(
            "the scientist",
            CarVoiceMusicFilter.cleanTitleForLocalMatch("The Scientist (Official Video)"),
        )
        assertEquals(
            "viva la vida",
            CarVoiceMusicFilter.cleanTitleForLocalMatch("Viva La Vida (Remastered HD)"),
        )

        // Política de bypass de FLAC no Modo Carro (streaming leve)
        assertTrue(
            re.muwmix.yuma.playback.resolvers.shouldBypassFlac(
                lowData = false,
                metered = false,
                carLightweightStreaming = true,
            ),
        )
        assertFalse(
            re.muwmix.yuma.playback.resolvers.shouldBypassFlac(
                lowData = false,
                metered = true,
                carLightweightStreaming = false,
            ),
        )
    }

    @Test
    fun `isCarDevice rejects bluetooth headphones and only auto-detects car profiles`() {
        assertFalse(isCarDevice(address = "11:22:33", deviceClass = null, chosenAddresses = emptySet(), deviceName = "AirPods Pro"))
        assertFalse(isCarDevice(address = "11:22:33", deviceClass = null, chosenAddresses = emptySet(), deviceName = "Galaxy Buds3 Pro"))
        assertFalse(isCarDevice(address = "11:22:33", deviceClass = null, chosenAddresses = emptySet(), deviceName = "HUAWEI FreeClip 2"))
        assertFalse(isCarDevice(address = "11:22:33", deviceClass = null, chosenAddresses = emptySet(), deviceName = "Sony WH-1000XM5"))
        assertTrue(isCarDevice(address = "AA:BB:CC", deviceClass = null, chosenAddresses = emptySet(), deviceName = "Nissan Sentra"))
        assertTrue(isCarDevice(address = "AA:BB:CC", deviceClass = null, chosenAddresses = emptySet(), deviceName = "MY-CAR"))
    }

    @Test
    fun `manual voice button does not strip wake words appearing mid-sentence inside song titles`() {
        val zeroSong = CarVoiceCommandParser.parse("tocar Zero", wakeWord = "Sentra", requireWakeWord = false)
        assertTrue(zeroSong is CarVoiceCommand.PlayQuery)
        assertEquals("zero", (zeroSong as CarVoiceCommand.PlayQuery).query)

        val centroSong = CarVoiceCommandParser.parse("tocar no centro da cidade", wakeWord = "Sentra", requireWakeWord = false)
        assertTrue(centroSong is CarVoiceCommand.PlayQuery)
        assertEquals("no centro cidade", (centroSong as CarVoiceCommand.PlayQuery).query)
    }
}
