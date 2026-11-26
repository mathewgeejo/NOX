package music.nox.android

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.random.Random

internal data class ListeningTotal(val millis: Long, val lastHeard: LocalDate)

internal fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

internal fun deviceMix(ids: List<String>, totals: Map<String, ListeningTotal>, day: LocalDate, kind: Int): List<String> {
    val available = ids.distinct()
    return when (kind) {
        0 -> available.sorted().shuffled(Random(weekStart(day).toEpochDay()))
            .sortedBy { totals[it]?.millis ?: 0L }.take(30)
        1 -> available.filter { totals[it]?.lastHeard?.isBefore(day.minusDays(29)) == false }
            .sortedByDescending { totals[it]?.millis }.take(30)
        else -> available.filter { totals[it]?.lastHeard?.isAfter(day.minusDays(60)) == false }
            .sortedByDescending { totals[it]?.millis }.take(30)
    }
}
