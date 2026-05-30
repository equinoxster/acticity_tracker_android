package fi.okko.training_calculator.stats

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.DateRange
import fi.okko.training_calculator.data.HiitMoveStats
import fi.okko.training_calculator.data.HiitWorkoutStats
import fi.okko.training_calculator.data.MoveStats
import fi.okko.training_calculator.data.MoveTrendPoint
import fi.okko.training_calculator.data.WorkoutStats
import fi.okko.training_calculator.ui.common.formatDuration
import com.patrykandpatrick.vico.compose.axis.horizontal.rememberBottomAxis
import com.patrykandpatrick.vico.compose.axis.vertical.rememberStartAxis
import com.patrykandpatrick.vico.compose.chart.Chart
import com.patrykandpatrick.vico.compose.chart.line.lineChart
import com.patrykandpatrick.vico.compose.chart.line.lineSpec
import com.patrykandpatrick.vico.core.entry.FloatEntry
import com.patrykandpatrick.vico.core.entry.entryModelOf
import java.util.Locale

private val REPS_SERIES_COLOR = Color(0xFF1E88E5)
private val SET_SERIES_COLOR = Color(0xFF43A047)
private val WEIGHT_SERIES_COLOR = Color(0xFFE53935)

@Composable
fun StatsScreen(
    uiState: StatsUiState,
    onRefresh: () -> Unit,
    onDateRangeChanged: (DateRange) -> Unit,
    onTabSelected: (StatsTab) -> Unit,
    onMoveSelected: (Long) -> Unit,
    onHiitMoveSelected: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Statistics", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onRefresh) {
                Text("Refresh")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        DateRangeSelector(
            selectedDateRange = uiState.selectedDateRange,
            onDateRangeChanged = onDateRangeChanged
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.isLoading) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
            return@Column
        }

        if (uiState.workoutStats == null && uiState.moveStats.isEmpty() && uiState.hiitStats == null && uiState.hiitMoveStats.isEmpty()) {
            Text("No statistics available yet.")
            return@Column
        }

        val tabs = listOf(StatsTab.WORKOUTS, StatsTab.MOVES, StatsTab.HIIT)
        val selectedTabIndex = tabs.indexOf(uiState.selectedTab).coerceAtLeast(0)
        PrimaryTabRow(selectedTabIndex = selectedTabIndex) {
            tabs.forEachIndexed { index, tab ->
                Tab(
                    selected = index == selectedTabIndex,
                    onClick = { onTabSelected(tab) },
                    text = {
                        Text(
                            when (tab) {
                                StatsTab.WORKOUTS -> "Workouts"
                                StatsTab.MOVES -> "Moves"
                                StatsTab.HIIT -> "HIIT"
                            }
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(modifier = Modifier.fillMaxSize()) {
            when (uiState.selectedTab) {
                StatsTab.WORKOUTS -> WorkoutTabContent(uiState = uiState)
                StatsTab.MOVES -> MovesTabContent(
                    uiState = uiState,
                    onMoveSelected = onMoveSelected
                )
                StatsTab.HIIT -> HiitTabContent(
                    uiState = uiState,
                    onHiitMoveSelected = onHiitMoveSelected
                )
            }
        }
    }
}

@Composable
private fun WorkoutTabContent(uiState: StatsUiState) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.workoutStats != null) {
            item {
                WorkoutStatsCard(stats = uiState.workoutStats, selectedDateRange = uiState.selectedDateRange)
            }
            item {
                WorkoutStructureCard(stats = uiState.workoutStats, selectedDateRange = uiState.selectedDateRange)
            }
            item {
                ActivityStatsCard(stats = uiState.workoutStats, selectedDateRange = uiState.selectedDateRange)
            }
        } else {
            item {
                Text("No workout statistics available for this date range.")
            }
        }

        if (uiState.moveStats.isNotEmpty()) {
            item {
                TopVolumeMovesCard(moveStats = uiState.moveStats, selectedDateRange = uiState.selectedDateRange)
            }
        }
    }
}

