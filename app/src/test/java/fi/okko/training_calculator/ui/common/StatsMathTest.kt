package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatsMathTest {

    @Test
    fun epley_matches_reference_values() {
        assertEquals(133.33, StatsMath.epley(100.0, 10), 0.01)
        assertEquals(100.0, StatsMath.epley(100.0, 1) - 100.0 / 30, 0.01) // 1 rep ≈ weight × 31/30
        assertEquals(60.0 * (1 + 5 / 30.0), StatsMath.epley(60.0, 5), 0.001)
    }

    @Test
    fun rolling_mean_uses_trailing_window() {
        val points = listOf(
            "2026-07-01" to 84.0,
            "2026-07-05" to 86.0,
            "2026-07-08" to 88.0 // window of 7 days: includes 07-05 but not 07-01
        )
        val rolled = StatsMath.rollingMean(points, windowDays = 7)
        assertEquals(3, rolled.size)
        assertEquals(84.0, rolled[0].second, 0.001)
        assertEquals(85.0, rolled[1].second, 0.001)
        assertEquals(87.0, rolled[2].second, 0.001)
    }

    @Test
    fun slope_of_flat_series_is_zero_and_trend_is_detected() {
        val now = DateKeysForTest.utc("2026-07-12")
        val flat = listOf("2026-07-01" to 84.0, "2026-07-06" to 84.0, "2026-07-11" to 84.0)
        assertEquals(0.0, StatsMath.slopePerWeek(flat, now, windowDays = 28)!!, 0.001)
        val rising = listOf("2026-07-01" to 84.0, "2026-07-08" to 85.0) // +1 kg in 7 days
        assertEquals(1.0, StatsMath.slopePerWeek(rising, now, windowDays = 28)!!, 0.01)
        assertNull(StatsMath.slopePerWeek(listOf("2026-07-01" to 84.0), now, windowDays = 28))
    }

    @Test
    fun streaks_count_consecutive_days() {
        val days = setOf(
            "2026-07-12", "2026-07-11", "2026-07-10", // current 3
            "2026-07-05", "2026-07-04", "2026-07-03", "2026-07-02" // older 4
        )
        val s = StatsMath.streaks(days, today = "2026-07-12")
        assertEquals(3, s.current)
        assertEquals(4, s.longest)
        // A streak that ended yesterday still counts as current.
        val s2 = StatsMath.streaks(setOf("2026-07-11", "2026-07-10"), today = "2026-07-12")
        assertEquals(2, s2.current)
        // Ended two days ago: no current streak.
        val s3 = StatsMath.streaks(setOf("2026-07-09", "2026-07-10"), today = "2026-07-12")
        assertEquals(0, s3.current)
    }

    @Test
    fun median_handles_even_and_odd_counts() {
        assertEquals(5L, StatsMath.median(listOf(9L, 5L, 1L)))
        assertEquals(6L, StatsMath.median(listOf(8L, 4L, 9L, 5L)))
        assertNull(StatsMath.median(emptyList()))
    }
}

/** Test-only date helper: UTC midnight millis for a yyyy-MM-dd key. */
private object DateKeysForTest {
    fun utc(key: String): Long = java.time.LocalDate.parse(key)
        .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
}
