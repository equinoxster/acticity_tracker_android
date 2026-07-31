package fi.okko.training_calculator.ui.common

import java.util.Locale

/** Body-weight unit handling. Storage is ALWAYS integer grams; kg/lb is display-only. */
object WeightUnits {
    const val GRAMS_PER_LB = 453.59237

    fun kgToGrams(kg: Double): Long = Math.round(kg * 1000.0)
    fun lbToGrams(lb: Double): Long = Math.round(lb * GRAMS_PER_LB)
    fun gramsToKg(grams: Long): Double = grams / 1000.0
    fun gramsToLb(grams: Long): Double = grams / GRAMS_PER_LB

    /** "84.6 kg" / "186.5 lb" — one decimal, '.' separator regardless of device locale. */
    fun format(grams: Long, useKg: Boolean): String {
        val value = if (useKg) gramsToKg(grams) else gramsToLb(grams)
        return String.format(Locale.US, "%.1f %s", value, if (useKg) "kg" else "lb")
    }

    /** Parses user input in the selected unit to grams; null when invalid or non-positive. */
    fun parseToGrams(input: String, useKg: Boolean): Long? {
        val value = parseDecimalInput(input) ?: return null
        if (value <= 0.0) return null
        return if (useKg) kgToGrams(value) else lbToGrams(value)
    }
}
