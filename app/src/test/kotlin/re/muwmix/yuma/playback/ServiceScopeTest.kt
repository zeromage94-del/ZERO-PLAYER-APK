package re.muwmix.yuma.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.extensions.SilentHandler
import re.muwmix.yuma.extensions.collect

/**
 * One failed background job used to cancel the whole service scope without a crash: the queue stayed at the
 * clicked song, the widgets stopped at "nothing playing" and turning the karaoke on did nothing.
 */
class ServiceScopeTest {
    @Test
    fun `a failed background job does not stop the rest of the service`() {
        val scope = CoroutineScope(Dispatchers.Unconfined + MusicService.newScopeJob())
        val karaoke = MutableStateFlow(false)
        val seen = mutableListOf<Boolean>()
        karaoke.collect(scope) { seen += it }

        scope.launch(SilentHandler) { error("network") }
        scope.async { error("history") }

        assertTrue(scope.isActive)
        karaoke.value = true
        assertEquals(listOf(false, true), seen)
        var queueLoaded = false
        scope.launch { queueLoaded = true }
        assertTrue(queueLoaded)
        scope.cancel()
    }
}
