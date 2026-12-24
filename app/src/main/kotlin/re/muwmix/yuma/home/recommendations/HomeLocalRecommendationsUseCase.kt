/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.home.recommendations

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.LocalItem
import re.muwmix.yuma.db.entities.Song
import javax.inject.Inject

class HomeLocalRecommendationsUseCase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) {
        suspend fun loadForgottenFavorites(): List<Song> =
            withContext(Dispatchers.IO) {
                database
                    .forgottenFavorites()
                    .first()
                    .filter { song -> song.artists.none { it.blockedAt != null } }
                    .shuffled()
                    .take(20)
            }

        suspend fun loadKeepListening(): List<LocalItem> =
            withContext(Dispatchers.IO) {
                val fromTimeStamp = System.currentTimeMillis() - 86400000 * 7 * 2
                val keepListeningSongs =
                    database
                        .mostPlayedSongs(fromTimeStamp, limit = 15, offset = 5)
                        .first()
                        .filter { song -> song.artists.none { it.blockedAt != null } }
                        .shuffled()
                        .take(10)
                val keepListeningAlbums =
                    database
                        .mostPlayedAlbums(fromTimeStamp, limit = 8, offset = 2)
                        .first()
                        .filter { it.album.thumbnailUrl != null && it.artists.none { artist -> artist.blockedAt != null } }
                        .shuffled()
                        .take(5)
                val keepListeningArtists =
                    database
                        .mostPlayedArtists(fromTimeStamp)
                        .first()
                        .filter {
                            it.artist.blockedAt == null &&
                                it.artist.isYouTubeArtist &&
                                it.artist.thumbnailUrl != null
                        }.shuffled()
                        .take(5)
                (keepListeningSongs + keepListeningAlbums + keepListeningArtists).shuffled()
            }
    }
