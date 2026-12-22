package re.muwmix.yuma.lossless

import android.content.Context
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import re.muwmix.yuma.constants.QobuzPinnedTracksKey
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.qbdlx.QbdlxTrack
import re.muwmix.yuma.flaccore.qbdlx.QobuzPin
import re.muwmix.yuma.flaccore.qbdlx.QobuzPins
import re.muwmix.yuma.utils.dataStore
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** Escolhas manuais "esta música é esta faixa do Qobuz"; valem para tocar e para baixar. */
@Singleton
class QobuzPinStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : QobuzPins {
    override suspend fun trackFor(query: TrackQuery): QbdlxTrack? =
        decode(context.dataStore.data.first()[QobuzPinnedTracksKey]).firstOrNull { it.matches(query) }?.track

    /** [track] null volta para a escolha automática. */
    suspend fun pin(
        query: TrackQuery,
        track: QbdlxTrack?,
    ) {
        context.dataStore.edit { prefs ->
            prefs[QobuzPinnedTracksKey] = Format.encodeToString(updated(decode(prefs[QobuzPinnedTracksKey]), query, track))
        }
    }

    companion object {
        private const val MAX_PINS = 500
        private val Format = Json { ignoreUnknownKeys = true }

        internal fun updated(
            pins: List<QobuzPin>,
            query: TrackQuery,
            track: QbdlxTrack?,
        ): List<QobuzPin> =
            (listOfNotNull(track?.let { QobuzPin.of(query, it) }) + pins.filterNot { it.matches(query) }).take(MAX_PINS)

        private fun decode(raw: String?): List<QobuzPin> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching { Format.decodeFromString<List<QobuzPin>>(raw) }
                .onFailure { Timber.tag("QobuzPins").w(it, "Pins unreadable") }
                .getOrDefault(emptyList())
        }
    }
}
