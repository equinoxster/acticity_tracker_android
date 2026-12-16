package fi.okko.training_calculator.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.WorkoutMode

@Composable
fun WorkoutModes(onChoose: (WorkoutMode) -> Unit, selected: WorkoutMode? = null) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple(WorkoutMode.STANDARD, "Strength", Icons.Filled.FitnessCenter),
            Triple(WorkoutMode.HIIT, "HIIT", Icons.Filled.Timer),
            Triple(WorkoutMode.RUN, "Run", Icons.AutoMirrored.Filled.DirectionsRun)
        ).forEach { (mode, name, icon) ->
            Surface(
                selected = mode == selected,
                onClick = { onChoose(mode) },
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.medium,
                color = if (mode == selected) colors.primary else colors.surface,
                contentColor = if (mode == selected) colors.onPrimary else colors.onSurface
            ) {
                Column(
                    Modifier.padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(icon, null, tint = if (mode == selected) colors.onPrimary else colors.primary)
                    Text(name, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
