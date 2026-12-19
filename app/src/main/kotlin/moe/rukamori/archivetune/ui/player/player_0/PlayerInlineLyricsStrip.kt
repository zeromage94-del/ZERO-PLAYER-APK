/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.ui.player.player_0

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToLong
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AppLanguageKey
import moe.rukamori.archivetune.constants.SYSTEM_DEFAULT
import moe.rukamori.archivetune.constants.ShowLyricsTranslationKey
import moe.rukamori.archivetune.lyrics.language.Romanizer.providedTranslationTextForEntry
import moe.rukamori.archivetune.lyrics.model.LyricsEntry
import moe.rukamori.archivetune.ui.ParsedLyricsState
import moe.rukamori.archivetune.ui.component.lyrics.LocalParsedLyrics
import moe.rukamori.archivetune.ui.component.lyrics.MAX_SYLLABLES_PER_LINE
import moe.rukamori.archivetune.ui.component.lyrics.YumaKaraokeSingleLine
import moe.rukamori.archivetune.ui.component.lyrics.YumaLyricsAlignment
import moe.rukamori.archivetune.ui.component.lyrics.YumaLyricsLine
import moe.rukamori.archivetune.ui.component.lyrics.YumaLyricsStyle
import moe.rukamori.archivetune.ui.component.lyrics.YumaLyricsTokens
import moe.rukamori.archivetune.ui.component.lyrics.YumaLyricsWord
import moe.rukamori.archivetune.ui.component.lyrics.insertInstrumentalBreaks
import moe.rukamori.archivetune.ui.theme.LocalArchiveTuneFontFamily
import moe.rukamori.archivetune.ui.theme.yumaClickable
import moe.rukamori.archivetune.utils.rememberPreference

private val InlineLyricsSlotHeight = 30.dp

