package fi.okko.training_calculator.body

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.ui.graphics.Brush
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.chart.line.lineSpec
import com.patrykandpatrick.vico.compose.chart.scroll.rememberChartScrollSpec
import com.patrykandpatrick.vico.compose.component.shape.shader.fromBrush
import com.patrykandpatrick.vico.core.axis.AxisPosition
import com.patrykandpatrick.vico.core.axis.formatter.AxisValueFormatter
import com.patrykandpatrick.vico.core.chart.scale.AutoScaleUp
import com.patrykandpatrick.vico.core.chart.values.AxisValuesOverrider
import com.patrykandpatrick.vico.core.component.shape.shader.DynamicShaders
import com.patrykandpatrick.vico.core.entry.FloatEntry
import com.patrykandpatrick.vico.core.entry.entryModelOf
import com.patrykandpatrick.vico.core.scroll.InitialScroll
import fi.okko.training_calculator.data.BloodPressureEntry
import fi.okko.training_calculator.data.BloodPressureRepository
import fi.okko.training_calculator.data.BodyGirthEntry
import fi.okko.training_calculator.data.BodyGirthRepository
import fi.okko.training_calculator.data.BodyWeightEntry
import fi.okko.training_calculator.data.DateKeys
import fi.okko.training_calculator.ui.common.GirthUnits
import fi.okko.training_calculator.ui.common.HeightUnits
import fi.okko.training_calculator.ui.common.WeightUnits
import java.util.Locale

