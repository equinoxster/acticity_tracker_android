package fi.okko.training_calculator.ui.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DATE_TIME_PATTERN = "yyyy-MM-dd HH:mm"
private const val DATE_PATTERN = "yyyy-MM-dd"

fun formatDateTime(millis: Long): String {
    val formatter = SimpleDateFormat(DATE_TIME_PATTERN, Locale.getDefault())
    return formatter.format(Date(millis))
}

fun formatDate(millis: Long): String {
    val formatter = SimpleDateFormat(DATE_PATTERN, Locale.getDefault())
    return formatter.format(Date(millis))
}

fun formatDuration(totalSeconds: Long): String {
    val safeSeconds = totalSeconds.coerceAtLeast(0)
    val minutes = safeSeconds / 60
    val seconds = safeSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

/** Formats a single set's duration: bare seconds under a minute (e.g. "45 s"), else m:ss. */
fun formatSetDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return if (safe < 60) "$safe s" else "%d:%02d".format(safe / 60, safe % 60)
}

/** Formats a weight in kg, showing the decimal only when needed: "80 kg", "82.5 kg". */
fun formatWeightKg(weight: Double): String {
    return if (weight % 1.0 == 0.0) {
        String.format(Locale.US, "%.0f kg", weight)
    } else {
        String.format(Locale.US, "%.1f kg", weight)
    }
}

/** Suggested name for a template created from a workout, e.g. "Workout 2026-07-03 14:15". */
fun suggestedWorkoutTemplateName(startedAtMillis: Long): String {
    return "Workout ${formatDateTime(startedAtMillis)}"
}
