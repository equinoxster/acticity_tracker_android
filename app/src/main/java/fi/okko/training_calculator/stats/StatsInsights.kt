package fi.okko.training_calculator.stats

import fi.okko.training_calculator.data.HiitWorkoutSummary
import fi.okko.training_calculator.data.RunSummary
import fi.okko.training_calculator.data.SetRow
import fi.okko.training_calculator.ui.common.StatsMath
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONArray

data class HabitInsights(
    val currentStreak: Int,
    val longestStreak: Int,
    /** 26 columns (oldest week first), 7 rows Mon..Sun; value = activities that day. */
    val heatmap: List<List<Int>>,
    val weekdayCounts: List<Int>, // Mon..Sun
    val topStartHours: List<Pair<Int, Int>> // (hour, count) top 3
)

data class RunInsights(
    val paceTrend: List<Pair<Long, Double>>, // (startedAt, sec/km) distance>0 runs, selected activity
    val fastestKmSeconds: Int?,
    val longestRunKm: Double?,
    val negativeSplitSharePct: Int?,
    val yearKm: Double,
    val allTimeKm: Double,
    val treadmillSharePct: Int?,
    val paceZoneMinutes: List<Pair<String, Long>> // zone label -> minutes
)

data class ActivityWeek(val week: String, val strengthMin: Long, val hiitMin: Long, val runMin: Long)

data class YearNumbers(
    val year: Int,
    val strengthSessions: Int,
    val hiitSessions: Int,
    val runSessions: Int,
    val totalHours: Double,
    val tonnage: Double,
    val runKm: Double,
    val prCount: Int
)

/** Pure builders for the cross-domain statistics (spec: stats-expansion). */
object StatsInsights {

    fun dayKey(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

    fun activeDays(
        workoutStarts: List<Long>,
        hiit: List<HiitWorkoutSummary>,
        runs: List<RunSummary>
    ): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        (workoutStarts + hiit.map { it.startedAtMillis } + runs.map { it.startedAtMillis })
            .forEach { counts.merge(dayKey(it), 1, Int::plus) }
        return counts
    }

    fun habits(
        workoutStarts: List<Long>,
        hiit: List<HiitWorkoutSummary>,
        runs: List<RunSummary>,
        nowMillis: Long
    ): HabitInsights {
        val dayCounts = activeDays(workoutStarts, hiit, runs)
        val streaks = StatsMath.streaks(dayCounts.keys, dayKey(nowMillis))

        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMillis
        cal.set(Calendar.HOUR_OF_DAY, 12)
        // Walk back to this week's Monday, then 25 more weeks.
        while (cal.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) cal.add(Calendar.DAY_OF_MONTH, -1)
        cal.add(Calendar.WEEK_OF_YEAR, -25)
        val heatmap = (0 until 26).map {
            val week = (0 until 7).map {
                val count = dayCounts[dayKey(cal.timeInMillis)] ?: 0
                cal.add(Calendar.DAY_OF_MONTH, 1)
                count
            }
            week
        }

        val weekday = IntArray(7)
        val hours = IntArray(24)
        val startCal = Calendar.getInstance()
        (workoutStarts + hiit.map { it.startedAtMillis } + runs.map { it.startedAtMillis }).forEach { t ->
            startCal.timeInMillis = t
            val dow = (startCal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Mon=0..Sun=6
            weekday[dow]++
            hours[startCal.get(Calendar.HOUR_OF_DAY)]++
        }
        val topHours = hours.withIndex()
            .filter { it.value > 0 }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.index to it.value }
        return HabitInsights(streaks.current, streaks.longest, heatmap, weekday.toList(), topHours)
    }

