package re.muwmix.yuma.ui.screens.history

import org.junit.Assert.assertEquals
import org.junit.Test
import re.muwmix.yuma.db.entities.Event
import re.muwmix.yuma.db.entities.EventWithSong
import re.muwmix.yuma.db.entities.Song
import re.muwmix.yuma.db.entities.SongEntity
import java.time.LocalDate

class GroupHistoryByDateTest {
    // Quinta-feira.
    private val today = LocalDate.of(2026, 12, 31)

    private fun event(
        songId: String,
        date: LocalDate,
    ) = EventWithSong(
        event = Event(songId = songId, timestamp = date.atTime(12, 0), playTime = 1_000L),
        song = Song(song = SongEntity(id = songId, title = songId), artists = emptyList()),
    )

    @Test
    fun groupsFromTheMostRecentToTheOldest() {
        val grouped =
            groupHistoryByDate(
                listOf(
                    event("old", LocalDate.of(2026, 10, 9)),
                    event("lastWeek", LocalDate.of(2026, 12, 22)),
                    event("thisWeek", LocalDate.of(2026, 12, 28)),
                    event("yesterday", LocalDate.of(2026, 12, 30)),
                    event("today", today),
                ),
                today,
            )

        assertEquals(
            listOf(
                DateAgo.Today,
                DateAgo.Yesterday,
                DateAgo.ThisWeek,
                DateAgo.LastWeek,
                DateAgo.Other(LocalDate.of(2026, 10, 1)),
            ),
            grouped.keys.toList(),
        )
    }

    @Test
    fun midnightMovesTodayToYesterday() {
        val events = listOf(event("a", today))
        assertEquals(setOf(DateAgo.Today), groupHistoryByDate(events, today).keys)
        assertEquals(setOf(DateAgo.Yesterday), groupHistoryByDate(events, today.plusDays(1)).keys)
    }

    @Test
    fun aSongAppearsOncePerGroup() {
        val grouped = groupHistoryByDate(listOf(event("a", today), event("a", today), event("b", today)), today)
        assertEquals(listOf("a", "b"), grouped.getValue(DateAgo.Today).map { it.song.id })
    }
}
