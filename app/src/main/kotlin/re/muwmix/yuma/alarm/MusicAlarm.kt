package re.muwmix.yuma.alarm

import kotlinx.serialization.Serializable
import java.time.ZonedDateTime

/** Um despertador que toca uma playlist. */
@Serializable
data class MusicAlarm(
    val id: String,
    val hour: Int,
    val minute: Int,
    /** 1 (segunda) a 7 (domingo). Vazio: toca uma vez e se desliga. */
    val days: Set<Int> = emptySet(),
    /** ID de uma playlist da biblioteca, [SOURCE_LIKED] ou [SOURCE_DOWNLOADED]. */
    val sourceId: String = SOURCE_LIKED,
    /** Nome da playlist, para mostrar sem consultar o banco. Vazio nas duas fontes fixas. */
    val sourceName: String = "",
    val shuffle: Boolean = true,
    val enabled: Boolean = true,
) {
    fun nextTrigger(now: ZonedDateTime): ZonedDateTime {
        // withHour/withMinute seguem o relógio da parede: nas mudanças de horário de verão a hora escolhida é mantida.
        val today = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        return (0L..7L)
            .map { today.plusDays(it) }
            .first { it.isAfter(now) && (days.isEmpty() || it.dayOfWeek.value in days) }
    }

    companion object {
        const val SOURCE_LIKED = "liked"
        const val SOURCE_DOWNLOADED = "downloaded"
    }
}
