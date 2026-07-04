package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RegimeScheduleTest {
    private val utc = TimeZone.getTimeZone("UTC")

    // 2026-... 00:00:00 UTC (exact UTC midnight: 1781136000 is divisible by 86400)
    private val day0 = 1_781_136_000_000L
    private val gaps = listOf(0, 2, 1) // slot0 unused, slot1 +2, slot2 +1

    private fun d(n: Int) = day0 + n * RegimeSchedule.DAY_MILLIS

    @Test fun advance_within_loop_uses_next_slot_gap() {
        val r = RegimeSchedule.advance(1, 0, gaps, 4, 3, day0, utc)
        assertEquals(RegimeSchedule.Advance.Next(1, 1, d(2)), r)
    }

    @Test fun advance_second_to_third_uses_that_gap() {
        val r = RegimeSchedule.advance(1, 1, gaps, 4, 3, d(2), utc)
        assertEquals(RegimeSchedule.Advance.Next(1, 2, d(3)), r)
    }

    @Test fun advance_loop_boundary_uses_loop_gap_and_bumps_loop() {
        val r = RegimeSchedule.advance(1, 2, gaps, 4, 3, d(3), utc)
        assertEquals(RegimeSchedule.Advance.Next(2, 0, d(6)), r)
    }

    @Test fun advance_past_last_slot_last_loop_completes() {
        val r = RegimeSchedule.advance(4, 2, gaps, 4, 3, d(40), utc)
        assertEquals(RegimeSchedule.Advance.Completed, r)
    }

    @Test fun advance_is_adaptive_to_late_completion() {
        // completed slot0 one day late (day1) -> slot1 due day1+2 = day3
        val r = RegimeSchedule.advance(1, 0, gaps, 4, 3, d(1), utc)
        assertEquals(RegimeSchedule.Advance.Next(1, 1, d(3)), r)
    }

    @Test fun project_lists_current_plus_remaining_in_order() {
        val p = RegimeSchedule.project(1, 0, day0, gaps, 2, 3, utc)
        // loop1: s0 d0, s1 d2, s2 d3 ; loop2: s0 d6, s1 d8, s2 d9
        assertEquals(6, p.size)
        assertEquals(RegimeSchedule.ProjectedPosition(1, 0, d(0)), p[0])
        assertEquals(RegimeSchedule.ProjectedPosition(1, 1, d(2)), p[1])
        assertEquals(RegimeSchedule.ProjectedPosition(1, 2, d(3)), p[2])
        assertEquals(RegimeSchedule.ProjectedPosition(2, 0, d(6)), p[3])
        assertEquals(RegimeSchedule.ProjectedPosition(2, 1, d(8)), p[4])
        assertEquals(RegimeSchedule.ProjectedPosition(2, 2, d(9)), p[5])
    }

    @Test fun start_of_day_zeroes_time() {
        val noon = day0 + 12 * 60 * 60 * 1000L
        assertEquals(day0, RegimeSchedule.startOfDay(noon, utc))
    }

    @Test fun picker_utc_midnight_maps_to_same_calendar_date_in_negative_offset() {
        // UTC midnight of the picked day, resolved in a UTC-5 zone, must stay the same date.
        val minus5 = TimeZone.getTimeZone("GMT-5")
        val result = RegimeSchedule.localStartOfDayFromPicker(day0, minus5)
        // start-of-day in GMT-5 of the picked date is day0 + 5h (midnight local is 05:00 UTC)
        assertEquals(day0 + 5 * 60 * 60 * 1000L, result)
    }

    private fun withDefaultTimeZone(tz: TimeZone, block: () -> Unit) {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(tz)
        try {
            block()
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test fun picker_utc_midnight_from_local_negative_offset_is_utc_midnight_of_same_date() {
        val minus5 = TimeZone.getTimeZone("GMT-5")
        // local midnight of the picked date in GMT-5 is 05:00 UTC of that date
        assertEquals(day0, RegimeSchedule.pickerUtcMidnightFromLocal(day0 + 5 * 60 * 60 * 1000L, minus5))
    }

    @Test fun picker_utc_midnight_from_local_positive_offset_is_utc_midnight_of_same_date() {
        val plus3 = TimeZone.getTimeZone("GMT+3")
        // local midnight of the picked date in GMT+3 is 21:00 UTC of the previous date
        assertEquals(day0, RegimeSchedule.pickerUtcMidnightFromLocal(day0 - 3 * 60 * 60 * 1000L, plus3))
    }

    @Test fun picker_round_trip_is_identity_across_fixed_offsets() {
        for (id in listOf("UTC", "GMT-5", "GMT+5:30", "GMT+13")) {
            withDefaultTimeZone(TimeZone.getTimeZone(id)) {
                val localStart = RegimeSchedule.startOfDay(day0 + 12 * 60 * 60 * 1000L)
                val utcMidnight = RegimeSchedule.pickerUtcMidnightFromLocal(localStart)
                assertEquals("zone $id", localStart, RegimeSchedule.localStartOfDayFromPicker(utcMidnight))
            }
        }
    }

    @Test fun picker_round_trip_is_identity_on_dst_transition_dates() {
        val ny = TimeZone.getTimeZone("America/New_York")
        withDefaultTimeZone(ny) {
            // US spring-forward (2026-03-08) and fall-back (2026-11-01) days
            for ((month, dayOfMonth) in listOf(Calendar.MARCH to 8, Calendar.NOVEMBER to 1)) {
                val cal = Calendar.getInstance(ny)
                cal.clear()
                cal.set(2026, month, dayOfMonth, 15, 0)
                val localStart = RegimeSchedule.startOfDay(cal.timeInMillis)
                val utcMidnight = RegimeSchedule.pickerUtcMidnightFromLocal(localStart)
                assertEquals("date $month/$dayOfMonth", localStart, RegimeSchedule.localStartOfDayFromPicker(utcMidnight))
            }
        }
    }
}
