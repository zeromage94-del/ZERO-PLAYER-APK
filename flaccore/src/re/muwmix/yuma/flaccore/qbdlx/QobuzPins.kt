package re.muwmix.yuma.flaccore.qbdlx

import kotlinx.serialization.Serializable
import re.muwmix.yuma.flaccore.model.TrackQuery
import kotlin.math.abs

/** Faixa do Qobuz escolhida à mão para uma música, no lugar da que o app encontraria sozinho. */
@Serializable
data class QobuzPin(
    val artist: String,
    val title: String,
    /** 0 quando a duração da música não era conhecida. */
    val durationSec: Int = 0,
    val track: QbdlxTrack,
) {
    /**
     * A mesma música chega com IDs diferentes (YouTube, Spotify) e nem sempre com duração, então a
     * comparação é pelo conteúdo. A duração separa a versão do álbum da versão ao vivo de mesmo título.
     */
    fun matches(query: TrackQuery): Boolean {
        if (key(title) != key(query.title) || key(artist) != key(query.artist)) return false
        val wantedSec = query.durationMs?.div(1000)?.toInt() ?: 0
        return durationSec <= 0 || wantedSec <= 0 || abs(durationSec - wantedSec) <= DURATION_TOLERANCE_SEC
    }

    companion object {
        private const val DURATION_TOLERANCE_SEC = 3

        fun of(
            query: TrackQuery,
            track: QbdlxTrack,
        ) = QobuzPin(
            artist = query.artist,
            title = query.title,
            durationSec = query.durationMs?.div(1000)?.toInt() ?: 0,
            track = track,
        )

        private fun key(text: String) = text.trim().lowercase()
    }
}

fun interface QobuzPins {
    suspend fun trackFor(query: TrackQuery): QbdlxTrack?
}
