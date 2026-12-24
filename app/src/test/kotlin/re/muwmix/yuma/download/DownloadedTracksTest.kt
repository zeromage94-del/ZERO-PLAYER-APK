package re.muwmix.yuma.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadedTracksTest {
    private fun file(
        title: String,
        artist: String,
        durationSec: Int? = 240,
        codec: String = "flac",
        size: Long = 30_000_000L,
        album: String = "",
    ) = DownloadedTrack(title, artist, durationSec, album, size, mockk(), codec)

    @Test
    fun theSameSongIsFoundInAnotherAlbumOrWithAnotherSpelling() {
        val tracks =
            DownloadedTracks(
                listOf(
                    file("Thunderstruck", "AC_DC", 292),
                    file("Só Hoje (1)", "Jota Quest"),
                    file("Midnight City", "M83, Convidado"),
                ),
            )

        assertNotNull(tracks.find("Thunderstruck - 2003 Remastered Version", "AC/DC", 293))
        assertNotNull(tracks.find("Thunderstruck (Remastered 2020)", "AC/DC", 292))
        assertNotNull(tracks.find("SO HOJE", "Jota Quest", 241))
        assertNotNull(tracks.find("Midnight City (feat. Someone)", "M83", 239))
        assertNotNull(tracks.find("M83 - Midnight City (Official Video)", "M83", 241))
        // Nas listas o subtítulo traz mais coisas além do artista.
        assertNotNull(tracks.find("Midnight City", "M83 • 12 mi de reproduções", 240))
    }

    @Test
    fun anotherSongOrAnotherVersionIsNeverUsed() {
        val tracks =
            DownloadedTracks(
                listOf(
                    file("Hello", "Adele", 295),
                    file("Kids (Soulwax Remix)", "MGMT", 300),
                    file("WASTE - Sped Up Version", "KXLLSWXTCH", 100),
                ),
            )

        assertNull("outro artista", tracks.find("Hello", "Lionel Richie", 295))
        assertNull("outra duração", tracks.find("Hello", "Adele", 320))
        assertNull("ao vivo", tracks.find("Hello (Live at the Royal Albert Hall)", "Adele", 295))
        assertNull("duração desconhecida", tracks.find("Hello", "Adele", null))
        assertNull("outro remix", tracks.find("Kids (Pet Shop Boys Remix)", "MGMT", 300))
        assertNotNull(tracks.find("Kids - Soulwax Remix", "MGMT", 300))
        assertNull("versão normal", tracks.find("WASTE", "KXLLSWXTCH", 100))
    }

    @Test
    fun withoutTheDurationOnlyTheSameAlbumIsCertain() {
        val tracks = DownloadedTracks(listOf(file("Thunderstruck", "AC_DC", 292, album = "The Razors Edge")))

        assertNotNull(tracks.find("Thunderstruck", "AC/DC", null, "The Razors Edge"))
        assertNotNull(tracks.find("Thunderstruck", "AC/DC", -1, "The Razors Edge"))
        assertNull(tracks.find("Thunderstruck", "AC/DC", null, "Live at River Plate"))
        assertNull(tracks.find("Thunderstruck", "AC/DC", 320, "The Razors Edge"))
        assertTrue(tracks.mayHave("Thunderstruck", "AC/DC"))
        assertFalse(tracks.mayHave("Thunderstruck", "Steve 'n' Seagulls"))
    }

    @Test
    fun theBestFileWinsAndTheYouTubeDownloadComesLast() {
        val youtube = DownloadedTrack("Hello", "Adele", 295, youtubeId = "abc")
        val mp3 = file("Hello", "Adele", 295, codec = "mp3", size = 90_000_000L)
        val cd = file("Hello", "Adele", 295, size = 30_000_000L)
        val hiRes = file("Hello", "Adele", 295, size = 60_000_000L)
        val tracks = DownloadedTracks(listOf(youtube, mp3, cd, hiRes))

        assertEquals(hiRes, tracks.find("Hello", "Adele", 295))
        assertEquals(youtube, tracks.find("Hello", "Adele", 295) { it.youtubeId != null })
        assertEquals(mp3, DownloadedTracks(listOf(youtube, mp3)).find("Hello", "Adele", 295))
    }

    @Test
    fun matchesAlternateFileTitleAndReturnsAllSupersededCopies() {
        val flac16 = DownloadedTrack(
            title = "I Hope to Be Around (Album V)",
            artist = "Men I Trust",
            durationSec = 206,
            album = "Oncle Jazz",
            sizeBytes = 25_000_000L,
            uri = mockk(),
            codec = "flac",
            alternateTitle = "I Hope to Be Around",
        )
        val mp3 = DownloadedTrack(
            title = "I Hope to Be Around",
            artist = "Men I Trust",
            durationSec = 211, // 5s de diferença entre fontes (dentro da tolerância de 6s)
            album = "Singles",
            sizeBytes = 8_000_000L,
            uri = mockk(),
            codec = "mp3",
        )
        val yt = DownloadedTrack(
            title = "I Hope to Be Around",
            artist = "Men I Trust",
            durationSec = 207,
            youtubeId = "dQw4w9WgXcQ",
        )
        val tracks = DownloadedTracks(listOf(flac16, mp3, yt))

        val all = tracks.findAll("I Hope to Be Around", "Men I Trust", 206)
        assertEquals(3, all.size)
        assertTrue(flac16 in all)
        assertTrue(mp3 in all)
        assertTrue(yt in all)
    }

    @Test
    fun localFirstPlaybackMatchesSearchResultWithoutDurationOrWithVideoIntro() {
        val flac24 = DownloadedTrack(
            title = "Tree Among Shrubs",
            artist = "Men I Trust",
            durationSec = 188,
            album = "Untourable Album",
            sizeBytes = 60_700_000L,
            uri = mockk(),
            codec = "flac",
        )
        val tracks = DownloadedTracks(listOf(flac24))

        // Resultado de busca do YouTube sem duração nem álbum
        assertEquals(flac24, tracks.findBestByTitleAndArtist("Tree Among Shrubs", "Men I Trust", durationSec = null, album = null))
        // Videoclipe oficial do YouTube com 12s de introdução extra
        assertEquals(flac24, tracks.findBestByTitleAndArtist("Tree Among Shrubs (Official Video)", "Men I Trust", durationSec = 200))
        // Versão diferente (ao vivo / remix) continua rejeitada
        assertNull(tracks.findBestByTitleAndArtist("Tree Among Shrubs (Live)", "Men I Trust", durationSec = null))
        assertNull(tracks.findBestByTitleAndArtist("Tree Among Shrubs (Remix)", "Men I Trust", durationSec = 188))
    }

    @Test
    fun matchesMainMixAcrossDashAndParensAndDeluxeAlbumWithoutDuration() {
        val mix = file("Stay with Me (Original Club Mix)", "Artist X", durationSec = 310, album = "Future Nostalgia")
        val tracks = DownloadedTracks(listOf(mix))

        // Mesmo mix com hífen e diferença de 7s de masterização (dentro da tolerância de 8s)
        assertEquals(mix, tracks.find("Stay with Me - Original Club Mix", "Artist X", durationSec = 317))
        // Sem duração mas álbum compatível com edição Deluxe
        assertEquals(mix, tracks.find("Stay with Me - Original Club Mix", "Artist X", durationSec = null, album = "Future Nostalgia (Deluxe Edition)"))
        // Ainda rejeita outro álbum completamente diferente sem duração
        assertNull(tracks.find("Stay with Me - Original Club Mix", "Artist X", durationSec = null, album = "Live in London"))
    }
}