@Composable
private fun MovesTabContent(
    uiState: StatsUiState,
    onMoveSelected: (Long) -> Unit
) {
    val selectedStat = uiState.moveStats.firstOrNull { it.moveId == uiState.selectedMoveId }
        ?: uiState.moveStats.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.moveStats.isEmpty()) {
            item {
                Text("No move statistics available for this date range.")
            }
            return@LazyColumn
        }

        item {
            MoveSelector(
                moveStats = uiState.moveStats,
                selectedMoveId = selectedStat?.moveId,
                onMoveSelected = onMoveSelected
            )
        }

        uiState.moveSelectionMessage?.let { message ->
            item {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (selectedStat != null) {
            item {
                MoveStatCard(
                    stat = selectedStat,
                    trendPoints = uiState.trendPointsByMove[selectedStat.moveId].orEmpty()
                )
            }
        }
    }
}

@Composable
private fun HiitTabContent(
    uiState: StatsUiState,
    onHiitMoveSelected: (Long) -> Unit
) {
    val selectedStat = uiState.hiitMoveStats.firstOrNull { it.moveId == uiState.selectedHiitMoveId }
        ?: uiState.hiitMoveStats.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.hiitStats == null && uiState.hiitMoveStats.isEmpty()) {
            item {
                Text("No HIIT statistics available for this date range.")
            }
            return@LazyColumn
        }

        if (uiState.hiitStats != null) {
            item {
                HiitStatsCard(stats = uiState.hiitStats, selectedDateRange = uiState.selectedDateRange)
            }
        }

        if (uiState.hiitMoveStats.isNotEmpty()) {
            item {
                HiitMoveSelector(
                    moveStats = uiState.hiitMoveStats,
                    selectedMoveId = selectedStat?.moveId,
                    onMoveSelected = onHiitMoveSelected
                )
            }
        }

        uiState.hiitSelectionMessage?.let { message ->
            item {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (selectedStat != null) {
            item {
                HiitMoveStatCard(stat = selectedStat)
            }
        }
    }
}

@Composable
private fun MoveSelector(
    moveStats: List<MoveStats>,
    selectedMoveId: Long?,
    onMoveSelected: (Long) -> Unit
) {
    val selectedName = moveStats.firstOrNull { it.moveId == selectedMoveId }?.moveName ?: "Select move"
    var expanded by remember { mutableStateOf(false) }

    Box {
        Button(onClick = { expanded = true }) {
            Text(selectedName)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            moveStats.forEach { move ->
                DropdownMenuItem(
                    text = { Text(move.moveName) },
                    onClick = {
                        expanded = false
                        onMoveSelected(move.moveId)
                    }
                )
            }
        }
    }
}

@Composable
private fun HiitMoveSelector(
    moveStats: List<HiitMoveStats>,
    selectedMoveId: Long?,
    onMoveSelected: (Long) -> Unit
) {
    val selectedName = moveStats.firstOrNull { it.moveId == selectedMoveId }?.moveName ?: "Select HIIT move"
    var expanded by remember { mutableStateOf(false) }

    Box {
        Button(onClick = { expanded = true }) {
            Text(selectedName)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            moveStats.forEach { move ->
                DropdownMenuItem(
                    text = { Text(move.moveName) },
                    onClick = {
                        expanded = false
                        onMoveSelected(move.moveId)
                    }
                )
            }
        }
    }
}

