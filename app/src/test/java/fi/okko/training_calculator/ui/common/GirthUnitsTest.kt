package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GirthUnitsTest {

    @Test
    fun parses_cm_to_mm() {
        assertEquals(940, GirthUnits.parseToMm("94.0", useCm = true))
        assertEquals(940, GirthUnits.parseToMm("94", useCm = true))
        assertEquals(945, GirthUnits.parseToMm("94,5", useCm = true))
    }

    @Test
    fun parses_inches_to_mm() {
        assertEquals(940, GirthUnits.parseToMm("37.0", useCm = false)) // 939.8 -> 940
        assertEquals(1016, GirthUnits.parseToMm("40", useCm = false))
    }

    @Test
    fun rejects_out_of_range_and_garbage() {
        assertNull(GirthUnits.parseToMm("2", useCm = true))      // 20 mm
        assertNull(GirthUnits.parseToMm("400", useCm = true))    // 4000 mm
        assertNull(GirthUnits.parseToMm("", useCm = true))
        assertNull(GirthUnits.parseToMm("abc", useCm = true))
    }

    @Test
    fun formats_one_decimal_in_both_units() {
        assertEquals("94.0 cm", GirthUnits.format(940, useCm = true))
        assertEquals("37.0 in", GirthUnits.format(940, useCm = false))
    }
}
