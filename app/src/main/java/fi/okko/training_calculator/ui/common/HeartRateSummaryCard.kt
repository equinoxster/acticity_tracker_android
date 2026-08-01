package fi.okko.training_calculator.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.chart.line.lineSpec
import com.patrykandpatrick.vico.core.entry.FloatEntry
import com.patrykandpatrick.vico.core.entry.entryModelOf
import fi.okko.training_calculator.heartrate.HeartRateSample

@Composable
fun HeartRateSummaryCard(
    avgHeartRateBpm: Int?,
    maxHeartRateBpm: Int?,
    samples: List<HeartRateSample> = emptyList(),
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("Heart rate", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        if (avgHeartRateBpm != null) {
            Text("Avg HR: $avgHeartRateBpm bpm")
        }
        if (maxHeartRateBpm != null) {
            Text("Max HR: $maxHeartRateBpm bpm")
        }
        if (samples.size >= 2) {
            Text(
                "Timeline",
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HeartRateTimelineChart(samples = samples)
        }
    }
}

@Composable
private fun HeartRateTimelineChart(samples: List<HeartRateSample>) {
    val entries = remember(samples) {
        samples.mapIndexed { index, sample -> FloatEntry(index.toFloat(), sample.bpm.toFloat()) }
    }
    val labels = remember(samples) {
        if (samples.isEmpty()) {
            emptyList()
        } else {
            val startedAt = samples.first().recordedAtMillis
            samples.map { sample -> formatHeartRateElapsedLabel((sample.recordedAtMillis - startedAt).coerceAtLeast(0L)) }
        }
    }
    val model = remember(entries) { entryModelOf(entries) }
    val step = ((labels.size + 4) / 5).coerceAtLeast(1)
    Chart(
        chart = lineChart(lines = listOf(lineSpec(lineColor = HEART_RATE_SERIES_COLOR))),
        model = model,
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(
            valueFormatter = { value, _ ->
                val index = value.toInt()
                if (index % step == 0 || index == labels.lastIndex) labels.getOrElse(index) { "" } else ""
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}

private fun formatHeartRateElapsedLabel(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%d:%02d", minutes, seconds)
    }
}

private val HEART_RATE_SERIES_COLOR = Color(0xFFE53935)
