package re.muwmix.yuma.ui.player.player_0.buttons

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.download.DownloadedTrack
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.ui.state.SignalOrigin

class PlayerBottomBarStateTest {
    @Test
    fun offlineOriginIsAlwaysDownloadedEvenBeforeCatalogLoads() {
        assertTrue(
            isCurrentTrackDownloaded(
                origin = SignalOrigin.OFFLINE,
                trackUrl = "yt123",
                title = "Around the World",
                artist = "Daft Punk",
                durationMs = 429_000L,
                album = "Homework",
                downloadedTracks = null,
            ),
        )
    }

    @Test
    fun streamOriginBecomesDownloadedWhenCatalogHasMatchingFlac() {
        val catalog =
            DownloadedTracks(
                listOf(
                    DownloadedTrack(
                        title = "Around the World",
                        artist = "Daft Punk",
                        durationSec = 429,
                        album = "Homework",
                        codec = "flac",
                    ),
                ),
            )

        assertTrue(
            isCurrentTrackDownloaded(
                origin = SignalOrigin.STREAM,
                trackUrl = "other_id",
                title = "Around the World",
                artist = "Daft Punk",
                durationMs = 429_000L,
                album = "Homework",
                downloadedTracks = catalog,
            ),
        )
    }

    @Test
    fun youtubeOriginBecomesDownloadedWhenYoutubeIdMatchesInCatalog() {
        val catalog =
            DownloadedTracks(
                listOf(
                    DownloadedTrack(
                        title = "Bohemian Rhapsody (Remastered 2011)",
                        artist = "Queen",
                        durationSec = 354,
                        youtubeId = "fJ9rUzIMcZQ",
                    ),
                ),
            )

        assertTrue(
            isCurrentTrackDownloaded(
                origin = SignalOrigin.YOUTUBE,
                trackUrl = "fJ9rUzIMcZQ",
                title = "Queen - Bohemian Rhapsody Official Video",
                artist = "Queen Official",
                durationMs = 359_000L,
                album = null,
                downloadedTracks = catalog,
            ),
        )
    }

    @Test
    fun onlineTrackMissingFromCatalogIsNotDownloaded() {
        val catalog =
            DownloadedTracks(
                listOf(
                    DownloadedTrack(
                        title = "One More Time",
                        artist = "Daft Punk",
                        durationSec = 320,
                        codec = "flac",
                    ),
                ),
            )

        assertFalse(
            isCurrentTrackDownloaded(
                origin = SignalOrigin.STREAM,
                trackUrl = "abc999",
                title = "Around the World",
                artist = "Daft Punk",
                durationMs = 429_000L,
                album = "Homework",
                downloadedTracks = catalog,
            ),
        )
    }

    @Test
    fun onlineTrackWithoutCatalogIsNotDownloaded() {
        assertFalse(
            isCurrentTrackDownloaded(
                origin = SignalOrigin.YOUTUBE,
                trackUrl = "abc999",
                title = "Around the World",
                artist = "Daft Punk",
                durationMs = 429_000L,
                album = null,
                downloadedTracks = null,
            ),
        )
    }
}
