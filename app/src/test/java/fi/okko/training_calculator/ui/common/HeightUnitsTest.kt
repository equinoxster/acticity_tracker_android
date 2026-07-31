package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class HeightUnitsTest {

    @Test
    fun cm_to_feet_inches_rounds() {
        assertEquals(5 to 10, HeightUnits.cmToFeetInches(178))
        assertEquals(6 to 0, HeightUnits.cmToFeetInches(183)) // 72.05 in -> 72 -> 6'0"
        assertEquals(1 to 0, HeightUnits.cmToFeetInches(30))
    }

    @Test
    fun feet_inches_to_cm_round_trips() {
        assertEquals(178, HeightUnits.feetInchesToCm(5, 10))
        assertEquals(183, HeightUnits.feetInchesToCm(6, 0))
    }

    @Test
    fun format_height() {
        assertEquals("178 cm", HeightUnits.formatHeight(178, useCm = true))
        assertEquals("5 ft 10 in", HeightUnits.formatHeight(178, useCm = false))
    }

    @Test
    fun bmi_and_category() {
        assertEquals(26.2, HeightUnits.bmi(83_000, 178), 0.05) // 83 kg / 1.78 m^2
        assertEquals("Underweight", HeightUnits.bmiCategory(18.4))
        assertEquals("Normal", HeightUnits.bmiCategory(18.5))
        assertEquals("Normal", HeightUnits.bmiCategory(24.9))
        assertEquals("Overweight", HeightUnits.bmiCategory(25.0))
        assertEquals("Obese", HeightUnits.bmiCategory(30.0))
    }
}
