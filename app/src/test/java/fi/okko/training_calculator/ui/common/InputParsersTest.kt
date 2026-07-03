package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputParsersTest {

    @Test fun parses_dot_decimal() = assertEquals(82.5, parseDecimalInput("82.5")!!, 0.0)
    @Test fun parses_comma_decimal() = assertEquals(82.5, parseDecimalInput("82,5")!!, 0.0)
    @Test fun parses_plain_integer() = assertEquals(10.0, parseDecimalInput("10")!!, 0.0)
    @Test fun trims_surrounding_whitespace() = assertEquals(7.25, parseDecimalInput(" 7,25 ")!!, 0.0)
    @Test fun rejects_empty_input() = assertNull(parseDecimalInput(""))
    @Test fun rejects_non_numeric_input() = assertNull(parseDecimalInput("abc"))
    @Test fun rejects_multiple_separators() = assertNull(parseDecimalInput("1,2,3"))
}
