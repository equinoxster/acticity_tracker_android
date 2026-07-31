package fi.okko.training_calculator.ui.common

import kotlin.math.roundToInt

/** Height display/input conversions (stored value is always integer cm) and BMI math. */
object HeightUnits {

    const val CM_PER_INCH = 2.54

    fun cmToFeetInches(cm: Int): Pair<Int, Int> {
        val totalInches = (cm / CM_PER_INCH).roundToInt()
        return totalInches / 12 to totalInches % 12
    }

    fun feetInchesToCm(feet: Int, inches: Int): Int =
        ((feet * 12 + inches) * CM_PER_INCH).roundToInt()

    fun formatHeight(cm: Int, useCm: Boolean): String =
        if (useCm) "$cm cm" else cmToFeetInches(cm).let { (ft, inch) -> "$ft ft $inch in" }

    fun bmi(weightGrams: Long, heightCm: Int): Double {
        val meters = heightCm / 100.0
        return (weightGrams / 1000.0) / (meters * meters)
    }

    fun bmiCategory(bmi: Double): String = when {
        bmi < 18.5 -> "Underweight"
        bmi < 25.0 -> "Normal"
        bmi < 30.0 -> "Overweight"
        else -> "Obese"
    }
}
