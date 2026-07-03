package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {
    @Test fun formats_seconds_under_a_minute() = assertEquals("45 s", formatSetDuration(45))
    @Test fun formats_zero() = assertEquals("0 s", formatSetDuration(0))
    @Test fun clamps_negative_to_zero() = assertEquals("0 s", formatSetDuration(-5))
    @Test fun formats_minutes_and_seconds() = assertEquals("1:30", formatSetDuration(90))
    @Test fun formats_exact_minute() = assertEquals("1:00", formatSetDuration(60))

    @Test fun template_name_prefixes_workout_to_start_date_time() {
        val millis = 1_720_000_000_000L
        assertEquals("Workout ${formatDateTime(millis)}", suggestedWorkoutTemplateName(millis))
    }

    @Test fun template_name_has_expected_shape() {
        val name = suggestedWorkoutTemplateName(0L)
        assertTrue(
            "unexpected suggestion: $name",
            name.matches(Regex("""Workout \d{4}-\d{2}-\d{2} \d{2}:\d{2}"""))
        )
    }
}