@Composable
internal fun PlayerInlineLyricsStrip(
    trackId: String,
    playbackProgress: StateFlow<Long>,
    isPlaying: Boolean,
    lyricsSyncOffset: Int,
    visible: Boolean,
    enabled: Boolean = true,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val parsedLyricsFlow = LocalParsedLyrics.current
    val fallbackLyricsFlow = remember { MutableStateFlow(ParsedLyricsState()) }
    val parsedLyrics by (parsedLyricsFlow ?: fallbackLyricsFlow).collectAsStateWithLifecycle()

    val hasValidLyrics =
        trackId.isNotEmpty() &&
            parsedLyrics.trackId.isNotEmpty() &&
            parsedLyrics.trackId == trackId &&
            !parsedLyrics.isParsing &&
            parsedLyrics.entries.isNotEmpty()

    val context = LocalContext.current
    val (showLyricsTranslation) = rememberPreference(ShowLyricsTranslationKey, defaultValue = true)
    val (appLanguage) = rememberPreference(AppLanguageKey, defaultValue = SYSTEM_DEFAULT)
    val targetLanguageTag = remember(context, appLanguage) {
        appLanguage
            .takeIf { it != SYSTEM_DEFAULT && it.isNotBlank() }
            ?: context.resources.configuration.locales
                .takeUnless { it.isEmpty }
                ?.get(0)
                ?.toLanguageTag()
    }

    val yumaLines = remember(hasValidLyrics, parsedLyrics, targetLanguageTag) {
        if (!hasValidLyrics) {
            emptyList()
        } else {
            parsedLyrics.entries.toInlineYumaLines(
                isSynced = parsedLyrics.isSynced,
                targetLanguageTag = targetLanguageTag,
            )
        }
    }

    val progressMs by playbackProgress.collectAsStateWithLifecycle()
    var smoothProgressMs by remember(trackId) { mutableLongStateOf(progressMs) }
    var animFrameNanos by remember(trackId) { mutableLongStateOf(0L) }

    LaunchedEffect(progressMs, isPlaying, hasValidLyrics) {
        smoothProgressMs = progressMs
        if (!isPlaying || !hasValidLyrics) return@LaunchedEffect
        val anchorMs = progressMs
        val anchorNanos = System.nanoTime()
        // Interpola só até 1 s; depois espera o próximo progressMs (que reinicia este efeito)
        // em vez de continuar pedindo quadros sem mudar nada.
        var elapsedMs = 0L
        while (elapsedMs <= 1000L) {
            withFrameNanos { frameNanos ->
                animFrameNanos = frameNanos
                elapsedMs = (frameNanos - anchorNanos) / 1_000_000L
                if (elapsedMs in 0..1000L) {
                    smoothProgressMs = anchorMs + elapsedMs
                }
            }
        }
    }

    val isWordSyncedInline = remember(yumaLines) { yumaLines.any { it.words.isNotEmpty() } }
    val inlineLeadMs =
        if (isWordSyncedInline) {
            YumaLyricsTokens.Default.timing.richsyncOffsetMs
        } else {
            YumaLyricsTokens.Default.timing.lineOffsetMs
        }
    val adjustedProgressMs = (smoothProgressMs + lyricsSyncOffset + inlineLeadMs).coerceAtLeast(0L)
    val activeIndex: Int = remember(hasValidLyrics, yumaLines, parsedLyrics.isSynced, adjustedProgressMs) {
        if (!hasValidLyrics || yumaLines.isEmpty()) {
            -1
        } else if (parsedLyrics.isSynced) {
            findActiveYumaLineIndex(yumaLines, adjustedProgressMs)
        } else {
            yumaLines.indexOfFirst { !it.isInstrumental && it.text.isNotBlank() }
        }
    }
    val activeLine: YumaLyricsLine? = yumaLines.getOrNull(activeIndex)
    val nextLineStartMs: Long? =
        if (activeIndex >= 0) yumaLines.getOrNull(activeIndex + 1)?.timeMs else null

    val isLineVisible = hasValidLyrics && activeLine != null
    val contentAlpha by animateFloatAsState(
        targetValue = if (isLineVisible) 1f else 0f,
        animationSpec = tween(durationMillis = if (isLineVisible) 220 else 180),
        label = "InlineLyricsVisibility",
    )

    var lastLine by remember(trackId) { mutableStateOf<YumaLyricsLine?>(null) }
    LaunchedEffect(activeLine) {
        if (activeLine != null) {
            lastLine = activeLine
        }
    }
    val displayLine = activeLine ?: lastLine

    val fontFamily = LocalArchiveTuneFontFamily.current
    val inlineLyricsStyle = remember(fontFamily, showLyricsTranslation) {
        YumaLyricsStyle(
            textScale = 15f / YumaLyricsTokens.Default.visual.baseFontSizeSp,
            alignment = YumaLyricsAlignment.Start,
            blurEnabled = false,
            showTranslation = showLyricsTranslation,
            showRomanization = false,
            textColor = Color.White,
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = InlineLyricsSlotHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (displayLine != null && contentAlpha > 0.001f) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = contentAlpha }
                    .yumaClickable(enabled = enabled && isLineVisible, onClick = onOpenLyrics)
                    .clip(RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(
                    targetState = displayLine,
                    contentKey = { "${it.timeMs}:${it.isInstrumental}:${it.text}:${it.translationText}" },
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(220)) + slideInVertically(animationSpec = tween(220)) { it / 3 })
                            .togetherWith(
                                fadeOut(animationSpec = tween(180)) + slideOutVertically(animationSpec = tween(180)) { -it / 3 }
                            )
                    },
                    label = "InlineLyricsLine",
                    modifier = Modifier.weight(1f, fill = false),
                ) { yumaLine ->
                    val nextStartSec = if (parsedLyrics.isSynced) {
                        (nextLineStartMs ?: yumaLine.endTimeMs) / 1000.0
                    } else {
                        60.0
                    }
                    YumaKaraokeSingleLine(
                        line = yumaLine,
                        nextLineStartSec = nextStartSec,
                        positionMsProvider = {
                            if (parsedLyrics.isSynced) adjustedProgressMs else 1000L
                        },
                        style = inlineLyricsStyle,
                        animFrameProvider = { animFrameNanos },
                        maxLines = 2,
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                Icon(
                    painter = painterResource(id = R.drawable.ic_arrow_right),
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun List<LyricsEntry>.toInlineYumaLines(
    isSynced: Boolean,
    targetLanguageTag: String? = null,
): List<YumaLyricsLine> {
    if (isEmpty()) return emptyList()
    if (!isSynced) {
        val firstEntry = firstOrNull { !it.isInstrumental && it.text.isNotBlank() } ?: return emptyList()
        return listOf(
            YumaLyricsLine(
                timeMs = 0L,
                endTimeMs = 60_000L,
                text = firstEntry.text.trim(),
                translationText = providedTranslationTextForEntry(firstEntry, targetLanguageTag),
            )
        )
    }

    val mapped = ArrayList<YumaLyricsLine>(size)
    for (index in indices) {
        val entry = this[index]
        if (entry.time < 0L) continue
        val isInst = entry.isInstrumental || (entry.text.isBlank() && entry.words.isNullOrEmpty())
        val mappedWords = if (isInst) {
            emptyList()
        } else {
            entry.words
                ?.filter { !it.isBackground }
                ?.take(MAX_SYLLABLES_PER_LINE)
                ?.map { word ->
                    YumaLyricsWord(
                        text = if (word.text.length > 100) word.text.take(100) else word.text,
                        startMs = (word.startTime * 1000.0).roundToLong().coerceAtLeast(0L),
                        endMs = (word.endTime * 1000.0).roundToLong().coerceAtLeast(0L),
                        isBackground = false,
                    )
                }
                .orEmpty()
        }
        val nextTimeMs = getOrNull(index + 1)?.time
        val endTimeMs = when {
            mappedWords.isNotEmpty() -> mappedWords.last().endMs.coerceAtLeast(entry.time + 1L)
            entry.durationMs > 0L -> entry.time + entry.durationMs
            nextTimeMs != null && nextTimeMs > entry.time -> (nextTimeMs - 1L).coerceAtLeast(entry.time + 1L)
            else -> entry.time + 4000L
        }
        mapped.add(
            YumaLyricsLine(
                timeMs = entry.time,
                endTimeMs = endTimeMs,
                text = if (isInst) "" else entry.text.trim(),
                words = mappedWords,
                isInstrumental = isInst,
                translationText = if (isInst) null else providedTranslationTextForEntry(entry, targetLanguageTag),
            )
        )
    }

    if (mapped.isEmpty()) return emptyList()
    val withBreaks = insertInstrumentalBreaks(mapped)
    val first = withBreaks.first()
    return if (!first.isInstrumental && first.timeMs > 0L) {
        buildList(withBreaks.size + 1) {
            add(
                YumaLyricsLine(
                    timeMs = 0L,
                    endTimeMs = first.timeMs,
                    text = "",
                    isInstrumental = true,
                )
            )
            addAll(withBreaks)
        }
    } else {
        withBreaks
    }
}

private fun findActiveYumaLineIndex(
    lines: List<YumaLyricsLine>,
    positionMs: Long,
): Int {
    if (lines.isEmpty()) return -1
    var low = 0
    var high = lines.lastIndex
    var result = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timeMs <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}