@Composable
private fun DateRangeSelector(
    selectedDateRange: DateRange,
    onDateRangeChanged: (DateRange) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateRange.entries.forEach { range ->
            val selected = range == selectedDateRange
            TextButton(onClick = { onDateRangeChanged(range) }) {
                Text(
                    range.label,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun WorkoutStatsCard(stats: WorkoutStats, selectedDateRange: DateRange) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Workout Statistics", fontWeight = FontWeight.SemiBold)
            Text("Showing: ${selectedDateRange.label}", style = MaterialTheme.typography.bodySmall)
            Text("Total workouts: ${stats.totalWorkouts}")
            Text("Avg duration: ${formatDuration(stats.avgDurationSeconds)}")
            Text("Max duration: ${formatDuration(stats.maxDurationSeconds)}")
            Text(
                "Avg weight per workout: ${stats.avgWeightPerWorkout?.let { formatWeight(it) } ?: "No weighted entries"}"
            )
            Text(
                "Max weight per workout: ${stats.maxWeightPerWorkout?.let { formatWeight(it) } ?: "No weighted entries"}"
            )

            if (stats.avgComposition != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text("Average workout composition:", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Upper: ${String.format(Locale.US, "%.0f%%", stats.avgComposition.upperPercentage)}", style = MaterialTheme.typography.labelSmall)
                    Text("Lower: ${String.format(Locale.US, "%.0f%%", stats.avgComposition.lowerPercentage)}", style = MaterialTheme.typography.labelSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Legs: ${String.format(Locale.US, "%.0f%%", stats.avgComposition.legsPercentage)}", style = MaterialTheme.typography.labelSmall)
                    Text("Push: ${String.format(Locale.US, "%.0f%%", stats.avgComposition.pushPercentage)}", style = MaterialTheme.typography.labelSmall)
                    Text("Pull: ${String.format(Locale.US, "%.0f%%", stats.avgComposition.pullPercentage)}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun HiitStatsCard(stats: HiitWorkoutStats, selectedDateRange: DateRange) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("HIIT Statistics", fontWeight = FontWeight.SemiBold)
            Text("Showing: ${selectedDateRange.label}", style = MaterialTheme.typography.bodySmall)
            Text("Total HIIT workouts: ${stats.totalWorkouts}")
            Text("Avg duration: ${formatDuration(stats.avgDurationSeconds)}")
            Text("Max duration: ${formatDuration(stats.maxDurationSeconds)}")
            Text("Avg rounds per workout: ${String.format(Locale.US, "%.2f", stats.avgRoundCount)}")
            Text("Rounds range: ${stats.minRoundCount} - ${stats.maxRoundCount}")
            Text("Avg warmup: ${formatDuration(stats.avgWarmupSeconds.toLong())}")
            Text("Avg cooldown: ${formatDuration(stats.avgCooldownSeconds.toLong())}")
            Text("Total activity time: ${formatDuration(stats.totalActivitySeconds)}")
            Text("Total rest time: ${formatDuration(stats.totalRestSeconds)}")
            Text("Days since last HIIT workout: ${formatDaysAgo(stats.daysSinceLastWorkout)}")
            Text("Average gap between HIIT workouts: ${stats.avgDaysBetweenWorkouts?.let { String.format(Locale.US, "%.1f days", it) } ?: "Not enough data"}")
        }
    }
}

@Composable
private fun WorkoutStructureCard(stats: WorkoutStats, selectedDateRange: DateRange) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Workout Structure", fontWeight = FontWeight.SemiBold)
            Text("Range: ${selectedDateRange.label}", style = MaterialTheme.typography.bodySmall)
            Text("Avg workout moves per workout: ${String.format(Locale.US, "%.2f", stats.avgWorkoutMovesPerWorkout)}")
            Text("Workout moves range: ${stats.minWorkoutMovesPerWorkout} - ${stats.maxWorkoutMovesPerWorkout}")
            Text("Avg move sets per workout: ${String.format(Locale.US, "%.2f", stats.avgMoveSetsPerWorkout)}")
            Text("Move sets range: ${stats.minMoveSetsPerWorkout} - ${stats.maxMoveSetsPerWorkout}")
            Text("Avg unique moves per workout: ${String.format(Locale.US, "%.2f", stats.avgUniqueMoves)}")
            Text("Move variety range: ${stats.minUniqueMoves} - ${stats.maxUniqueMoves}")
        }
    }
}

@Composable
private fun HiitMoveStatCard(stat: HiitMoveStats) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(stat.moveName, fontWeight = FontWeight.SemiBold)
            Text("Used in HIIT workouts: ${stat.totalWorkoutUses}")
            Text("Work phases: ${stat.totalWorkPhases}")
            Text("Total work time: ${formatDuration(stat.totalWorkSeconds.toLong())}")
            Text("Total rest time: ${formatDuration(stat.totalRestSeconds.toLong())}")
        }
    }
}

