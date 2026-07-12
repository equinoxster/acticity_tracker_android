package fi.okko.training_calculator.data

import fi.okko.training_calculator.ui.common.StatsMath

/** One WEIGHT-tracked set, flattened for statistics (see WorkoutRepository.getSetRows). */
data class SetRow(
    val moveId: Long,
    val moveName: String,
    val movementGroup: String,
    val movementHeight: String,
    val laterality: String,
    val reps: Int,
    val weight: Double,
    val side: String,
    val performedAtMillis: Long,
    val workoutId: Long,
    val workoutStartedAtMillis: Long,
    val workoutDurationSeconds: Long
)

data class MovePRs(val maxWeight: Double, val bestE1rm: Double, val maxSessionVolume: Double)

data class PrEvent(val atMillis: Long, val moveName: String, val kind: String, val value: Double)

data class RestStats(val medianRestSeconds: Long?, val setsPerHour: Double?)

data class RepRanges(val strength: Int, val hypertrophy: Int, val endurance: Int)

/**
 * Pure aggregation over flattened set rows; every formula mirrors the
 * stats-expansion spec (and the webapp's statsCalc.ts).
 */
object StatsAggregator {

    private const val MAX_REST_GAP_MS = 900_000L // gaps ≥ 15 min are idle time, not rest

    private fun e1rmEligible(r: SetRow) = r.reps in 1..15 && r.weight > 0

    /** Best Epley e1RM per session for one move, ascending by session start. */
    fun e1rmTrend(rows: List<SetRow>, moveId: Long): List<Pair<Long, Double>> = rows
        .asSequence()
        .filter { it.moveId == moveId && e1rmEligible(it) }
        .groupBy { it.workoutStartedAtMillis }
        .map { (startedAt, sets) -> startedAt to sets.maxOf { StatsMath.epley(it.weight, it.reps) } }
        .sortedBy { it.first }

    fun movePRs(rows: List<SetRow>, moveId: Long): MovePRs? {
        val sets = rows.filter { it.moveId == moveId && it.weight > 0 }
        if (sets.isEmpty()) return null
        val bestE1rm = sets.filter(::e1rmEligible).maxOfOrNull { StatsMath.epley(it.weight, it.reps) } ?: 0.0
        val maxSessionVolume = sets.groupBy { it.workoutId }
            .maxOf { (_, s) -> s.sumOf { it.reps * it.weight } }
        return MovePRs(sets.maxOf { it.weight }, bestE1rm, maxSessionVolume)
    }

    /** The [limit] most recent dates where a per-move all-time max was newly set. */
    fun recentPRs(rows: List<SetRow>, limit: Int = 10): List<PrEvent> {
        val bestWeight = mutableMapOf<Long, Double>()
        val bestE1rm = mutableMapOf<Long, Double>()
        val events = mutableListOf<PrEvent>()
        rows.sortedBy { it.performedAtMillis }.forEach { r ->
            if (r.weight <= 0) return@forEach
            if (r.weight > (bestWeight[r.moveId] ?: 0.0)) {
                if (bestWeight.containsKey(r.moveId)) {
                    events += PrEvent(r.performedAtMillis, r.moveName, "weight", r.weight)
                }
                bestWeight[r.moveId] = r.weight
            }
            if (e1rmEligible(r)) {
                val e1 = StatsMath.epley(r.weight, r.reps)
                if (e1 > (bestE1rm[r.moveId] ?: 0.0)) {
                    if (bestE1rm.containsKey(r.moveId)) {
                        events += PrEvent(r.performedAtMillis, r.moveName, "e1RM", e1)
                    }
                    bestE1rm[r.moveId] = e1
                }
            }
        }
        return events.sortedByDescending { it.atMillis }.take(limit)
    }

    /** (isoWeekKey, tonnage) ascending. */
    fun weeklyTonnage(rows: List<SetRow>): List<Pair<String, Double>> = rows
        .groupBy { StatsMath.isoWeekKey(it.workoutStartedAtMillis) }
        .map { (week, sets) -> week to sets.sumOf { it.reps * it.weight } }
        .sortedBy { it.first }

    fun tonnageByGroup(rows: List<SetRow>): Map<String, Double> =
        rows.groupBy { it.movementGroup }.mapValues { (_, s) -> s.sumOf { it.reps * it.weight } }

    fun tonnageByHeight(rows: List<SetRow>): Map<String, Double> =
        rows.groupBy { it.movementHeight }.mapValues { (_, s) -> s.sumOf { it.reps * it.weight } }

    /** pushTonnage / pullTonnage; null when either side has none. */
    fun pushPullRatio(rows: List<SetRow>): Double? {
        val byGroup = tonnageByGroup(rows)
        val push = byGroup["PUSH"] ?: return null
        val pull = byGroup["PULL"] ?: return null
        if (pull <= 0) return null
        return push / pull
    }

    fun repRanges(rows: List<SetRow>): RepRanges = RepRanges(
        strength = rows.count { it.reps in 1..5 },
        hypertrophy = rows.count { it.reps in 6..12 },
        endurance = rows.count { it.reps >= 13 }
    )

    fun restStats(rows: List<SetRow>): RestStats {
        val gaps = rows.groupBy { it.workoutId }.values.flatMap { sets ->
            sets.map { it.performedAtMillis }.sorted().zipWithNext { a, b -> b - a }
                .filter { it in 1 until MAX_REST_GAP_MS }
        }
        val workouts = rows.groupBy { it.workoutId }
        val totalHours = workouts.values.sumOf { it.first().workoutDurationSeconds } / 3600.0
        return RestStats(
            medianRestSeconds = StatsMath.median(gaps)?.let { it / 1000 },
            setsPerHour = if (totalHours > 0) rows.size / totalHours else null
        )
    }

    /**
     * Per-session signed asymmetry for one unilateral move:
     * (bestLeft − bestRight) / max(bestLeft, bestRight), ascending by session.
     */
    fun asymmetryTrend(rows: List<SetRow>, moveId: Long): List<Pair<Long, Double>> = rows
        .asSequence()
        .filter { it.moveId == moveId && it.weight > 0 && (it.side == "LEFT" || it.side == "RIGHT") }
        .groupBy { it.workoutStartedAtMillis }
        .mapNotNull { (startedAt, sets) ->
            val left = sets.filter { it.side == "LEFT" }.maxOfOrNull { it.weight } ?: return@mapNotNull null
            val right = sets.filter { it.side == "RIGHT" }.maxOfOrNull { it.weight } ?: return@mapNotNull null
            startedAt to (left - right) / maxOf(left, right)
        }
        .sortedBy { it.first }
}
