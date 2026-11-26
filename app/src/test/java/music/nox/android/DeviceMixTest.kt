package music.nox.android

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceMixTest {
    @Test fun weeklyOrderSurvivesQueueReorderAndFavorsUnheard() {
        val monday = LocalDate.parse("2026-11-23")
        val history = mapOf("a" to ListeningTotal(1000, monday))
        val ids = listOf("a", "b", "c", "b")
        val mix = deviceMix(ids, history, monday, 0)
        assertEquals(mix, deviceMix(ids.reversed(), history, monday.plusDays(6), 0))
        assertEquals(3, mix.size)
        assertEquals("a", mix.last())
    }

    @Test fun rediscoveryUsesSixtyDayBoundary() {
        val now = LocalDate.parse("2026-11-27")
        val history = mapOf("old" to ListeningTotal(5000, now.minusDays(60)),
            "new" to ListeningTotal(8000, now.minusDays(59)))
        assertEquals(listOf("old"), deviceMix(listOf("new", "old", "never"), history, now, 2))
    }
}
