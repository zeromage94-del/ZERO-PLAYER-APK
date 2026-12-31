package re.muwmix.yuma.playback

import re.muwmix.yuma.playback.audio.SincResampler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/**
 * Prova que a conversão de taxa não acelera nem suja o som: um seno de 1 kHz continua com
 * 1 kHz, a duração é exata e o ruído fica abaixo de -100 dB.
 */
class SincResamplerPurityTest {
    private fun check(inRate: Int, outRate: Int) {
        val frames = inRate / 2
        val freq = 1000.0
        val input = arrayOf(FloatArray(frames) { (0.5 * sin(2 * PI * freq * it / inRate)).toFloat() })
        val resampler = SincResampler.create(inRate, outRate, 1)!!
        val output = arrayOf(FloatArray(resampler.maxOutputFrames(frames)))
        val written = resampler.process(input, frames, output)

        // duração: mesma razão das taxas (sem aceleração)
        assertEquals(frames.toDouble() * outRate / inRate, written.toDouble(), 2.0)

        // ajuste por mínimos quadrados de a*sin + b*cos + c na frequência original
        val start = 5000
        val n = outRate / 4
        var sss = 0.0; var scc = 0.0; var ssc = 0.0; var sy = 0.0; var cy = 0.0
        for (i in 0 until n) {
            val t = (start + i).toDouble() / outRate
            val s = sin(2 * PI * freq * t); val c = cos(2 * PI * freq * t); val y = output[0][start + i].toDouble()
            sss += s * s; scc += c * c; ssc += s * c; sy += s * y; cy += c * y
        }
        val det = sss * scc - ssc * ssc
        val a = (sy * scc - cy * ssc) / det
        val b = (cy * sss - sy * ssc) / det
        var signal = 0.0; var noise = 0.0
        for (i in 0 until n) {
            val t = (start + i).toDouble() / outRate
            val fit = a * sin(2 * PI * freq * t) + b * cos(2 * PI * freq * t)
            val err = output[0][start + i] - fit
            signal += fit * fit; noise += err * err
        }
        assertEquals(0.5, hypot(a, b), 0.001)
        val snrDb = 10 * log10(signal / noise)
        assertTrue("SNR $snrDb dB", snrDb > 100.0)
    }

    @Test fun `44100 para 48000`() = check(44100, 48000)

    @Test fun `48000 para 44100`() = check(48000, 44100)

    @Test fun `96000 para 48000`() = check(96000, 48000)

    @Test fun `96000 para 44100`() = check(96000, 44100)
}
