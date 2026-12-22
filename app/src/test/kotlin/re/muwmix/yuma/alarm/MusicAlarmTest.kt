package re.muwmix.yuma.alarm

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZonedDateTime

class MusicAlarmTest {
    // 2026-12-22 é uma terça-feira.
    private val now = ZonedDateTime.parse("2026-12-22T07:00:30-03:00[America/Sao_Paulo]")

    private fun next(
        hour: Int,
        minute: Int,
        vararg days: Int,
        from: ZonedDateTime = now,
    ) = MusicAlarm(id = "a", hour = hour, minute = minute, days = days.toSet()).nextTrigger(from).toLocalDateTime().toString()

    @Test
    fun `a single alarm rings today or tomorrow`() {
        assertEquals("2026-12-22T07:01", next(7, 1))
        assertEquals("2026-12-23T07:00", next(7, 0))
    }

    @Test
    fun `a repeating alarm jumps to the next chosen day`() {
        assertEquals("2026-12-25T06:30", next(6, 30, 5))
        assertEquals("2026-12-22T22:00", next(22, 0, 1, 2))
        // O único dia é hoje e a hora já passou: semana que vem.
        assertEquals("2026-12-29T07:00", next(7, 0, 2))
    }

    @Test
    fun `daylight saving keeps the wall clock time`() {
        val eve = ZonedDateTime.parse("2027-03-13T08:00:00-05:00[America/New_York]")
        assertEquals("2027-03-14T07:00", next(7, 0, from = eve))
    }
}
