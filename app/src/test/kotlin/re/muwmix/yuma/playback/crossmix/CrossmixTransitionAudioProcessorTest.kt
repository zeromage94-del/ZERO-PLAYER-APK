package re.muwmix.yuma.playback.crossmix

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

@UnstableApi
class CrossmixTransitionAudioProcessorTest {
    private fun makeScript(
        role: CrossmixRole = CrossmixRole.Outgoing,
        style: CrossmixStyle = CrossmixStyle.BassSwap,
        anchorMs: Double = 0.0,
        mediaPerBeatMs: Double = 500.0,
        lengthBeats: Float = 16f,
        swapBeat: Float = 8f,
        calibrationMs: Double = 4_500.0,
    ) = CrossmixTransitionAudioProcessor.Script(
        role = role,
        style = style,
        variation = 0,
        lengthBeats = lengthBeats,
        anchorMs = anchorMs,
        mediaPerBeatMs = mediaPerBeatMs,
        musicalBeatMs = mediaPerBeatMs,
        endBeat = lengthBeats + 2f,
        calibrationMs = calibrationMs,
        calibrationNanos = 0L,
        yieldAmount = 0f,
        swapBeat = swapBeat,
    )

    private fun processSineRms(
        processor: CrossmixTransitionAudioProcessor,
        sampleRate: Int,
        freqHz: Double,
        startTimestampUs: Long,
        totalFrames: Int,
        skipWarmupFrames: Int,
    ): Double {
        val blockFrames = 256
        val input = ByteBuffer.allocateDirect(blockFrames * 4).order(ByteOrder.nativeOrder())
        var sumSq = 0.0
        var counted = 0
        var frameIdx = 0
        while (frameIdx < totalFrames) {
            val frames = minOf(blockFrames, totalFrames - frameIdx)
            input.clear()
            for (i in 0 until frames) {
                val sample = (sin(2.0 * PI * freqHz * (frameIdx + i) / sampleRate) * 0.4 * 32_767.0).toInt().toShort()
                input.putShort(sample)
                input.putShort(sample)
            }
            input.flip()
            val tsUs = startTimestampUs + (frameIdx.toLong() * 1_000_000L) / sampleRate
            processor.onInputTimestamp(tsUs)
            processor.queueInput(input)
            val out = processor.output.order(ByteOrder.nativeOrder())
            for (i in 0 until frames) {
                val l = out.short / 32_768.0
                val r = out.short / 32_768.0
                if (frameIdx + i >= skipWarmupFrames) {
                    sumSq += 0.5 * (l * l + r * r)
                    counted++
                }
            }
            frameIdx += frames
        }
        return if (counted > 0) sqrt(sumSq / counted) else 0.0
    }

    @Test
    fun `bass-swap filter attenuates low frequencies when bassCutWanted is true`() {
        val sampleRate = 48_000
        // Beat 9.0..9.6 (swapBeat = 8, mediaPerBeatMs = 500 -> t = 4500..4800 ms):
        // Outgoing BassSwap has bassCut = 1.0 (200 Hz 4th-order Butterworth HPF) and gain ~ 0.9.
        val startMs = 4_500L
        val totalFrames = 14_400 // 300 ms
        val warmupFrames = 4_800 // 100 ms (well past the 30 ms bassCutMix fade-in)

        val lowProc = CrossmixTransitionAudioProcessor().apply {
            configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
            flush()
            arm(makeScript(calibrationMs = startMs.toDouble()))
        }
        val lowRms = processSineRms(lowProc, sampleRate, freqHz = 50.0, startTimestampUs = startMs * 1_000L, totalFrames = totalFrames, skipWarmupFrames = warmupFrames)

        val midProc = CrossmixTransitionAudioProcessor().apply {
            configure(AudioFormat(sampleRate, 2, C.ENCODING_PCM_16BIT))
            flush()
            arm(makeScript(calibrationMs = startMs.toDouble()))
        }
        val midRms = processSineRms(midProc, sampleRate, freqHz = 1_000.0, startTimestampUs = startMs * 1_000L, totalFrames = totalFrames, skipWarmupFrames = warmupFrames)

        assertTrue("Expected 1000 Hz passband signal to remain audible, got $midRms", midRms > 0.15)
        val ratio = lowRms / midRms
        assertTrue(
            "Expected 50 Hz to be strongly attenuated by 4th-order 200 Hz Butterworth bass-swap filter, got ratio=$ratio (low=$lowRms, mid=$midRms)",
            ratio < 0.05,
        )
    }

    @Test
    fun `concurrent arm and queueInput never throw IllegalArgumentException or race on unallocated buffers`() {
        val processor = CrossmixTransitionAudioProcessor()
        processor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        val failure = AtomicReference<Throwable?>(null)
        val done = AtomicBoolean(false)
        val started = CountDownLatch(1)

        val audioThread = Thread {
            try {
                val input = ByteBuffer.allocateDirect(512 * 4).order(ByteOrder.nativeOrder())
                val rates = intArrayOf(44_100, 48_000)
                started.countDown()
                var iter = 0
                while (!done.get() && failure.get() == null) {
                    if (iter % 25 == 0) {
                        val sr = rates[(iter / 25) % rates.size]
                        processor.configure(AudioFormat(sr, 2, C.ENCODING_PCM_16BIT))
                        processor.flush()
                    }
                    input.clear()
                    for (i in 0 until 512) {
                        val sample = ((i % 32) * 512).toShort()
                        input.putShort(sample)
                        input.putShort(sample)
                    }
                    input.flip()
                    processor.onInputTimestamp(4_500_000L + iter * 10_000L)
                    processor.queueInput(input)
                    processor.output
                    iter++
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            }
        }

        audioThread.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))

        try {
            repeat(300) { i ->
                if (failure.get() != null) return@repeat
                processor.arm(makeScript(style = CrossmixStyle.EchoOut, calibrationMs = 4_500.0))
                if (i % 7 == 0) processor.clear()
                Thread.yield()
            }
        } catch (t: Throwable) {
            failure.compareAndSet(null, t)
        } finally {
            done.set(true)
            audioThread.join(5_000)
        }

        assertNull("Unexpected exception during concurrent arm() and queueInput(): ${failure.get()}", failure.get())
    }
}
