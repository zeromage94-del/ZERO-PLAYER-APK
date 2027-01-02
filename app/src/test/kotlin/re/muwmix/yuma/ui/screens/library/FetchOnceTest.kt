/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.library

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FetchOnceTest {
    @Test
    fun `item sem foto no YouTube e buscado uma vez, mesmo com o banco avisando de novo`() =
        runTest {
            val calls = mutableListOf<String>()
            val fetchOnce = FetchOnce()

            repeat(5) {
                fetchOnce.each(listOf("UC1", "UC2"), id = { it }) { item ->
                    calls += item
                    Result.success(Unit)
                }
            }

            assertEquals(listOf("UC1", "UC2"), calls)
        }

    @Test
    fun `quem falhou e buscado de novo no aviso seguinte`() =
        runTest {
            var calls = 0
            val fetchOnce = FetchOnce()

            repeat(4) {
                fetchOnce.each(listOf("UC1"), id = { it }) {
                    calls++
                    if (calls < 2) Result.failure<Unit>(IllegalStateException("sem rede")) else Result.success(Unit)
                }
            }

            assertEquals(2, calls)
        }

    @Test
    fun `item novo na lista e buscado`() =
        runTest {
            val calls = mutableListOf<String>()
            val fetchOnce = FetchOnce()
            val fetch: suspend (String) -> Result<*> = { item -> Result.success(calls.add(item)) }

            fetchOnce.each(listOf("UC1"), id = { it }, fetch = fetch)
            fetchOnce.each(listOf("UC1", "UC2"), id = { it }, fetch = fetch)

            assertEquals(listOf("UC1", "UC2"), calls)
        }
}
