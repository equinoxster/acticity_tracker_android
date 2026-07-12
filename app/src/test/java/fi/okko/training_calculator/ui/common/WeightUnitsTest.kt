package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeightUnitsTest {

    @Test
    fun kg_converts_to_grams_and_back() {
        assertEquals(84600L, WeightUnits.kgToGrams(84.6))
        assertEquals(84.6, WeightUnits.gramsToKg(84600), 1e-9)
    }

    @Test
    fun lb_converts_via_exact_factor() {
        // 186.5 lb * 453.59237 g/lb = 84594.977 g
        assertEquals(84595L, WeightUnits.lbToGrams(186.5))
        assertEquals(186.5, WeightUnits.gramsToLb(84595), 1e-3)
    }

    @Test
    fun formats_one_decimal_with_unit() {
        assertEquals("84.6 kg", WeightUnits.format(84600, useKg = true))
        assertEquals("186.5 lb", WeightUnits.format(84595, useKg = false))
    }

    @Test
    fun parses_comma_and_dot_input_to_grams() {
        assertEquals(84600L, WeightUnits.parseToGrams("84.6", useKg = true))
        assertEquals(84600L, WeightUnits.parseToGrams(" 84,6 ", useKg = true))
        assertEquals(84595L, WeightUnits.parseToGrams("186.5", useKg = false))
    }

    @Test
    fun rejects_invalid_and_non_positive_input() {
        assertNull(WeightUnits.parseToGrams("abc", useKg = true))
        assertNull(WeightUnits.parseToGrams("", useKg = true))
        assertNull(WeightUnits.parseToGrams("0", useKg = true))
        assertNull(WeightUnits.parseToGrams("-5", useKg = false))
    }
}
