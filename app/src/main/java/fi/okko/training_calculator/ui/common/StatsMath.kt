package fi.okko.training_calculator.ui.common

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure statistics math shared by the Stats and Body screens. Date-keyed series
 * use yyyy-MM-dd keys (the app's DateKeys convention); formulas mirror the
 * webapp's statsCalc.ts exactly (see the stats-expansion spec).
 */
object StatsMath {

    data class Streaks(val current: Int, val longest: Int)

    /** Epley estimated 1RM. Callers filter to 1..15 reps, weight > 0. */
    fun epley(weight: Double, reps: Int): Double = weight * (1 + reps / 30.0)

    /** Trailing mean over [windowDays] for a date-keyed series (input sorted ascending). */
    fun rollingMean(points: List<Pair<String, Double>>, windowDays: Int): List<Pair<String, Double>> {
        val millis = points.map { utcMillis(it.first) to it.second }
        val window = windowDays * DAY_MS
        return points.mapIndexed { index, (key, _) ->
            val end = millis[index].first
            val inWindow = millis.filter { (t, _) -> t in (end - window + 1)..end }
            key to inWindow.sumOf { it.second } / inWindow.size
        }
    }

    /**
     * Least-squares slope over entries within the trailing [windowDays], in units
     * per week. Null when fewer than two entries fall inside the window.
     */
    fun slopePerWeek(points: List<Pair<String, Double>>, nowMillis: Long, windowDays: Int): Double? {
        val cutoff = nowMillis - windowDays * DAY_MS
        val recent = points
            .map { utcMillis(it.first).toDouble() to it.second }
            .filter { it.first >= cutoff }
        if (recent.size < 2) return null
        val n = recent.size
        val meanX = recent.sumOf { it.first } / n
        val meanY = recent.sumOf { it.second } / n
        val denom = recent.sumOf { (x, _) -> (x - meanX) * (x - meanX) }
        if (denom == 0.0) return null
        val slopePerMs = recent.sumOf { (x, y) -> (x - meanX) * (y - meanY) } / denom
        return slopePerMs * WEEK_MS
    }

    /** Consecutive-day streaks; a streak ending yesterday still counts as current. */
    fun streaks(activeDays: Set<String>, today: String): Streaks {
        if (activeDays.isEmpty()) return Streaks(0, 0)
        val sorted = activeDays.sorted().map { utcMillis(it) }
        var longest = 1
        var run = 1
        for (i in 1 until sorted.size) {
            run = if (sorted[i] - sorted[i - 1] == DAY_MS) run + 1 else 1
            if (run > longest) longest = run
        }
        val todayMs = utcMillis(today)
        val anchor = when {
            activeDays.contains(today) -> todayMs
            sorted.last() == todayMs - DAY_MS -> sorted.last()
            else -> return Streaks(0, longest)
        }
        var current = 1
        var cursor = anchor - DAY_MS
        val lookup = sorted.toHashSet()
        while (lookup.contains(cursor)) {
            current++
            cursor -= DAY_MS
        }
        return Streaks(current, longest)
    }

    fun median(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /** ISO-8601 week key like "2026-W28" for local-time bucketing. */
    fun isoWeekKey(millis: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        cal.firstDayOfWeek = Calendar.MONDAY
        cal.minimalDaysInFirstWeek = 4
        val week = cal.get(Calendar.WEEK_OF_YEAR)
        // The ISO week-numbering year can differ from the calendar year at edges.
        val year = if (week == 1 && cal.get(Calendar.MONTH) == Calendar.DECEMBER) {
            cal.get(Calendar.YEAR) + 1
        } else if (week >= 52 && cal.get(Calendar.MONTH) == Calendar.JANUARY) {
            cal.get(Calendar.YEAR) - 1
        } else {
            cal.get(Calendar.YEAR)
        }
        return String.format(Locale.US, "%04d-W%02d", year, week)
    }

    private fun utcMillis(dateKey: String): Long {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.parse(dateKey)?.time ?: 0L
    }

    private const val DAY_MS = 86_400_000L
    private const val WEEK_MS = 7.0 * 86_400_000.0
}
