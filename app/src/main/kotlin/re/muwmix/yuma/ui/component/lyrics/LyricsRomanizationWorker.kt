/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import re.muwmix.yuma.lyrics.model.LyricsEntry
import re.muwmix.yuma.lyrics.language.LyricsRomanizationPreferences
import re.muwmix.yuma.lyrics.language.Romanizer.providedRomanizedTextForEntry
import re.muwmix.yuma.lyrics.language.Romanizer.providedRomanizedWordsForEntry
import re.muwmix.yuma.lyrics.language.Romanizer
import re.muwmix.yuma.lyrics.language.Romanizer.romanizeLyricsLine
import re.muwmix.yuma.lyrics.language.Romanizer.romanizeLyricsWordWithLineContext
import re.muwmix.yuma.lyrics.language.Romanizer.shouldRomanizeLyricsLine
import re.muwmix.yuma.utils.reportException

private val NoDictionaryDownloads = MutableStateFlow(0)

@Composable
internal fun LyricsRomanizationEffect(
    lyricsEntries: List<LyricsEntry>,
    isTtmlFormat: Boolean,
    romanizationPreferences: LyricsRomanizationPreferences,
    isReadyToParse: Boolean,
    onRomanizationMap: (Map<Int, List<String?>>) -> Unit = {},
) {
    val latestOnRomanizationMap = rememberUpdatedState(onRomanizationMap)
    var appliedRomanizationKey by remember(lyricsEntries, isTtmlFormat) {
        mutableStateOf<Any?>(null)
    }

    // O dicionário de japonês é baixado na primeira letra que precisa dele; quando chega, a letra é refeita.
    val dictionaryDownloads by (Romanizer.japaneseDictionary?.downloads ?: NoDictionaryDownloads).collectAsStateWithLifecycle()

    LaunchedEffect(lyricsEntries, isTtmlFormat, romanizationPreferences, isReadyToParse, dictionaryDownloads) {
        if (!isReadyToParse) return@LaunchedEffect
        if (!romanizationPreferences.isEnabled) return@LaunchedEffect
        if (lyricsEntries.isEmpty()) return@LaunchedEffect
        val romanizationKey = listOf(lyricsEntries, isTtmlFormat, romanizationPreferences, dictionaryDownloads)
        if (romanizationKey == appliedRomanizationKey) return@LaunchedEffect

        val enriched =
            withContext(Dispatchers.Default) {
                val boundedEntries =
                    if (lyricsEntries.size > MAX_SYNCED_LYRICS_LINES) lyricsEntries.take(MAX_SYNCED_LYRICS_LINES) else lyricsEntries
                val toRomanize =
                    boundedEntries.mapIndexedNotNull { index, entry ->
                        val hasProviderRomanization =
                            providedRomanizedTextForEntry(entry, romanizationPreferences) != null
                        if (hasProviderRomanization || shouldRomanizeLyricsLine(entry.text, romanizationPreferences)) {
                            index to entry
                        } else {
                            null
                        }
                    }
                if (toRomanize.isEmpty()) return@withContext null

                val jobs =
                    toRomanize.map { (index, entry) ->
                        async {
                            val romanized: List<String?> =
                                try {
                                    if (isTtmlFormat && entry.words != null) {
                                        val mainWords = entry.words.filter { !it.isBackground }.let {
                                            if (it.size > MAX_SYLLABLES_PER_LINE) it.take(MAX_SYLLABLES_PER_LINE) else it
                                        }
                                        val mainWordCount = mainWords.size
                                        providedRomanizedWordsForEntry(entry, mainWordCount, romanizationPreferences)
                                            ?: mainWords.map { word ->
                                                romanizeLyricsWordWithLineContext(word.text, entry.text, romanizationPreferences)
                                            }
                                    } else {
                                        listOf(
                                            providedRomanizedTextForEntry(entry, romanizationPreferences)
                                                ?: romanizeLyricsLine(entry.text, romanizationPreferences),
                                        )
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    reportException(e)
                                    if (isTtmlFormat && entry.words != null) {
                                        val count = entry.words.count { !it.isBackground }.coerceAtMost(MAX_SYLLABLES_PER_LINE)
                                        List(count) { null }
                                    } else {
                                        listOf(null)
                                    }
                                }
                            index to romanized
                        }
                    }
                val tempMap = mutableMapOf<Int, List<String?>>()
                jobs.awaitAll().forEach { (index, romanized) ->
                    tempMap[index] = romanized
                }
                tempMap
            } ?: return@LaunchedEffect

        appliedRomanizationKey = romanizationKey
        latestOnRomanizationMap.value(enriched)
    }
}
