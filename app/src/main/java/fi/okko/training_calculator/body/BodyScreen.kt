package fi.okko.training_calculator.body

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.chart.line.lineSpec
import com.patrykandpatrick.vico.core.entry.FloatEntry
import com.patrykandpatrick.vico.core.entry.entryModelOf
import fi.okko.training_calculator.data.BloodPressureEntry
import fi.okko.training_calculator.data.BloodPressureRepository
import fi.okko.training_calculator.data.BodyWeightEntry
import fi.okko.training_calculator.data.DateKeys
import fi.okko.training_calculator.ui.common.HeightUnits
import fi.okko.training_calculator.ui.common.WeightUnits
import java.util.Locale

private val BODY_WEIGHT_SERIES_COLOR = Color(0xFF1E88E5)
private val BP_SYSTOLIC_COLOR = Color(0xFFE53935)
private val BP_DIASTOLIC_COLOR = Color(0xFF1E88E5)

@Composable
fun BodyScreen(
    uiState: BodyUiState,
    onWeightInputChanged: (String) -> Unit,
    onWeightDateSelected: (Long) -> Unit,
    onSaveWeight: () -> Unit,
    onDeleteWeight: (String) -> Unit,
    onHeightCmChanged: (String) -> Unit,
    onHeightFeetChanged: (String) -> Unit,
    onHeightInchesChanged: (String) -> Unit,
    onSaveHeight: () -> Unit,
    onBpDateSelected: (Long) -> Unit,
    onBpSlotChanged: (String) -> Unit,
    onBpSystolicChanged: (String) -> Unit,
    onBpDiastolicChanged: (String) -> Unit,
    onBpPulseChanged: (String) -> Unit,
    onSaveBloodPressure: () -> Unit,
    onDeleteBloodPressure: (String, String) -> Unit,
    photosContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Measurements") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Photos") })
        }
        Spacer(modifier = Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxSize()) {
            when (selectedTab) {
                0 -> MeasurementsTabContent(
                    uiState = uiState,
                    onWeightInputChanged = onWeightInputChanged,
                    onWeightDateSelected = onWeightDateSelected,
                    onSaveWeight = onSaveWeight,
                    onDeleteWeight = onDeleteWeight,
                    onHeightCmChanged = onHeightCmChanged,
                    onHeightFeetChanged = onHeightFeetChanged,
                    onHeightInchesChanged = onHeightInchesChanged,
                    onSaveHeight = onSaveHeight,
                    onBpDateSelected = onBpDateSelected,
                    onBpSlotChanged = onBpSlotChanged,
                    onBpSystolicChanged = onBpSystolicChanged,
                    onBpDiastolicChanged = onBpDiastolicChanged,
                    onBpPulseChanged = onBpPulseChanged,
                    onSaveBloodPressure = onSaveBloodPressure,
                    onDeleteBloodPressure = onDeleteBloodPressure
                )
                else -> photosContent()
            }
        }
    }
}

@Composable
private fun MeasurementsTabContent(
    uiState: BodyUiState,
    onWeightInputChanged: (String) -> Unit,
    onWeightDateSelected: (Long) -> Unit,
    onSaveWeight: () -> Unit,
    onDeleteWeight: (String) -> Unit,
    onHeightCmChanged: (String) -> Unit,
    onHeightFeetChanged: (String) -> Unit,
    onHeightInchesChanged: (String) -> Unit,
    onSaveHeight: () -> Unit,
    onBpDateSelected: (Long) -> Unit,
    onBpSlotChanged: (String) -> Unit,
    onBpSystolicChanged: (String) -> Unit,
    onBpDiastolicChanged: (String) -> Unit,
    onBpPulseChanged: (String) -> Unit,
    onSaveBloodPressure: () -> Unit,
    onDeleteBloodPressure: (String, String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { BmiCard(uiState) }
        item {
            BodyWeightSection(
                uiState = uiState,
                onWeightInputChanged = onWeightInputChanged,
                onWeightDateSelected = onWeightDateSelected,
                onSaveWeight = onSaveWeight,
                onDeleteWeight = onDeleteWeight
            )
        }
        item {
            HeightCard(
                uiState = uiState,
                onHeightCmChanged = onHeightCmChanged,
                onHeightFeetChanged = onHeightFeetChanged,
                onHeightInchesChanged = onHeightInchesChanged,
                onSaveHeight = onSaveHeight
            )
        }
        item {
            BloodPressureCard(
                uiState = uiState,
                onBpDateSelected = onBpDateSelected,
                onBpSlotChanged = onBpSlotChanged,
                onBpSystolicChanged = onBpSystolicChanged,
                onBpDiastolicChanged = onBpDiastolicChanged,
                onBpPulseChanged = onBpPulseChanged,
                onSaveBloodPressure = onSaveBloodPressure,
                onDeleteBloodPressure = onDeleteBloodPressure
            )
        }
    }
}

