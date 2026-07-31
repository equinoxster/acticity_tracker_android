package fi.okko.training_calculator.ui.common

/**
 * Parses user-typed decimal input accepting both '.' and ',' as the decimal separator:
 * KeyboardType.Decimal keypads expose ',' (often without any '.') in fi/de-style locales.
 */
fun parseDecimalInput(value: String): Double? {
    return value.trim().replace(',', '.').toDoubleOrNull()
}
