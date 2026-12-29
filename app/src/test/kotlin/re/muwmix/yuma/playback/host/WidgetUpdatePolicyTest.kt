package re.muwmix.yuma.playback.host

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetUpdatePolicyTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun aBurstOfChangesBecomesOneUpdate() =
        runTest {
            var pushes = 0
            val queue = WidgetUpdateQueue(this, debounceMs = 250) { pushes++ }

            repeat(20) { queue.request() }
            advanceTimeBy(249)
            runCurrent()
            assertEquals(0, pushes)
            advanceUntilIdle()
            assertEquals(1, pushes)

            queue.request()
            advanceUntilIdle()
            assertEquals(2, pushes)
        }

    @Test
    fun aRunningUpdateFinishesBeforeTheNextAndNothingIsLost() =
        runTest {
            val log = mutableListOf<String>()
            var state = "first"
            val release = CompletableDeferred<Unit>()
            val queue =
                WidgetUpdateQueue(this, debounceMs = 10) {
                    val pushed = state
                    log += "start $pushed"
                    if (pushed == "first") release.await()
                    log += "end $pushed"
                }

            queue.request()
            advanceTimeBy(20)
            state = "second"
            queue.request()
            queue.request()
            launch { queue.exclusive { log += "progress" } }
            advanceTimeBy(100)
            runCurrent()
            assertEquals(listOf("start first"), log)

            release.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf("start first", "end first"), log.take(2))
            assertEquals(setOf("progress", "start second", "end second"), log.drop(2).toSet())
            assertEquals(log.indexOf("start second") + 1, log.indexOf("end second"))
            assertEquals(5, log.size)
        }

    @Test
    fun requestImmediateBypassesDebounceWithoutInterruptingRunningPush() =
        runTest {
            var pushes = 0
            val queue = WidgetUpdateQueue(this, debounceMs = 250) { pushes++ }

            queue.request()
            advanceTimeBy(10)
            runCurrent()
            assertEquals(0, pushes)

            queue.requestImmediate()
            runCurrent()
            assertEquals(1, pushes)
            advanceUntilIdle()
            assertEquals(1, pushes)
        }

    @Test
    fun progressIsOnlySentWhenSomeoneCanSeeItMove() {
        assertTrue(shouldPushWidgetProgress(installed = true, interactive = true, shown = 0.10f, current = 0.15f))
        assertTrue(shouldPushWidgetProgress(installed = true, interactive = true, shown = 0.10f, current = 0.106f))
        assertFalse(shouldPushWidgetProgress(installed = false, interactive = true, shown = 0.10f, current = 0.15f))
        assertFalse(shouldPushWidgetProgress(installed = true, interactive = false, shown = 0.10f, current = 0.15f))
        assertFalse(shouldPushWidgetProgress(installed = true, interactive = true, shown = 0.10f, current = 0.102f))
        assertTrue(WIDGET_PROGRESS_INTERVAL_MS in 2_000L..5_000L)
        assertTrue(WIDGET_UPDATE_DEBOUNCE_MS <= 100L)
    }

    @Test
    fun coversAreReducedForThePalette() {
        for ((width, height) in listOf(1 to 1, 96 to 96, 128 to 128, 129 to 10, 512 to 512, 3000 to 1200, 0 to 0)) {
            val sample = paletteSampleSize(width, height)
            assertTrue("$width x $height", maxOf(width, height) / sample <= 96)
        }
        assertEquals(1, paletteSampleSize(96, 96))
        assertEquals(8, paletteSampleSize(512, 512))
    }

    @Test
    fun aCoverIsPreparedOnceWhileItsFileExists() =
        runTest {
            val loads = mutableListOf<String>()
            val cache =
                WidgetCoverCache(maxEntries = 2) { uri ->
                    loads += uri
                    delay(1)
                    if (uri == "missing") null else WidgetCover(temp.root.resolve(uri).apply { writeText("x") }, dominantColor = 1)
                }

            assertNull(cache.peek("a"))
            val first = cache.get("a")
            assertEquals(first, cache.peek("a"))
            assertEquals(first, cache.get("a"))
            assertEquals(listOf("a"), loads)

            // Android may clear the cache folder.
            first!!.file.delete()
            cache.get("a")
            assertEquals(listOf("a", "a"), loads)

            assertNull(cache.get("missing"))
            assertNull(cache.get("missing"))
            assertEquals(2, loads.count { it == "missing" })

            cache.get("b")
            cache.get("a")
            cache.get("c")
            cache.get("a")
            assertEquals(2, loads.count { it == "a" })
            cache.get("b")
            assertEquals(2, loads.count { it == "b" })
        }
}
