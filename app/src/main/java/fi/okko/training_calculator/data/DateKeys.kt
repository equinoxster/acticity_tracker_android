package fi.okko.training_calculator.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Canonical YYYY-MM-DD date keys for body-weight entries. "Today" is the device-local
 * date; the UTC variants exist for Material3's DatePicker, whose millis are UTC midnights.
 */
object DateKeys {
    private const val PATTERN = "yyyy-MM-dd"

    fun today(): String = SimpleDateFormat(PATTERN, Locale.US).format(Date())

    fun fromUtcMillis(millis: Long): String {
        val fmt = SimpleDateFormat(PATTERN, Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(millis))
    }

    fun toUtcMillis(key: String): Long {
        val fmt = SimpleDateFormat(PATTERN, Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.parse(key)?.time ?: 0L
    }
}
