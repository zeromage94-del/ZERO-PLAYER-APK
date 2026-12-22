package re.muwmix.yuma.playback.karaoke

/**
 * O modelo carregado, usado por todos os decks. Ele devolve sempre o mesmo vetor, então o resultado só é
 * lido dentro da trava; no crossfade, dois decks separam a voz ao mesmo tempo.
 */
internal class SharedVocalNet(val net: VocalNet) {
    private var isClosed = false

    @Synchronized
    fun <T> vocals(
        frames: FloatArray,
        use: (FloatArray) -> T,
    ): T? = if (isClosed) null else net.vocals(frames)?.let(use)

    @Synchronized
    fun close() {
        if (isClosed) return
        isClosed = true
        net.close()
    }
}
