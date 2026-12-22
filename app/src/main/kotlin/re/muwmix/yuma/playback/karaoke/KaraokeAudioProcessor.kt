package re.muwmix.yuma.playback.karaoke

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Tira a voz da música. Desligado, copia o som sem mudar um bit; com o Hi-Res liberado nem chega a rodar,
 * porque a cadeia de 16 bits fica fora do caminho (ver PureSound.hiResAllowed).
 *
 * A separação corre em outra thread e segura cerca de 2 s de música. A posição do player conta o que já saiu
 * do alto-falante, então letra e barra continuam certas.
 */
@UnstableApi
internal class KaraokeAudioProcessor(
    /** O modelo em uso, ou null com o karaokê desligado ou o modelo ainda não pronto. */
    private val model: () -> SharedVocalNet?,
) : BaseAudioProcessor() {
    private var separator: StemSeparator? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT &&
            inputAudioFormat.channelCount == 2 &&
            inputAudioFormat.sampleRate <= MAX_SAMPLE_RATE
        ) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val wanted = model()
        val current = separator
        if (current != null && current.model !== wanted) {
            // Desligado ou outro modelo: primeiro sai o que estava retido; a entrada fica para a próxima chamada.
            val output = replaceOutputBuffer((current.latencyFrames() * FRAME_BYTES).toInt()).order(ByteOrder.nativeOrder())
            current.drainDry(output)
            output.flip()
            release()
            return
        }
        if (wanted == null) {
            if (inputBuffer.hasRemaining()) replaceOutputBuffer(inputBuffer.remaining()).put(inputBuffer).flip()
            return
        }
        val active = current ?: StemSeparator(wanted).also { separator = it }
        if (inputBuffer.hasRemaining()) active.push(inputBuffer.order(ByteOrder.nativeOrder()))
        val ready = active.readyFrames().coerceAtMost(MAX_OUTPUT_FRAMES)
        if (ready == 0) return
        val output = replaceOutputBuffer(ready * FRAME_BYTES).order(ByteOrder.nativeOrder())
        active.pull(output)
        output.flip()
    }

    override fun onQueueEndOfStream() {
        separator?.finish()
    }

    override fun isEnded(): Boolean = super.isEnded() && (separator?.latencyFrames() ?: 0L) == 0L

    override fun onFlush() {
        separator?.reset()
    }

    override fun onReset() = release()

    private fun release() {
        separator?.close()
        separator = null
    }

    private companion object {
        const val FRAME_BYTES = 4
        const val MAX_OUTPUT_FRAMES = 8_192

        /** Os modelos foram treinados em 44,1 kHz; acima de 48 kHz a voz cai fora das faixas que eles conhecem. */
        const val MAX_SAMPLE_RATE = 48_000
    }
}
