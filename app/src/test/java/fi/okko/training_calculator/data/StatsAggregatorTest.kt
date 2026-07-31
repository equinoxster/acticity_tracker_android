package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatsAggregatorTest {

    private fun row(
        moveId: Long = 1,
        name: String = "Squat",
        group: String = "LEGS",
        height: String = "LOWER",
        reps: Int = 5,
        weight: Double = 100.0,
        side: String = "BOTH",
        performedAt: Long = 1_000,
        workoutId: Long = 1,
        startedAt: Long = 1_000,
        durationS: Long = 3600
    ) = SetRow(moveId, name, group, height, "BILATERAL", reps, weight, side, performedAt, workoutId, startedAt, durationS)

    @Test
    fun e1rm_trend_takes_best_set_per_session() {
        val rows = listOf(
            row(reps = 10, weight = 100.0, workoutId = 1, startedAt = 1000),
            row(reps = 5, weight = 120.0, workoutId = 1, startedAt = 1000), // 140.0 — best
            row(reps = 3, weight = 130.0, workoutId = 2, startedAt = 2000)
        )
        val trend = StatsAggregator.e1rmTrend(rows, 1)
        assertEquals(2, trend.size)
        assertEquals(140.0, trend[0].second, 0.01)
        assertEquals(143.0, trend[1].second, 0.01)
    }

    @Test
    fun move_prs_cover_weight_e1rm_and_session_volume() {
        val rows = listOf(
            row(reps = 5, weight = 120.0, workoutId = 1),  // vol 600
            row(reps = 10, weight = 100.0, workoutId = 1), // vol 1000 -> session 1600
            row(reps = 1, weight = 140.0, workoutId = 2)   // max weight
        )
        val prs = StatsAggregator.movePRs(rows, 1)!!
        assertEquals(140.0, prs.maxWeight, 0.001)
        assertEquals(140.0 * 31 / 30, prs.bestE1rm, 0.01)
        assertEquals(1600.0, prs.maxSessionVolume, 0.001)
        assertNull(StatsAggregator.movePRs(rows, 99))
    }

    @Test
    fun recent_prs_skip_the_first_ever_set_and_order_newest_first() {
        val rows = listOf(
            row(reps = 5, weight = 100.0, performedAt = 1000), // baseline, no event
            row(reps = 5, weight = 110.0, performedAt = 2000), // weight + e1RM PR
            row(reps = 5, weight = 105.0, performedAt = 3000)  // no PR
        )
        val events = StatsAggregator.recentPRs(rows)
        assertEquals(2, events.size)
        assertEquals(2000, events[0].atMillis)
        assertEquals(setOf("weight", "e1RM"), events.map { it.kind }.toSet())
    }

    @Test
    fun tonnage_and_ratio_and_ranges() {
        val rows = listOf(
            row(moveId = 1, group = "PUSH", reps = 10, weight = 50.0), // 500
            row(moveId = 2, group = "PULL", reps = 5, weight = 50.0),  // 250
            row(moveId = 3, group = "LEGS", reps = 15, weight = 20.0)  // 300
        )
        assertEquals(2.0, StatsAggregator.pushPullRatio(rows)!!, 0.001)
        assertEquals(500.0, StatsAggregator.tonnageByGroup(rows)["PUSH"]!!, 0.001)
        val ranges = StatsAggregator.repRanges(rows)
        assertEquals(1, ranges.strength)
        assertEquals(1, ranges.hypertrophy)
        assertEquals(1, ranges.endurance)
        assertEquals(1, StatsAggregator.weeklyTonnage(rows).size)
        assertEquals(1050.0, StatsAggregator.weeklyTonnage(rows)[0].second, 0.001)
    }

    @Test
    fun rest_stats_ignore_long_gaps() {
        val rows = listOf(
            row(performedAt = 0, workoutId = 1, durationS = 3600),
            row(performedAt = 60_000, workoutId = 1, durationS = 3600),      // 60 s gap
            row(performedAt = 180_000, workoutId = 1, durationS = 3600),     // 120 s gap
            row(performedAt = 10_000_000, workoutId = 1, durationS = 3600)   // ≥15 min: ignored
        )
        val stats = StatsAggregator.restStats(rows)
        assertEquals(90L, stats.medianRestSeconds)
        assertEquals(4.0, stats.setsPerHour!!, 0.001)
    }

    @Test
    fun asymmetry_trend_is_signed_left_minus_right() {
        val rows = listOf(
            row(side = "LEFT", weight = 40.0, workoutId = 1, startedAt = 1000),
            row(side = "RIGHT", weight = 50.0, workoutId = 1, startedAt = 1000),
            row(side = "BOTH", weight = 60.0, workoutId = 1, startedAt = 1000) // ignored
        )
        val trend = StatsAggregator.asymmetryTrend(rows, 1)
        assertEquals(1, trend.size)
        assertEquals(-0.2, trend[0].second, 0.001)
    }
}