private val BODY_WEIGHT_SERIES_COLOR = Color(0xFF1E88E5)
private val BP_SYSTOLIC_COLOR = Color(0xFFE53935)
private val BP_DIASTOLIC_COLOR = Color(0xFF1E88E5)
private val GIRTH_WAIST_COLOR = Color(0xFFE53935)
private val GIRTH_CHEST_COLOR = Color(0xFF1E88E5)
private val ROLLING_SERIES_COLOR = Color(0xFF43A047)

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
    onGirthDateSelected: (Long) -> Unit,
    onGirthWaistChanged: (String) -> Unit,
    onGirthChestChanged: (String) -> Unit,
    onSaveGirths: () -> Unit,
    onDeleteGirth: (String, String) -> Unit,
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
                    onDeleteBloodPressure = onDeleteBloodPressure,
                    onGirthDateSelected = onGirthDateSelected,
                    onGirthWaistChanged = onGirthWaistChanged,
                    onGirthChestChanged = onGirthChestChanged,
                    onSaveGirths = onSaveGirths,
                    onDeleteGirth = onDeleteGirth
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
    onDeleteBloodPressure: (String, String) -> Unit,
    onGirthDateSelected: (Long) -> Unit,
    onGirthWaistChanged: (String) -> Unit,
    onGirthChestChanged: (String) -> Unit,
    onSaveGirths: () -> Unit,
    onDeleteGirth: (String, String) -> Unit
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
        item {
            CircumferenceCard(
                uiState = uiState,
                onGirthDateSelected = onGirthDateSelected,
                onGirthWaistChanged = onGirthWaistChanged,
                onGirthChestChanged = onGirthChestChanged,
                onSaveGirths = onSaveGirths,
                onDeleteGirth = onDeleteGirth
            )
        }
        uiState.indexedWeightWaist?.let { (weightIdx, waistIdx) ->
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Weight vs waist (indexed to 100)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Weight blue · Waist red — both start at 100; a falling red line " +
                                "with steady blue suggests recomposition.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        val dates = (weightIdx.map { it.first } + waistIdx.map { it.first }).distinct().sorted()
                        val model = remember(weightIdx, waistIdx) {
                            fun series(points: List<Pair<String, Double>>) = points.mapNotNull { (d, v) ->
                                val x = dates.indexOf(d)
                                if (x < 0) null else FloatEntry(x.toFloat(), v.toFloat())
                            }
                            entryModelOf(series(weightIdx), series(waistIdx))
                        }
                        val allIndexValues = weightIdx.map { it.second } + waistIdx.map { it.second }
                        val minIndexValue = allIndexValues.min().toFloat()
                        val maxIndexValue = allIndexValues.max().toFloat()
                        Chart(
                            chart = lineChart(
                                lines = listOf(
                                    lineSpec(lineColor = BODY_WEIGHT_SERIES_COLOR),
                                    lineSpec(lineColor = GIRTH_WAIST_COLOR)
                                ),
                                axisValuesOverrider = AxisValuesOverrider.fixed(
                                    minY = minIndexValue,
                                    maxY = maxIndexValue
                                )
                            ),
                            model = model,
                            chartScrollSpec = rememberChartScrollSpec(initialScroll = InitialScroll.End),
                            startAxis = rememberStartAxis(),
                            bottomAxis = rememberBottomAxis(valueFormatter = dateAxisFormatter(dates)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CircumferenceCard(
    uiState: BodyUiState,
    onGirthDateSelected: (Long) -> Unit,
    onGirthWaistChanged: (String) -> Unit,
    onGirthChestChanged: (String) -> Unit,
    onSaveGirths: () -> Unit,
    onDeleteGirth: (String, String) -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<BodyGirthEntry?>(null) }
    val unit = if (uiState.useCm) "cm" else "in"

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Circumference", style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = { showDatePicker = true }) { Text(uiState.girthDateKey) }
            OutlinedTextField(
                value = uiState.girthWaistInput,
                onValueChange = onGirthWaistChanged,
                label = { Text("Waist ($unit)") },
                isError = uiState.girthError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = uiState.girthChestInput,
                onValueChange = onGirthChestChanged,
                label = { Text("Chest ($unit)") },
                isError = uiState.girthError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = onSaveGirths,
                    enabled = uiState.girthWaistInput.isNotBlank() || uiState.girthChestInput.isNotBlank()
                ) { Text("Save") }
            }
            uiState.girthError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (uiState.bodyGirths.size >= 2) {
                Text(
                    "Waist red · Chest blue",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                BodyGirthChart(uiState.bodyGirths, uiState.useCm)
            }
            if (uiState.bodyGirths.isNotEmpty()) {
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(if (showHistory) "Hide history" else "Show history (${uiState.bodyGirths.size})")
                }
            }
            if (showHistory) {
                uiState.bodyGirths.asReversed().forEach { entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${entry.dateKey} · ${entry.kind.replaceFirstChar { it.uppercase() }} — " +
                                GirthUnits.format(entry.mm, uiState.useCm),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { pendingDelete = entry }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete measurement")
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateKeys.toUtcMillis(uiState.girthDateKey)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let(onGirthDateSelected)
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = pickerState) }
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete measurement?") },
            text = { Text("Remove the ${entry.kind} measurement from ${entry.dateKey}?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteGirth(entry.dateKey, entry.kind)
                    pendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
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
            if (uiState.bmiTrend.size >= 2) {
                val model = remember(uiState.bmiTrend) {
                    entryModelOf(uiState.bmiTrend.mapIndexed { i, (_, v) -> FloatEntry(i.toFloat(), v.toFloat()) })
                }
                Chart(
                    chart = lineChart(lines = listOf(gradientLineSpec(ROLLING_SERIES_COLOR)),
                        axisValuesOverrider = AxisValuesOverrider.fixed(
                            minY = 10.0f
                        )),
                    model = model,
                    chartScrollSpec = rememberChartScrollSpec(initialScroll = InitialScroll.End),
                    startAxis = rememberStartAxis(),
                    bottomAxis = rememberBottomAxis(
                        valueFormatter = dateAxisFormatter(uiState.bmiTrend.map { it.first })
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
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
    var showEditor by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Height", style = MaterialTheme.typography.titleSmall)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showEditor = !showEditor }
            ) {
                Text(
                    uiState.heightCm?.let { "Your height: ${HeightUnits.formatHeight(it, uiState.useCm)}" }
                        ?: "Add your height",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Edit height",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (showEditor) Row(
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
                Button(onClick = {
                    onSaveHeight()
                    if (heightInputLooksValid(uiState)) showEditor = false
                }) { Text("Save") }
            }
            uiState.heightError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Mirrors BodyViewModel.saveHeight validation so the editor only collapses on a real save. */
private fun heightInputLooksValid(uiState: BodyUiState): Boolean = if (uiState.useCm) {
    val raw = uiState.heightCmInput.trim()
    raw.isEmpty() || raw.toIntOrNull() in 50..272
} else {
    val feetRaw = uiState.heightFeetInput.trim()
    val inchesRaw = uiState.heightInchesInput.trim()
    if (feetRaw.isEmpty() && inchesRaw.isEmpty()) {
        true
    } else {
        feetRaw.toIntOrNull() in 1..8 && (inchesRaw.ifEmpty { "0" }).toIntOrNull() in 0..11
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
            // Portrait phones: full-width stacked fields keep the labels readable.
            OutlinedTextField(
                value = uiState.bpSystolicInput,
                onValueChange = onBpSystolicChanged,
                label = { Text("Systolic") },
                isError = uiState.bpError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = uiState.bpDiastolicInput,
                onValueChange = onBpDiastolicChanged,
                label = { Text("Diastolic") },
                isError = uiState.bpError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = uiState.bpPulseInput,
                onValueChange = onBpPulseChanged,
                label = { Text("Pulse") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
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
            uiState.bpNormalSharePct?.let {
                Text(
                    "$it % of readings below 130/85",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (uiState.bpWeekly.isNotEmpty()) {
                Text("Weekly averages", style = MaterialTheme.typography.titleSmall)
                uiState.bpWeekly.take(8).forEach { w ->
                    val am = if (w.amSystolic != null) "AM ${w.amSystolic}/${w.amDiastolic}" else "AM —"
                    val pm = if (w.pmSystolic != null) "PM ${w.pmSystolic}/${w.pmDiastolic}" else "PM —"
                    Text(
                        "${w.week} · $am · $pm (${w.readings})",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            val pulses = uiState.bloodPressures.filter { it.pulse != null }
            if (pulses.size >= 2) {
                Text(
                    "Pulse",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                val model = remember(pulses) {
                    entryModelOf(pulses.mapIndexed { i, e -> FloatEntry(i.toFloat(), e.pulse!!.toFloat()) })
                }
                Chart(
                    chart = lineChart(lines = listOf(lineSpec(lineColor = ROLLING_SERIES_COLOR))),
                    model = model,
                    chartScrollSpec = rememberChartScrollSpec(initialScroll = InitialScroll.End),
                    startAxis = rememberStartAxis(),
                    bottomAxis = rememberBottomAxis(
                        valueFormatter = dateAxisFormatter(pulses.map { it.dateKey })
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                )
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

    val maxUnitValue = entries.maxOf { it.systolic }.toFloat()

    Chart(
        chart = lineChart(
            lines = listOf(
                lineSpec(lineColor = BP_SYSTOLIC_COLOR),
                lineSpec(lineColor = BP_DIASTOLIC_COLOR)
            ),
            axisValuesOverrider = AxisValuesOverrider.fixed(
                maxY = maxUnitValue,
                minY = 35.0f
            )
        ),
        model = model,
        chartScrollSpec = rememberChartScrollSpec(initialScroll = InitialScroll.End),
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

    var showEditor by remember { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Body weight", style = MaterialTheme.typography.titleSmall)
            // Weight changes rarely: a tappable summary keeps the card calm, the
            // editor appears only on demand.
            val latest = uiState.bodyWeights.lastOrNull()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showEditor = !showEditor }
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        latest?.let { "Your weight: ${WeightUnits.format(it.grams, uiState.useKg)}" }
                            ?: "Add your weight",
                        style = MaterialTheme.typography.titleMedium
                    )
                    latest?.let {
                        Text(
                            it.dateKey,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Edit weight",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = showEditor, enter = expandVertically(), exit = shrinkVertically()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        Button(onClick = {
                            onSaveWeight()
                            // Collapse only when the input will actually save.
                            if (WeightUnits.parseToGrams(uiState.weightInput, uiState.useKg) != null) {
                                showEditor = false
                            }
                        }) { Text("Save") }
                    }
                    uiState.weightInputError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (uiState.bodyWeights.isNotEmpty()) {
                BodyWeightChart(
                    uiState.bodyWeights,
                    uiState.useKg,
                    uiState.weightRollingKg,
                    uiState.weightSlopeKgPerWeek
                )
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
private fun BodyWeightChart(
    entries: List<BodyWeightEntry>,
    useKg: Boolean,
    rollingKg: List<Pair<String, Double>>,
    slopeKgPerWeek: Double?
) {
    val toUnit = { kg: Double -> if (useKg) kg else kg * 1000 / WeightUnits.GRAMS_PER_LB }
    val model = remember(entries, useKg, rollingKg) {
        val raw = entries.mapIndexed { index, entry ->
            FloatEntry(index.toFloat(), toUnit(WeightUnits.gramsToKg(entry.grams)).toFloat())
        }
        val rolledByKey = rollingKg.toMap()
        val rolled = entries.mapIndexedNotNull { index, entry ->
            rolledByKey[entry.dateKey]?.let { FloatEntry(index.toFloat(), toUnit(it).toFloat()) }
        }
        if (rolled.size >= 2) entryModelOf(raw, rolled) else entryModelOf(raw)
    }
    val current = entries.last()
    val min = entries.minBy { it.grams }
    val max = entries.maxBy { it.grams }

    // Calculate raw numeric min/max values in the correct unit for the axis
    val minUnitValue = toUnit(WeightUnits.gramsToKg(min.grams)).toFloat()
    val maxUnitValue = toUnit(WeightUnits.gramsToKg(max.grams)).toFloat()

    val slopeText = slopeKgPerWeek?.let {
        val unit = if (useKg) "kg" else "lb"
        String.format(Locale.US, " · %+.1f %s/week", toUnit(it), unit)
    } ?: ""
    Text(
        "Current ${WeightUnits.format(current.grams, useKg)} · " +
            "Min ${WeightUnits.format(min.grams, useKg)} · " +
            "Max ${WeightUnits.format(max.grams, useKg)}" + slopeText,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall
    )
    Chart(
        chart = lineChart(
            lines = listOf(
                gradientLineSpec(BODY_WEIGHT_SERIES_COLOR),
                lineSpec(lineColor = ROLLING_SERIES_COLOR)
            ),
            axisValuesOverrider = AxisValuesOverrider.fixed(
                maxY = maxUnitValue,
                minY = minUnitValue
            )
        ),
        model = model,
        chartScrollSpec = rememberChartScrollSpec(initialScroll = InitialScroll.End),
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(valueFormatter = dateAxisFormatter(entries.map { it.dateKey })),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}

@Composable
private fun BodyGirthChart(entries: List<BodyGirthEntry>, useCm: Boolean) {
    // One x-slot per date; missing kind on a date simply skips a point on that line.
    val dates = remember(entries) { entries.map { it.dateKey }.distinct() }
    val model = remember(entries, useCm) {
        fun seriesFor(kind: String) = entries
            .filter { it.kind == kind }
            .mapNotNull { e ->
                val x = dates.indexOf(e.dateKey)
                if (x < 0) null else FloatEntry(x.toFloat(), GirthUnits.displayValue(e.mm, useCm).toFloat())
            }
        entryModelOf(seriesFor(BodyGirthRepository.KIND_WAIST), seriesFor(BodyGirthRepository.KIND_CHEST))
    }
    Chart(
        chart = lineChart(
            lines = listOf(gradientLineSpec(GIRTH_WAIST_COLOR), gradientLineSpec(GIRTH_CHEST_COLOR))
        ),
        model = model,
        chartScrollSpec = rememberChartScrollSpec(initialScroll = InitialScroll.End),
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(valueFormatter = dateAxisFormatter(dates)),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}


/** Bottom axis labelled with dates ("12.7."), thinned to at most ~5 labels. */
private fun dateAxisFormatter(dateKeys: List<String>): AxisValueFormatter<AxisPosition.Horizontal.Bottom> {
    val step = ((dateKeys.size + 4) / 5).coerceAtLeast(1)
    return AxisValueFormatter { value, _ ->
        val index = value.toInt()
        val key = dateKeys.getOrNull(index)
        if (key == null || (index % step != 0 && index != dateKeys.lastIndex)) {
            ""
        } else {
            val parts = key.split("-")
            if (parts.size == 3) "${parts[2].trimStart('0')}.${parts[1].trimStart('0')}." else key
        }
    }
}

private fun gradientLineSpec(color: Color) = lineSpec(
    lineColor = color,
    lineBackgroundShader = DynamicShaders.fromBrush(
        Brush.verticalGradient(listOf(color.copy(alpha = 0.4f), Color.Transparent))
    )
)
