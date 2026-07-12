package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DateKeysTest {

    @Test
    fun utc_millis_round_trip_preserves_the_date() {
        val millis = DateKeys.toUtcMillis("2026-07-12")
        assertEquals("2026-07-12", DateKeys.fromUtcMillis(millis))
    }

    @Test
    fun known_utc_epoch_formats_correctly() {
        // 2026-07-12T00:00:00Z
        assertEquals(1783814400000L, DateKeys.toUtcMillis("2026-07-12"))
        assertEquals("2026-07-12", DateKeys.fromUtcMillis(1783814400000L))
    }

    @Test
    fun keys_sort_chronologically_as_strings() {
        assertTrue("2026-07-02" < "2026-07-12")
        assertTrue("2025-12-31" < "2026-01-01")
    }

    @Test
    fun today_matches_key_format() {
        assertTrue(Regex("""\d{4}-\d{2}-\d{2}""").matches(DateKeys.today()))
    }
}
