package fi.okko.training_calculator.body

import fi.okko.training_calculator.data.BloodPressureEntry
import fi.okko.training_calculator.data.BodyGirthEntry
import fi.okko.training_calculator.data.BodyWeightEntry
import fi.okko.training_calculator.data.BodyGirthRepository
import fi.okko.training_calculator.ui.common.HeightUnits
import fi.okko.training_calculator.ui.common.StatsMath
import fi.okko.training_calculator.ui.common.WeightUnits

data class BpWeek(
    val week: String,
    val amSystolic: Int?, val amDiastolic: Int?, val amPulse: Int?,
    val pmSystolic: Int?, val pmDiastolic: Int?, val pmPulse: Int?,
    val readings: Int
)

/** Pure body-analytics builders (spec: stats-expansion). */
object BodyInsights {

    /** Trailing 7-day rolling mean of weight in kg, date-keyed. */
    fun rollingWeightKg(weights: List<BodyWeightEntry>): List<Pair<String, Double>> =
        StatsMath.rollingMean(weights.map { it.dateKey to WeightUnits.gramsToKg(it.grams) }, windowDays = 7)

    /** Least-squares kg/week over the last 28 days; null with < 2 recent points. */
    fun weightSlopeKgPerWeek(weights: List<BodyWeightEntry>, nowMillis: Long): Double? =
        StatsMath.slopePerWeek(
            weights.map { it.dateKey to WeightUnits.gramsToKg(it.grams) },
            nowMillis,
            windowDays = 28
        )

    /**
     * Weight and waist, each indexed to 100 at its first entry on/after the first
     * date where both series exist. Null when either side has < 2 points from there.
     */
    fun indexedWeightWaist(
        weights: List<BodyWeightEntry>,
        girths: List<BodyGirthEntry>
    ): Pair<List<Pair<String, Double>>, List<Pair<String, Double>>>? {
        val waist = girths.filter { it.kind == BodyGirthRepository.KIND_WAIST }
        if (weights.isEmpty() || waist.isEmpty()) return null
        val startKey = maxOf(weights.first().dateKey, waist.first().dateKey)
        val w = weights.filter { it.dateKey >= startKey }
        val g = waist.filter { it.dateKey >= startKey }
        if (w.size < 2 || g.size < 2) return null
        val wBase = w.first().grams.toDouble()
        val gBase = g.first().mm.toDouble()
        return w.map { it.dateKey to it.grams * 100.0 / wBase } to
            g.map { it.dateKey to it.mm * 100.0 / gBase }
    }

    /** ISO-week AM/PM mean pressures, newest week first. */
    fun bpWeekly(readings: List<BloodPressureEntry>): List<BpWeek> {
        fun mean(values: List<Int>): Int? = if (values.isEmpty()) null else values.average().toInt()
        return readings
            .groupBy { StatsMath.isoWeekKey(dateKeyMillis(it.dateKey)) }
            .map { (week, list) ->
                val am = list.filter { it.slot == "morning" }
                val pm = list.filter { it.slot == "evening" }
                BpWeek(
                    week = week,
                    amSystolic = mean(am.map { it.systolic }),
                    amDiastolic = mean(am.map { it.diastolic }),
                    amPulse = mean(am.mapNotNull { it.pulse }),
                    pmSystolic = mean(pm.map { it.systolic }),
                    pmDiastolic = mean(pm.map { it.diastolic }),
                    pmPulse = mean(pm.mapNotNull { it.pulse }),
                    readings = list.size
                )
            }
            .sortedByDescending { it.week }
    }

    /** Share of readings with systolic < 130 AND diastolic < 85. */
    fun bpNormalSharePct(readings: List<BloodPressureEntry>): Int? {
        if (readings.isEmpty()) return null
        return readings.count { it.systolic < 130 && it.diastolic < 85 } * 100 / readings.size
    }

    fun bmiTrend(weights: List<BodyWeightEntry>, heightCm: Int?): List<Pair<String, Double>> {
        if (heightCm == null) return emptyList()
        return weights.map { it.dateKey to HeightUnits.bmi(it.grams, heightCm) }
    }

    private fun dateKeyMillis(key: String): Long {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        return format.parse(key)?.time ?: 0L
    }
}
