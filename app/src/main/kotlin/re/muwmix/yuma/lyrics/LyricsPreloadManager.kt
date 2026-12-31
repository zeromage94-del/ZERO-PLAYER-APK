/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.lyrics

import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import re.muwmix.yuma.ai.hasAiKey
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.constants.LowDataModeKey
import re.muwmix.yuma.constants.PreTranslateNextLyricsKey
import re.muwmix.yuma.constants.PreloadQueueLyricsEnabledKey
import re.muwmix.yuma.constants.QueueLyricsPreloadCountKey
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.db.entities.LyricsEntity
import re.muwmix.yuma.lyrics.language.LyricsTranslationUseCase
import re.muwmix.yuma.models.MediaMetadata
import re.muwmix.yuma.utils.NetworkConnectivityObserver
import re.muwmix.yuma.utils.dataStore
import re.muwmix.yuma.utils.isLowDataModeActive
import re.muwmix.yuma.utils.reportException
import javax.inject.Inject

/**
 * Manages pre-loading of lyrics for upcoming songs in the queue.
 * This improves user experience by having lyrics ready when songs change.
 */
class LyricsPreloadManager
    @Inject
    constructor(
        @ApplicationContext private val context: android.content.Context,
        private val database: MusicDatabase,
        private val networkConnectivity: NetworkConnectivityObserver,
        private val lyricsHelper: LyricsHelper,
        private val translationUseCase: LyricsTranslationUseCase,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var preloadJob: Job? = null

        /**
         * Called when the current song changes in the player.
         * Triggers pre-loading of lyrics for the next N songs in the queue.
         *
         * @param currentIndex The index of the currently playing song in the queue
         * @param queue List of MediaMetadata for songs in the queue
         */
        fun onSongChanged(
            currentIndex: Int,
            queue: List<MediaMetadata>,
        ) {
            preloadJob?.cancel()
            // O Modo Carro não exibe letras: evita dezenas de requisições HTTP em segundo plano na estrada.
            if (CarMode.isOpen.value) return

            preloadJob =
                scope.launch {
                    try {
                        val preferences = context.dataStore.data.first()
                        val isEnabled = preferences[PreloadQueueLyricsEnabledKey] ?: true

                        if (!isEnabled) {
                            Timber.tag(TAG).d("Queue lyrics pre-load is disabled")
                            return@launch
                        }

                        // Check network connectivity
                        val isNetworkAvailable =
                            try {
                                networkConnectivity.isCurrentlyConnected()
                            } catch (e: Exception) {
                                true
                            }

                        if (!isNetworkAvailable) {
                            Timber.tag(TAG).w("Network unavailable, skipping lyrics pre-load")
                            return@launch
                        }

                        if (context.isLowDataModeActive(preferences[LowDataModeKey] ?: false)) {
                            Timber.tag(TAG).d("Low Data Mode active, skipping lyrics pre-load")
                            return@launch
                        }

                        val preloadCount = preferences[QueueLyricsPreloadCountKey] ?: DEFAULT_PRELOAD_COUNT

                        // Get next N songs after current index
                        val nextSongs = getNextSongs(queue, currentIndex, preloadCount)

                        if (nextSongs.isEmpty()) {
                            Timber.tag(TAG).d("No songs to pre-load")
                            return@launch
                        }

                        Timber.tag(TAG).d("Starting pre-load for %d songs", nextSongs.size)
                        preloadLyrics(nextSongs)

                        if (preferences[PreTranslateNextLyricsKey] == true && preferences.hasAiKey()) {
                            // Quem está pulando faixas não gasta a cota da IA com músicas que não vai ouvir.
                            delay(PRE_TRANSLATE_DELAY_MS)
                            preTranslate(nextSongs.first().id)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        reportException(e)
                    }
                }
        }

        /**
         * Get the next N songs from the queue after the current index.
         */
        private fun getNextSongs(
            queue: List<MediaMetadata>,
            currentIndex: Int,
            count: Int,
        ): List<MediaMetadata> {
            if (queue.isEmpty() || currentIndex < 0) {
                return emptyList()
            }

            val startIndex = currentIndex + 1
            val endIndex = minOf(startIndex + count, queue.size)

            if (startIndex >= queue.size) {
                return emptyList()
            }

            return queue.subList(startIndex, endIndex)
        }

        /**
         * Pre-load lyrics for the given songs.
         * Uses parallel fetching with limited concurrency.
         */
        private suspend fun preloadLyrics(songs: List<MediaMetadata>) {
            songs.forEach { song ->
                val existingLyrics = database.lyrics(song.id).first()
                if (existingLyrics != null && existingLyrics.lyrics != LyricsEntity.LYRICS_NOT_FOUND) {
                    Timber.tag(TAG).d("Lyrics already cached for: %s", song.title)
                    return@forEach
                }

                try {
                    val lyrics = fetchLyricsForSong(song)
                    if (!lyrics.isNullOrBlank() && lyrics != LyricsEntity.LYRICS_NOT_FOUND) {
                        database.query {
                            insertLyricsIfAbsent(
                                id = song.id,
                                lyrics = lyrics,
                            )
                        }
                        Timber.tag(TAG).d("Pre-loaded lyrics for: %s", song.title)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.tag(TAG).w(e, "Failed to pre-load lyrics for %s", song.title)
                }
            }
        }

        /** Deixa a letra traduzida pela IA salva, como se a pessoa já tivesse pedido a tradução. */
        private suspend fun preTranslate(songId: String) {
            val saved = database.getLyricsById(songId) ?: return
            if (saved.lyrics.isBlank() || saved.lyrics == LyricsEntity.LYRICS_NOT_FOUND) return
            if (saved.source == LyricsEntity.Source.AI_TRANSLATION.value) return
            try {
                val translated = translationUseCase.translateAiIfForeign(saved.lyrics, songId) ?: return
                // A pessoa pode ter trocado ou editado a letra enquanto a IA trabalhava.
                if (database.getLyricsById(songId)?.lyrics != saved.lyrics) return
                database.query { replaceLyrics(songId, translated, LyricsEntity.Source.AI_TRANSLATION.value) }
                translationUseCase.enableShowTranslation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to translate the next lyrics ahead")
            }
        }

        /**
         * Fetch lyrics for a single song using the LyricsHelper.
         * This is a simplified version that gets lyrics from enabled providers.
         */
        private suspend fun fetchLyricsForSong(song: MediaMetadata): String? =
            try {
                lyricsHelper.getLyrics(song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Error fetching lyrics for %s", song.title)
                null
            }

        /**
         * Cancel any ongoing preload operations.
         */
        fun cancel() {
            preloadJob?.cancel()
            preloadJob = null
        }

        /**
         * Clean up resources when no longer needed.
         */
        fun destroy() {
            cancel()
            scope.cancel()
        }

        companion object {
            private const val TAG = "LyricsPreloadManager"
            private const val DEFAULT_PRELOAD_COUNT = 3
            private const val PRE_TRANSLATE_DELAY_MS = 15_000L
        }
    }
