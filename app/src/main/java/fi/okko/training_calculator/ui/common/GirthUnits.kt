package fi.okko.training_calculator.ui.common

import java.util.Locale
import kotlin.math.roundToInt

/** Circumference conversions (stored value is always integer millimetres). */
object GirthUnits {

    const val MM_PER_INCH = 25.4
    const val MIN_MM = 100
    const val MAX_MM = 3000

    /** Parses user input in the selected unit to mm; null when invalid or out of range. */
    fun parseToMm(input: String, useCm: Boolean): Int? {
        val value = parseDecimalInput(input) ?: return null
        val mm = (if (useCm) value * 10.0 else value * MM_PER_INCH).roundToInt()
        return mm.takeIf { it in MIN_MM..MAX_MM }
    }

    fun displayValue(mm: Int, useCm: Boolean): Double =
        if (useCm) mm / 10.0 else mm / MM_PER_INCH

    fun format(mm: Int, useCm: Boolean): String =
        String.format(Locale.US, "%.1f %s", displayValue(mm, useCm), if (useCm) "cm" else "in")
}