@Composable
private fun BmiCard(uiState: BodyUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("BMI", style = MaterialTheme.typography.titleSmall)
            val grams = uiState.latestWeightGrams
            val heightCm = uiState.heightCm
            if (grams != null && heightCm != null) {
                val bmi = HeightUnits.bmi(grams, heightCm)
                Text(
                    String.format(Locale.US, "%.1f · %s", bmi, HeightUnits.bmiCategory(bmi)),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    "From ${WeightUnits.format(grams, uiState.useKg)} at " +
                        HeightUnits.formatHeight(heightCm, uiState.useCm),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                Text(
                    "Add weight and height to see BMI.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HeightCard(
    uiState: BodyUiState,
    onHeightCmChanged: (String) -> Unit,
    onHeightFeetChanged: (String) -> Unit,
    onHeightInchesChanged: (String) -> Unit,
    onSaveHeight: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Height", style = MaterialTheme.typography.titleSmall)
            uiState.heightCm?.let {
                Text("Current: ${HeightUnits.formatHeight(it, uiState.useCm)}")
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (uiState.useCm) {
                    OutlinedTextField(
                        value = uiState.heightCmInput,
                        onValueChange = onHeightCmChanged,
                        label = { Text("Height (cm)") },
                        isError = uiState.heightError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    OutlinedTextField(
                        value = uiState.heightFeetInput,
                        onValueChange = onHeightFeetChanged,
                        label = { Text("ft") },
                        isError = uiState.heightError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = uiState.heightInchesInput,
                        onValueChange = onHeightInchesChanged,
                        label = { Text("in") },
                        isError = uiState.heightError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Button(onClick = onSaveHeight) { Text("Save") }
            }
            uiState.heightError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun BloodPressureCard(
    uiState: BodyUiState,
    onBpDateSelected: (Long) -> Unit,
    onBpSlotChanged: (String) -> Unit,
    onBpSystolicChanged: (String) -> Unit,
    onBpDiastolicChanged: (String) -> Unit,
    onBpPulseChanged: (String) -> Unit,
    onSaveBloodPressure: () -> Unit,
    onDeleteBloodPressure: (String, String) -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<BloodPressureEntry?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Blood pressure", style = MaterialTheme.typography.titleSmall)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { showDatePicker = true }) { Text(uiState.bpDateKey) }
                SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                    SegmentedButton(
                        selected = uiState.bpSlot == BloodPressureRepository.SLOT_MORNING,
                        onClick = { onBpSlotChanged(BloodPressureRepository.SLOT_MORNING) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) { Text("Morning") }
                    SegmentedButton(
                        selected = uiState.bpSlot == BloodPressureRepository.SLOT_EVENING,
                        onClick = { onBpSlotChanged(BloodPressureRepository.SLOT_EVENING) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) { Text("Evening") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = uiState.bpSystolicInput,
                    onValueChange = onBpSystolicChanged,
                    label = { Text("Systolic") },
                    isError = uiState.bpError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = uiState.bpDiastolicInput,
                    onValueChange = onBpDiastolicChanged,
                    label = { Text("Diastolic") },
                    isError = uiState.bpError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = uiState.bpPulseInput,
                    onValueChange = onBpPulseChanged,
                    label = { Text("Pulse") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Pulse is optional.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onSaveBloodPressure,
                    enabled = uiState.bpSystolicInput.isNotBlank() && uiState.bpDiastolicInput.isNotBlank()
                ) { Text("Save") }
            }
            uiState.bpError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (uiState.bloodPressures.size >= 2) {
                BloodPressureChart(uiState.bloodPressures)
            }
            if (uiState.bloodPressures.isNotEmpty()) {
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(if (showHistory) "Hide history" else "Show history (${uiState.bloodPressures.size})")
                }
            }
            if (showHistory) {
                uiState.bloodPressures.asReversed().forEach { entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatBpEntry(entry), modifier = Modifier.weight(1f))
                        IconButton(onClick = { pendingDelete = entry }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete reading")
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateKeys.toUtcMillis(uiState.bpDateKey)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let(onBpDateSelected)
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = pickerState) }
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete reading?") },
            text = { Text("Remove the ${entry.slot} reading from ${entry.dateKey}?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteBloodPressure(entry.dateKey, entry.slot)
                    pendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

private fun formatBpEntry(entry: BloodPressureEntry): String {
    val slot = entry.slot.replaceFirstChar { it.uppercase() }
    val pulse = entry.pulse?.let { ", pulse $it" } ?: ""
    return "${entry.dateKey} · $slot — ${entry.systolic}/${entry.diastolic}$pulse"
}

@Composable
private fun BloodPressureChart(entries: List<BloodPressureEntry>) {
    val model = remember(entries) {
        val systolic = entries.mapIndexed { index, e -> FloatEntry(index.toFloat(), e.systolic.toFloat()) }
        val diastolic = entries.mapIndexed { index, e -> FloatEntry(index.toFloat(), e.diastolic.toFloat()) }
        entryModelOf(systolic, diastolic)
    }
    Chart(
        chart = lineChart(
            lines = listOf(
                lineSpec(lineColor = BP_SYSTOLIC_COLOR),
                lineSpec(lineColor = BP_DIASTOLIC_COLOR)
            )
        ),
        model = model,
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}

@Composable
private fun BodyWeightSection(
    uiState: BodyUiState,
    onWeightInputChanged: (String) -> Unit,
    onWeightDateSelected: (Long) -> Unit,
    onSaveWeight: () -> Unit,
    onDeleteWeight: (String) -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    val unitLabel = if (uiState.useKg) "kg" else "lb"

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Body weight", style = MaterialTheme.typography.titleSmall)
            uiState.bodyWeights.lastOrNull()?.let { latest ->
                Text("Current: ${WeightUnits.format(latest.grams, uiState.useKg)} (${latest.dateKey})")
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = uiState.weightInput,
                    onValueChange = onWeightInputChanged,
                    label = { Text("Weight ($unitLabel)") },
                    isError = uiState.weightInputError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showDatePicker = true }) { Text(uiState.weightDateKey) }
                Button(onClick = onSaveWeight) { Text("Save") }
            }
            uiState.weightInputError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (uiState.bodyWeights.size >= 2) {
                BodyWeightChart(uiState.bodyWeights, uiState.useKg)
            }
            if (uiState.bodyWeights.isNotEmpty()) {
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(if (showHistory) "Hide history" else "Show history (${uiState.bodyWeights.size})")
                }
            }
            if (showHistory) {
                uiState.bodyWeights.asReversed().forEach { entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${entry.dateKey}   ${WeightUnits.format(entry.grams, uiState.useKg)}",
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { pendingDelete = entry.dateKey }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete entry")
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateKeys.toUtcMillis(uiState.weightDateKey)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let(onWeightDateSelected)
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = pickerState) }
    }

    pendingDelete?.let { dateKey ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete entry?") },
            text = { Text("Remove the weight logged on $dateKey?") },
            confirmButton = {
                TextButton(onClick = { onDeleteWeight(dateKey); pendingDelete = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun BodyWeightChart(entries: List<BodyWeightEntry>, useKg: Boolean) {
    val series = remember(entries, useKg) {
        entries.mapIndexed { index, entry ->
            val value = if (useKg) WeightUnits.gramsToKg(entry.grams) else WeightUnits.gramsToLb(entry.grams)
            FloatEntry(index.toFloat(), value.toFloat())
        }
    }
    val model = remember(series) { entryModelOf(series) }
    Chart(
        chart = lineChart(lines = listOf(lineSpec(lineColor = BODY_WEIGHT_SERIES_COLOR))),
        model = model,
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}