@Composable
private fun ActivityStatsCard(stats: WorkoutStats, selectedDateRange: DateRange) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Activity & Volume", fontWeight = FontWeight.SemiBold)
            Text("Range: ${selectedDateRange.label}", style = MaterialTheme.typography.bodySmall)
            Text("Completed workouts: ${stats.totalWorkouts}")
            Text("Average gap between workouts: ${stats.avgDaysBetweenWorkouts?.let { String.format(Locale.US, "%.1f days", it) } ?: "Not enough data"}")
            Text("Days since last workout: ${formatDaysAgo(stats.daysSinceLastWorkout)}")
            Text("Total training volume: ${formatVolume(stats.totalTrainingVolume)}")
            Text("Avg training volume per workout: ${formatVolume(stats.avgTrainingVolumePerWorkout)}")
        }
    }
}

@Composable
private fun TopVolumeMovesCard(moveStats: List<MoveStats>, selectedDateRange: DateRange) {
    val topMoves = remember(moveStats) {
        moveStats.sortedByDescending { it.totalVolume }.take(3)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Top Moves by Volume", fontWeight = FontWeight.SemiBold)
            Text("Range: ${selectedDateRange.label}", style = MaterialTheme.typography.bodySmall)
            topMoves.forEachIndexed { index, stat ->
                Text(
                    "${index + 1}. ${stat.moveName} — ${formatVolume(stat.totalVolume)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun MoveStatCard(
    stat: MoveStats,
    trendPoints: List<MoveTrendPoint>
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(stat.moveName, fontWeight = FontWeight.SemiBold)
            if (stat.moveWeightNote.isNotBlank()) {
                Text(stat.moveWeightNote, style = MaterialTheme.typography.bodySmall)
            }
            Text("Used in workouts: ${stat.usedInWorkoutsCount}")
            Text("Total sets: ${stat.totalSets}")
            Text("Total reps: ${stat.totalReps}")
            Text("Total volume: ${formatVolume(stat.totalVolume)}")
            Text(
                "Heaviest weight: ${stat.heaviestWeight?.let { formatWeight(it) } ?: "No weighted entries"}"
            )
            Text(
                "Max load per set (reps x weight): ${stat.maxLoadPerSet?.let { formatVolume(it) } ?: "No weighted entries"}"
            )
            if (stat.bodyweightEntryCount > 0) {
                Text(
                    "Includes ${stat.bodyweightEntryCount} bodyweight entries (weight 0), excluded from max-load metrics.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (trendPoints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Rep / set # / weight history", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reps", color = REPS_SERIES_COLOR, style = MaterialTheme.typography.labelSmall)
                    Text("Set #", color = SET_SERIES_COLOR, style = MaterialTheme.typography.labelSmall)
                    Text("Weight", color = WEIGHT_SERIES_COLOR, style = MaterialTheme.typography.labelSmall)
                }
                MoveTrendChart(points = trendPoints)
            }
        }
    }
}

@Composable
private fun MoveTrendChart(points: List<MoveTrendPoint>) {
    val repsSeries = remember(points) {
        points.mapIndexed { index, point -> FloatEntry(index.toFloat(), point.reps.toFloat()) }
    }
    val setSeries = remember(points) {
        points.mapIndexed { index, point -> FloatEntry(index.toFloat(), point.setNo.toFloat()) }
    }
    val weightSeries = remember(points) {
        points.mapIndexed { index, point -> FloatEntry(index.toFloat(), point.weight.toFloat()) }
    }
    val chartModel = remember(repsSeries, setSeries, weightSeries) {
        entryModelOf(repsSeries, setSeries, weightSeries)
    }

    Chart(
        chart = lineChart(
            lines = listOf(
                lineSpec(lineColor = REPS_SERIES_COLOR),
                lineSpec(lineColor = SET_SERIES_COLOR),
                lineSpec(lineColor = WEIGHT_SERIES_COLOR)
            )
        ),
        model = chartModel,
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}

private fun formatWeight(value: Double): String = String.format(Locale.US, "%.2f kg", value)

private fun formatVolume(value: Double): String = String.format(Locale.US, "%.1f kg", value)

private fun formatDaysAgo(days: Int?): String = when (days) {
    null -> "Unknown"
    0 -> "Today"
    1 -> "1 day ago"
    else -> "$days days ago"
}



