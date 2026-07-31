package fi.okko.training_calculator.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Pure, side-effect-free scheduling math for an active regime.
 *
 * The regime uses adaptive/relative scheduling: only the next slot has a firm due date,
 * computed from the actual completion date of the previous slot. Missing a day simply
 * delays the rest of the chain.
 *
 * Kept free of Android dependencies so it can be unit-tested on the JVM.
 */
object RegimeSchedule {
    const val DAY_MILLIS: Long = 24L * 60L * 60L * 1000L

    sealed interface Advance {
        data class Next(val loop: Int, val slotIndex: Int, val dueAtMillis: Long) : Advance
        data object Completed : Advance
    }

    data class ProjectedPosition(val loop: Int, val slotIndex: Int, val dueAtMillis: Long)

    /** Start-of-day (in [tz]) millis for the given instant. */
    fun startOfDay(millis: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = millis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /**
     * Convert a Material3 DatePicker selection (UTC midnight of the chosen day) into the local
     * start-of-day millis for that same calendar date. Without this, a date picked in a negative
     * UTC-offset timezone would resolve to the previous local day.
     */
    fun localStartOfDayFromPicker(utcMidnightMillis: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        utc.timeInMillis = utcMidnightMillis
        val local = Calendar.getInstance(tz)
        local.clear()
        local.set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
        return local.timeInMillis
    }

    /**
     * Inverse of [localStartOfDayFromPicker]: Material3's DatePicker represents a selected or
     * highlighted day as UTC midnight of that calendar date, so a local start-of-day millis must
     * be re-expressed as UTC midnight of the same local calendar date before being handed to the
     * picker. Feeding local millis directly shows the previous day in UTC+ timezones, shifting
     * the date on every reopen+confirm.
     */
    fun pickerUtcMidnightFromLocal(localMillis: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val local = Calendar.getInstance(tz)
        local.timeInMillis = localMillis
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        utc.clear()
        utc.set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        return utc.timeInMillis
    }

    /** Add [days] calendar days to a start-of-day millis (DST-safe via [Calendar]). */
    fun addDays(dayStartMillis: Long, days: Int, tz: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = dayStartMillis
        cal.add(Calendar.DAY_OF_MONTH, days)
        return cal.timeInMillis
    }

    /**
     * Compute the next position after completing the current slot on [completionDayMillis].
     *
     * [slotGapDays] is indexed by slot index: `slotGapDays[i]` is the number of days from the
     * previous slot's completion until slot `i` becomes due. Index 0 is unused (the first slot
     * of loop 1 is the start date; subsequent loops use [loopGapDays]).
     */
    fun advance(
        currentLoop: Int,
        currentSlotIndex: Int,
        slotGapDays: List<Int>,
        totalLoops: Int,
        loopGapDays: Int,
        completionDayMillis: Long,
        tz: TimeZone = TimeZone.getDefault()
    ): Advance {
        val slotCount = slotGapDays.size
        val completionStart = startOfDay(completionDayMillis, tz)
        return when {
            currentSlotIndex < slotCount - 1 -> {
                val nextIndex = currentSlotIndex + 1
                Advance.Next(currentLoop, nextIndex, addDays(completionStart, slotGapDays[nextIndex], tz))
            }
            currentLoop < totalLoops ->
                Advance.Next(currentLoop + 1, 0, addDays(completionStart, loopGapDays, tz))
            else -> Advance.Completed
        }
    }

    /**
     * Project the current slot plus every remaining slot forward, assuming each future slot is
     * completed exactly on its due date. The first element is the current slot; the rest are
     * upcoming. Used to render the (estimated) future of the timeline.
     */
    fun project(
        currentLoop: Int,
        currentSlotIndex: Int,
        currentDueAtMillis: Long,
        slotGapDays: List<Int>,
        totalLoops: Int,
        loopGapDays: Int,
        tz: TimeZone = TimeZone.getDefault()
    ): List<ProjectedPosition> {
        val out = mutableListOf<ProjectedPosition>()
        var loop = currentLoop
        var idx = currentSlotIndex
        var due = startOfDay(currentDueAtMillis, tz)
        out.add(ProjectedPosition(loop, idx, due))
        while (true) {
            when (val next = advance(loop, idx, slotGapDays, totalLoops, loopGapDays, due, tz)) {
                is Advance.Next -> {
                    loop = next.loop
                    idx = next.slotIndex
                    due = next.dueAtMillis
                    out.add(ProjectedPosition(loop, idx, due))
                }
                Advance.Completed -> break
            }
        }
        return out
    }
}
