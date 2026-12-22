package re.muwmix.yuma.lossless

import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.flaccore.model.TrackQuery
import re.muwmix.yuma.flaccore.qbdlx.QbdlxTrack

class QobuzPinStoreTest {
    private val go = TrackQuery(artist = "Grimes", title = "Go", durationMs = 240_000)
    private val genesis = TrackQuery(artist = "Grimes", title = "Genesis", durationMs = 255_000)

    @Test
    fun `choosing again replaces the pin and automatic removes only that song`() {
        val first = QobuzPinStore.updated(emptyList(), go, QbdlxTrack(id = 1))
        val both = QobuzPinStore.updated(first, genesis, QbdlxTrack(id = 2))
        val changed = QobuzPinStore.updated(both, go, QbdlxTrack(id = 3))
        assertEquals(listOf(3L, 2L), changed.map { it.track.id })
        assertEquals(listOf(2L), QobuzPinStore.updated(changed, go, null).map { it.track.id })
    }
}
