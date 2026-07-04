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

    // No digit-pattern assertion here: formatDateTime uses the default locale, whose
    // digits need not be ASCII, so a \d regex would fail spuriously on such JVMs.
    @Test fun template_name_starts_with_workout_prefix() {
        assertTrue(suggestedWorkoutTemplateName(0L).startsWith("Workout "))
    }

    @Test fun weight_formats_whole_kilos_without_decimals() =
        assertEquals("80 kg", formatWeightKg(80.0))

    @Test fun weight_formats_fractional_kilos_with_one_decimal() =
        assertEquals("82.5 kg", formatWeightKg(82.5))

    @Test fun weight_formats_zero_kilos() =
        assertEquals("0 kg", formatWeightKg(0.0))
}
