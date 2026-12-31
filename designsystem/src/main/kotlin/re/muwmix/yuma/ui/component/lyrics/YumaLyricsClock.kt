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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
    val lifecycleOwner = LocalLifecycleOwner.current

    val positionState = remember(sessionKey) {
        mutableLongStateOf(
            (currentPositionProvider().coerceAtLeast(0L) + syncOffsetMs + leadMs).coerceAtLeast(0L),
        )
    }

    LaunchedEffect(
        lifecycleOwner,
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
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!isPlaying) {
                snapshotFlow { latestPositionProvider.value().coerceAtLeast(0L) }.collect { rawMs ->
                    val nextEffective = (rawMs + syncOffsetMs + leadMs).coerceAtLeast(0L)
                    if (positionState.longValue != nextEffective) {
                        positionState.longValue = nextEffective
                    }
                }
                return@repeatOnLifecycle
            }

            if (animationsDisabled) {
                while (isActive) {
                    val rawMs = latestPositionProvider.value().coerceAtLeast(0L)
                    val nextEffective = (rawMs + syncOffsetMs + leadMs).coerceAtLeast(0L)
                    if (positionState.longValue != nextEffective) {
                        positionState.longValue = nextEffective
                    }
                    delay(250L)
                }
                return@repeatOnLifecycle
            }

            var anchorRawMs = latestPositionProvider.value().coerceAtLeast(0L)
            var anchorFrameNanos = 0L
            var lastRawMs = anchorRawMs
            var lastEffectiveMs = (anchorRawMs + syncOffsetMs + leadMs).coerceAtLeast(0L)
            // Em telas 120 Hz: delay antes do withFrameNanos evita pedir TODOS os vsyncs de 120 Hz ao Choreographer.
            // ~40 fps (24 ms) para karaokê palavra-a-palavra e 25 fps (40 ms) para letra linha-a-linha.
            val frameDelayMs = if (isWordSynced) 24L else 40L
            positionState.longValue = lastEffectiveMs

            while (isActive) {
                delay(frameDelayMs)
                val frameNanos = withFrameNanos { it }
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
                if (positionState.longValue != nextEffective) {
                    positionState.longValue = nextEffective
                }
            }
        }
    }

    return positionState
}
