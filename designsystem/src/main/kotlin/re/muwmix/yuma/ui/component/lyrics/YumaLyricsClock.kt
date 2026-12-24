/*
 * YumaPlayer (2026) | Original work by MuwMix
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.component.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
fun rememberYumaLyricsPositionMs(
    currentPositionProvider: () -> Long,
    isPlaying: Boolean,
    isWordSynced: Boolean,
    playbackSpeed: Float = 1f,
    syncOffsetMs: Int = 0,
    sessionKey: Any? = Unit,
    animationsDisabled: Boolean = false,
    timingTokens: TimingTokens = TimingTokens(),
): State<Long> {
    val leadMs = if (isWordSynced) timingTokens.richsyncOffsetMs else timingTokens.lineOffsetMs
    val latestPositionProvider = rememberUpdatedState(currentPositionProvider)
    val latestSpeed = rememberUpdatedState(playbackSpeed)

    val positionState = remember(sessionKey) {
        mutableLongStateOf(
            (currentPositionProvider().coerceAtLeast(0L) + syncOffsetMs + leadMs).coerceAtLeast(0L),
        )
    }

    LaunchedEffect(
        sessionKey,
        isPlaying,
        isWordSynced,
        playbackSpeed,
        syncOffsetMs,
        animationsDisabled,
        leadMs,
        timingTokens.driftSnapThresholdMs,
        timingTokens.driftCorrectionFactor,
    ) {
        var anchorRawMs = latestPositionProvider.value().coerceAtLeast(0L)
        var anchorFrameNanos = 0L
        var lastRawMs = anchorRawMs
        var lastEffectiveMs = (anchorRawMs + syncOffsetMs + leadMs).coerceAtLeast(0L)
        var lastEmitNanos = 0L
        // Em telas 120 Hz: karaokê palavra-a-palavra a ~60 fps (16 ms) e letra linha-a-linha a 25 Hz (40 ms).
        // As transições de escala/scroll continuam em 120 Hz no loop dedicado do YumaKaraokeView.
        val minEmitIntervalNanos = if (isWordSynced) 16_000_000L else 40_000_000L
        positionState.longValue = lastEffectiveMs

        while (isActive) {
            if (!isPlaying || animationsDisabled) {
                val rawMs = latestPositionProvider.value().coerceAtLeast(0L)
                anchorRawMs = rawMs
                anchorFrameNanos = 0L
                lastRawMs = rawMs
                lastEmitNanos = 0L
                val nextEffective = (rawMs + syncOffsetMs + leadMs).coerceAtLeast(0L)
                if (positionState.longValue != nextEffective) {
                    positionState.longValue = nextEffective
                }
                lastEffectiveMs = nextEffective
                delay(80L)
                continue
            }

            if (!isWordSynced) {
                delay(40L)
            }
            val frameNanos = withFrameNanos { it }
            if (isWordSynced && lastEmitNanos != 0L && (frameNanos - lastEmitNanos) < minEmitIntervalNanos) {
                continue
            }
            val rawMs = latestPositionProvider.value().coerceAtLeast(0L)
            if (anchorFrameNanos == 0L) {
                anchorFrameNanos = frameNanos
                anchorRawMs = rawMs
                lastRawMs = rawMs
            }

            val elapsedMs = ((frameNanos - anchorFrameNanos) / 1_000_000f) * latestSpeed.value
            val projectedRawMs = anchorRawMs + elapsedMs.roundToLong()
            val driftMs = rawMs - projectedRawMs

            // Re-ancora imediatamente em seek, buffering parado (rawMs não avançou), ou desvio > 60 ms
            // para a letra nunca correr adiantada nem atrasada em relação ao áudio real.
            val stalledDuringBuffer = rawMs == lastRawMs && elapsedMs > 80f && driftMs < -60L
            val snapThresholdMs = timingTokens.driftSnapThresholdMs.coerceAtMost(80L)
            val smoothedRawMs =
                if (stalledDuringBuffer || abs(driftMs) > snapThresholdMs) {
                    anchorRawMs = rawMs
                    anchorFrameNanos = frameNanos
                    lastEffectiveMs = (rawMs + syncOffsetMs + leadMs).coerceAtLeast(0L)
                    rawMs
                } else {
                    val corrected = projectedRawMs + (driftMs * timingTokens.driftCorrectionFactor).roundToLong()
                    // Só mantém monotonicidade em micro-ruídos (< 40 ms); desvios reais para trás corrigem já.
                    if (driftMs >= -40L) {
                        corrected.coerceAtLeast(lastEffectiveMs - syncOffsetMs - leadMs)
                    } else {
                        anchorRawMs = rawMs
                        anchorFrameNanos = frameNanos
                        rawMs
                    }
                }
            lastRawMs = rawMs

            val nextEffective = (smoothedRawMs + syncOffsetMs + leadMs).coerceAtLeast(0L)
            lastEffectiveMs = nextEffective
            lastEmitNanos = frameNanos
            if (positionState.longValue != nextEffective) {
                positionState.longValue = nextEffective
            }
        }
    }

    return positionState
}