    fun parseSplits(json: String): List<Int> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { arr.getJSONObject(it).getInt("seconds") }
    } catch (_: Exception) {
        emptyList()
    }

    fun runInsights(runs: List<RunSummary>, activity: String?, nowMillis: Long): RunInsights {
        val finished = runs.filter { it.endedAtMillis != null }
        val forTrend = finished
            .filter { it.distanceM > 0 && (activity == null || it.activityType == activity) }
            .sortedBy { it.startedAtMillis }
        val paceTrend = forTrend.mapNotNull { r ->
            r.avgPaceSPerKm?.let { r.startedAtMillis to it }
        }
        val allSplits = finished.flatMap { parseSplits(it.splitsJson) }.filter { it > 60 }
        val withSplits = finished.map { parseSplits(it.splitsJson) }.filter { it.size >= 2 }
        val negativeShare = if (withSplits.isEmpty()) null else {
            val negative = withSplits.count { splits ->
                val half = splits.size / 2
                val first = splits.take(half).sum()
                val second = splits.takeLast(half).sum()
                second < first
            }
            negative * 100 / withSplits.size
        }
        val yearStart = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.MONTH, Calendar.JANUARY); set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val zones = listOf(
            "< 5:00" to { p: Double -> p < 300 },
            "5:00–6:00" to { p: Double -> p >= 300 && p < 360 },
            "6:00–7:00" to { p: Double -> p >= 360 && p < 420 },
            "> 7:00" to { p: Double -> p >= 420 }
        ).map { (label, match) ->
            // Each split is one km, so its seconds ARE its pace; minutes accumulate per zone.
            label to allSplits.filter { match(it.toDouble()) }.sumOf { it.toLong() } / 60
        }
        val treadmill = finished.count { it.activityType == "treadmill" }
        return RunInsights(
            paceTrend = paceTrend,
            fastestKmSeconds = allSplits.minOrNull(),
            longestRunKm = finished.maxOfOrNull { it.distanceM }?.let { it / 1000.0 }?.takeIf { it > 0 },
            negativeSplitSharePct = negativeShare,
            yearKm = finished.filter { it.startedAtMillis >= yearStart }.sumOf { it.distanceM } / 1000.0,
            allTimeKm = finished.sumOf { it.distanceM } / 1000.0,
            treadmillSharePct = if (finished.isEmpty()) null else treadmill * 100 / finished.size,
            paceZoneMinutes = zones
        )
    }

    fun weeklyActivityMinutes(
        strengthStartsWithDuration: List<Pair<Long, Long>>, // (startedAt, durationS)
        hiit: List<HiitWorkoutSummary>,
        runs: List<RunSummary>
    ): List<ActivityWeek> {
        val byWeek = sortedMapOf<String, LongArray>()
        fun add(startedAt: Long, seconds: Long, slot: Int) {
            val arr = byWeek.getOrPut(StatsMath.isoWeekKey(startedAt)) { LongArray(3) }
            arr[slot] += seconds
        }
        strengthStartsWithDuration.forEach { (t, d) -> add(t, d, 0) }
        hiit.forEach { add(it.startedAtMillis, it.durationSeconds, 1) }
        runs.filter { it.endedAtMillis != null }.forEach { add(it.startedAtMillis, it.durationS, 2) }
        return byWeek.map { (week, arr) -> ActivityWeek(week, arr[0] / 60, arr[1] / 60, arr[2] / 60) }
    }

    fun yearNumbers(
        setRows: List<SetRow>,
        strengthStartsWithDuration: List<Pair<Long, Long>>,
        hiit: List<HiitWorkoutSummary>,
        runs: List<RunSummary>,
        prCountThisYear: Int,
        nowMillis: Long
    ): YearNumbers {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val year = cal.get(Calendar.YEAR)
        val yearStart = Calendar.getInstance().apply {
            clear(); set(year, Calendar.JANUARY, 1)
        }.timeInMillis
        val strength = strengthStartsWithDuration.filter { it.first >= yearStart }
        val hiitYear = hiit.filter { it.startedAtMillis >= yearStart }
        val runsYear = runs.filter { it.endedAtMillis != null && it.startedAtMillis >= yearStart }
        val totalSeconds = strength.sumOf { it.second } +
            hiitYear.sumOf { it.durationSeconds } + runsYear.sumOf { it.durationS }
        return YearNumbers(
            year = year,
            strengthSessions = strength.size,
            hiitSessions = hiitYear.size,
            runSessions = runsYear.size,
            totalHours = totalSeconds / 3600.0,
            tonnage = setRows.filter { it.workoutStartedAtMillis >= yearStart }.sumOf { it.reps * it.weight },
            runKm = runsYear.sumOf { it.distanceM } / 1000.0,
            prCount = prCountThisYear
        )
    }
}
