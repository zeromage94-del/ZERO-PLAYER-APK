package re.muwmix.yuma.playback.karaoke

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.playback.PlaybackConstants
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class KaraokeAudioProcessorTest {
    /** Responde que uma fração [share] de tudo é voz; o som que sobra é previsível. */
    private class FakeNet(
        private val share: Float,
    ) : VocalNet {
        override val nFft = 4096
        override val hop = 1024
        override val bins = 2048
        override val core = 8
        override val context = 2

        override fun vocals(frames: FloatArray) = FloatArray(frames.size) { frames[it] * share }
    }

    private val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
    private val song = ShortArray(44_100 * 3 * 2) { i ->
        (12_000 * sin(2 * PI * (if (i % 2 == 0) 440 else 660) * (i / 2) / 44_100)).toInt().toShort()
    }

    private fun processor(model: () -> SharedVocalNet?) = KaraokeAudioProcessor(model).apply {
        configure(format)
        flush()
    }

    private fun buffer(samples: ShortArray): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder()).apply {
            samples.forEach(::putShort)
            flip()
        }

    private fun KaraokeAudioProcessor.take(into: MutableList<Short>) {
        val output = output.order(ByteOrder.nativeOrder())
        while (output.hasRemaining()) into += output.short
    }

    /** Como o DefaultAudioSink: insiste no mesmo buffer até ele ser consumido. */
    private fun KaraokeAudioProcessor.feed(
        samples: ShortArray,
        into: MutableList<Short>,
    ) {
        for (start in samples.indices step 4_096) {
            val input = buffer(samples.copyOfRange(start, minOf(start + 4_096, samples.size)))
            val deadline = System.nanoTime() + 20_000_000_000L
            while (input.hasRemaining()) {
                check(System.nanoTime() < deadline) { "input never consumed" }
                queueInput(input)
                take(into)
                if (input.hasRemaining()) Thread.sleep(1)
            }
        }
    }

    private fun KaraokeAudioProcessor.finish(into: MutableList<Short>) {
        queueEndOfStream()
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!isEnded) {
            check(System.nanoTime() < deadline) { "tail never came out" }
            queueInput(ByteBuffer.allocateDirect(0))
            take(into)
            Thread.sleep(1)
        }
    }

    @Test
    fun `turned off it does not change a single sample`() {
        val out = mutableListOf<Short>()
        processor { null }.apply { feed(song, out) }.finish(out)
        assertArrayEquals(song, out.toShortArray())
    }

    @Test
    fun `without vocals found the whole song comes out, end included`() {
        val net = SharedVocalNet(FakeNet(0f))
        val out = mutableListOf<Short>()
        processor { net }.apply { feed(song, out) }.finish(out)
        assertEquals(song.size, out.size)
        assertArrayEquals(song, out.toShortArray())
    }

    @Test
    fun `what the model calls voice is taken out in step with the music`() {
        val net = SharedVocalNet(FakeNet(0.5f))
        val out = mutableListOf<Short>()
        processor { net }.apply { feed(song, out) }.finish(out)
        assertEquals(song.size, out.size)
        // As bordas têm meia janela de borda; no miolo sobra exatamente a metade.
        val middle = 20_000 until song.size - 20_000
        val worst = middle.maxOf { abs(out[it] - song[it] / 2) }
        assertTrue("worst difference $worst", worst < 40)
    }

    @Test
    fun `turning it off mid-song loses and repeats nothing`() {
        var net: SharedVocalNet? = SharedVocalNet(FakeNet(0f))
        val out = mutableListOf<Short>()
        val processor = processor { net }
        val half = song.size / 2
        processor.feed(song.copyOfRange(0, half), out)
        net = null
        processor.feed(song.copyOfRange(half, song.size), out)
        processor.finish(out)
        assertArrayEquals(song, out.toShortArray())
    }

    @Test
    fun `a model that crashes leaves the song playing as it is`() {
        val net = SharedVocalNet(
            object : VocalNet by FakeNet(0f) {
                override fun vocals(frames: FloatArray): FloatArray = throw OutOfMemoryError("test")
            },
        )
        val out = mutableListOf<Short>()
        processor { net }.apply { feed(song, out) }.finish(out)
        assertArrayEquals(song, out.toShortArray())
    }

    @Test
    fun `a seek throws away what was held`() {
        val net = SharedVocalNet(FakeNet(0f))
        val processor = processor { net }
        processor.feed(song.copyOfRange(0, 20_000), mutableListOf())
        processor.flush()
        val out = mutableListOf<Short>()
        processor.feed(song, out)
        processor.finish(out)
        assertArrayEquals(song, out.toShortArray())
    }

    @Test
    fun `while playing it keeps a second in hand for a block that runs late`() {
        val net = SharedVocalNet(FakeNet(0f))
        val target = StemSeparator(net).run { targetLatencyFrames.also { close() } }
        val out = mutableListOf<Short>()
        val processor = processor { net }
        processor.feed(song, out)
        val held = (song.size - out.size) / 2
        assertTrue("held $held of $target frames", held >= target)
        processor.finish(out)
        assertArrayEquals(song, out.toShortArray())
    }

    @Test
    fun `the player downloads again long before the karaoke runs out of music`() {
        // O Spleeter é o que segura mais som. Com 2,5 s de reserva mínima a música travava de vez.
        val spleeterSizes = object : VocalNet by FakeNet(0f) {
            override val core = 96
            override val context = 16
        }
        val heldMs = StemSeparator(SharedVocalNet(spleeterSizes)).run { targetLatencyFrames.also { close() } } * 1_000 / 44_100
        assertTrue("held $heldMs ms", PlaybackConstants.PRIMARY_MIN_BUFFER_MS > 2 * heldMs)
        assertTrue("held $heldMs ms", PlaybackConstants.CROSSFADE_MIN_BUFFER_MS > 2 * heldMs)
    }

    @Test
    fun `hi-res rates and mono stay out of it`() {
        val processor = KaraokeAudioProcessor { null }
        processor.configure(AudioProcessor.AudioFormat(96_000, 2, C.ENCODING_PCM_16BIT))
        assertFalse(processor.isActive)
        processor.configure(AudioProcessor.AudioFormat(44_100, 1, C.ENCODING_PCM_16BIT))
        assertFalse(processor.isActive)
    }
}
