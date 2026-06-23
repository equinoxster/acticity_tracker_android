package fi.okko.training_calculator.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fi.okko.training_calculator.data.DateRange
import fi.okko.training_calculator.data.HiitMoveStats
import fi.okko.training_calculator.data.HiitWorkoutStats
import fi.okko.training_calculator.data.MoveAsymmetry
import fi.okko.training_calculator.data.MoveComposition
import fi.okko.training_calculator.data.MoveSideStats
import fi.okko.training_calculator.data.MoveStats
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.MoveTrendPoint
import fi.okko.training_calculator.data.WorkoutStats
import fi.okko.training_calculator.ui.common.formatDuration
import fi.okko.training_calculator.ui.common.formatSetDuration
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
        DateRangeSelector(
            selectedDateRange = uiState.selectedDateRange,
            onDateRangeChanged = onDateRangeChanged
        )

        Spacer(modifier = Modifier.height(12.dp))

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
            EmptyHint("No statistics available yet. Finish a workout to see your numbers here.")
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

        Spacer(modifier = Modifier.height(12.dp))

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeSelector(
    selectedDateRange: DateRange,
    onDateRangeChanged: (DateRange) -> Unit
) {
    val ranges = DateRange.entries
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        ranges.forEachIndexed { index, range ->
            SegmentedButton(
                selected = range == selectedDateRange,
                onClick = { onDateRangeChanged(range) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = ranges.size)
            ) {
                Text(range.label)
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 24.dp)
    )
}

// ---------- Generic building blocks ----------

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun RowScope.StatTile(value: String, label: String) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StatTileRow(vararg tiles: Pair<String, String>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tiles.forEach { (value, label) ->
            StatTile(value = value, label = label)
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun PercentBar(label: String, percentage: Double, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp).widthIn(min = 36.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = (percentage / 100.0).toFloat().coerceIn(0f, 1f))
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(color)
            )
        }
        Text(
            String.format(Locale.US, "%.0f%%", percentage),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp).widthIn(min = 32.dp)
        )
    }
}

// ---------- Workouts tab ----------

@Composable
private fun WorkoutTabContent(uiState: StatsUiState) {
    val stats = uiState.workoutStats
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (stats == null) {
            item {
                EmptyHint("No workout statistics available for this date range.")
            }
            return@LazyColumn
        }

        item {
            SectionCard(title = "Overview") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTileRow(
                        "${stats.totalWorkouts}" to "Workouts",
                        (stats.workoutsPerWeek?.let { String.format(Locale.US, "%.1f", it) } ?: "—") to "Per week"
                    )
                    StatTileRow(
                        formatDuration(stats.totalDurationSeconds) to "Total time",
                        formatVolume(stats.totalTrainingVolume) to "Total volume"
                    )
                    StatTileRow(
                        "${stats.totalSets}" to "Total sets",
                        "${stats.totalReps}" to "Total reps"
                    )
                }
            }
        }

        item {
            SectionCard(title = "Per workout") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatRow("Avg duration", formatDuration(stats.avgDurationSeconds))
                    StatRow("Longest workout", formatDuration(stats.maxDurationSeconds))
                    StatRow("Avg volume", formatVolume(stats.avgTrainingVolumePerWorkout))
                    StatRow(
                        "Sets per workout",
                        String.format(Locale.US, "%.1f (%d–%d)", stats.avgMoveSetsPerWorkout, stats.minMoveSetsPerWorkout, stats.maxMoveSetsPerWorkout)
                    )
                    StatRow(
                        "Moves per workout",
                        String.format(Locale.US, "%.1f (%d–%d)", stats.avgWorkoutMovesPerWorkout, stats.minWorkoutMovesPerWorkout, stats.maxWorkoutMovesPerWorkout)
                    )
                    StatRow(
                        "Unique moves",
                        String.format(Locale.US, "%.1f (%d–%d)", stats.avgUniqueMoves, stats.minUniqueMoves, stats.maxUniqueMoves)
                    )
                    StatRow("Avg set weight", stats.avgWeightPerWorkout?.let { formatWeight(it) } ?: "—")
                    StatRow("Heaviest set", stats.maxWeightPerWorkout?.let { formatWeight(it) } ?: "—")
                }
            }
        }

        item {
            SectionCard(title = "Consistency") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatRow("Last workout", formatDaysAgo(stats.daysSinceLastWorkout))
                    StatRow(
                        "Avg gap between workouts",
                        stats.avgDaysBetweenWorkouts?.let { String.format(Locale.US, "%.1f days", it) } ?: "Not enough data"
                    )
                }
            }
        }

        if (stats.avgComposition != null) {
            item {
                CompositionCard(composition = stats.avgComposition)
            }
        }

        if (uiState.moveStats.isNotEmpty()) {
            item {
                TopVolumeMovesCard(moveStats = uiState.moveStats)
            }
        }
    }
}

@Composable
private fun CompositionCard(composition: MoveComposition) {
    SectionCard(title = "Average workout composition") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PercentBar("Upper", composition.upperPercentage, MaterialTheme.colorScheme.primary)
            PercentBar("Lower", composition.lowerPercentage, MaterialTheme.colorScheme.tertiary)
            PercentBar("Core", composition.corePercentage, MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.height(4.dp))
            PercentBar("Legs", composition.legsPercentage, MaterialTheme.colorScheme.secondary)
            PercentBar("Push", composition.pushPercentage, MaterialTheme.colorScheme.primary)
            PercentBar("Pull", composition.pullPercentage, MaterialTheme.colorScheme.tertiary)
        }
    }
}

@Composable
private fun TopVolumeMovesCard(moveStats: List<MoveStats>) {
    val topMoves = remember(moveStats) {
        moveStats.sortedByDescending { it.totalVolume }.take(5)
    }

    SectionCard(title = "Top moves by volume") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            topMoves.forEachIndexed { index, stat ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        stat.moveName,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        formatVolume(stat.totalVolume),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// ---------- Moves tab ----------

@Composable
private fun MovesTabContent(
    uiState: StatsUiState,
    onMoveSelected: (Long) -> Unit
) {
    val selectedStat = uiState.moveStats.firstOrNull { it.moveId == uiState.selectedMoveId }
        ?: uiState.moveStats.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.moveStats.isEmpty()) {
            item {
                EmptyHint("No move statistics available for this date range.")
            }
            return@LazyColumn
        }

        item {
            StatsMovePicker(
                label = "Move",
                names = uiState.moveStats.map { it.moveId to it.moveName },
                selectedId = selectedStat?.moveId,
                onSelect = onMoveSelected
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

        if (uiState.asymmetries.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Left / Right balance",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    uiState.asymmetries.forEach { AsymmetryCard(it) }
                }
            }
        }
    }
}

@Composable
private fun AsymmetryCard(a: MoveAsymmetry) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(a.moveName, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                AsymmetrySideColumn("Left", a.left)
                AsymmetrySideColumn("Right", a.right)
            }
            Spacer(modifier = Modifier.height(6.dp))
            val summary = when {
                a.imbalancePercent == null -> "Not enough data"
                a.strongerSide == null -> "Balanced"
                else -> "${a.strongerSide.name.lowercase().replaceFirstChar { it.uppercase() }} ${"%.0f".format(a.imbalancePercent)}% stronger"
            }
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun AsymmetrySideColumn(label: String, s: MoveSideStats) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text("${s.totalSets} sets · ${s.totalReps} reps")
        Text(
            s.heaviestWeight?.let { "best ${formatWeight(it)} kg" } ?: "bodyweight",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MoveStatCard(
    stat: MoveStats,
    trendPoints: List<MoveTrendPoint>
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                stat.moveName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (stat.moveWeightNote.isNotBlank()) {
                Text(
                    stat.moveWeightNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (stat.trackingMode == TrackingMode.TIME) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "Personal records",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatTile(
                        value = formatSetDuration(stat.totalDurationSeconds ?: 0),
                        label = "Total time"
                    )
                    StatTile(
                        value = formatSetDuration(stat.longestHoldSeconds ?: 0),
                        label = "Longest hold"
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatRow("Used in workouts", "${stat.usedInWorkoutsCount}")
                    StatRow("Total sets", "${stat.totalSets}")
                }
            } else {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "Personal records",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatTile(
                        value = stat.heaviestWeight?.let { formatWeight(it) } ?: "—",
                        label = "Heaviest set"
                    )
                    StatTile(
                        value = stat.bestEstimatedOneRepMax?.let { formatWeight(it) } ?: "—",
                        label = "Est. 1RM"
                    )
                    StatTile(
                        value = stat.maxLoadPerSet?.let { formatVolume(it) } ?: "—",
                        label = "Best set volume"
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatRow("Used in workouts", "${stat.usedInWorkoutsCount}")
                    StatRow("Total sets", "${stat.totalSets}")
                    StatRow("Total reps", "${stat.totalReps}")
                    if (stat.totalSets > 0) {
                        StatRow(
                            "Avg reps per set",
                            String.format(Locale.US, "%.1f", stat.totalReps.toDouble() / stat.totalSets)
                        )
                    }
                    StatRow("Total volume", formatVolume(stat.totalVolume))
                }

                if (stat.bodyweightEntryCount > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Includes ${stat.bodyweightEntryCount} bodyweight sets (weight 0), excluded from weight-based records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (trendPoints.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        "History per set",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
}

// ---------- HIIT tab ----------

@Composable
private fun HiitTabContent(
    uiState: StatsUiState,
    onHiitMoveSelected: (Long) -> Unit
) {
    val selectedStat = uiState.hiitMoveStats.firstOrNull { it.moveId == uiState.selectedHiitMoveId }
        ?: uiState.hiitMoveStats.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.hiitStats == null && uiState.hiitMoveStats.isEmpty()) {
            item {
                EmptyHint("No HIIT statistics available for this date range.")
            }
            return@LazyColumn
        }

        val stats = uiState.hiitStats
        if (stats != null) {
            item {
                SectionCard(title = "Overview") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTileRow(
                            "${stats.totalWorkouts}" to "HIIT workouts",
                            formatDuration(stats.totalActivitySeconds + stats.totalRestSeconds) to "Total time"
                        )
                        StatTileRow(
                            formatDuration(stats.totalActivitySeconds) to "Work time",
                            formatWorkRestRatio(stats.totalActivitySeconds, stats.totalRestSeconds) to "Work : rest"
                        )
                    }
                }
            }
            item {
                SectionCard(title = "Per workout") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatRow("Avg duration", formatDuration(stats.avgDurationSeconds))
                        StatRow("Longest workout", formatDuration(stats.maxDurationSeconds))
                        StatRow(
                            "Rounds",
                            String.format(Locale.US, "%.1f (%d–%d)", stats.avgRoundCount, stats.minRoundCount, stats.maxRoundCount)
                        )
                        StatRow("Avg warmup", formatDuration(stats.avgWarmupSeconds.toLong()))
                        StatRow("Avg cooldown", formatDuration(stats.avgCooldownSeconds.toLong()))
                    }
                }
            }
            item {
                SectionCard(title = "Consistency") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatRow("Last HIIT workout", formatDaysAgo(stats.daysSinceLastWorkout))
                        StatRow(
                            "Avg gap between workouts",
                            stats.avgDaysBetweenWorkouts?.let { String.format(Locale.US, "%.1f days", it) } ?: "Not enough data"
                        )
                    }
                }
            }
        }

        if (uiState.hiitMoveStats.isNotEmpty()) {
            item {
                StatsMovePicker(
                    label = "HIIT move",
                    names = uiState.hiitMoveStats.map { it.moveId to it.moveName },
                    selectedId = selectedStat?.moveId,
                    onSelect = onHiitMoveSelected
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
private fun HiitMoveStatCard(stat: HiitMoveStats) {
    SectionCard(title = stat.moveName) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTileRow(
                "${stat.totalWorkPhases}" to "Work phases",
                formatDuration(stat.totalWorkSeconds.toLong()) to "Total work time"
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatRow("Used in HIIT workouts", "${stat.totalWorkoutUses}")
                StatRow("Total rest time", formatDuration(stat.totalRestSeconds.toLong()))
                StatRow(
                    "Work : rest",
                    formatWorkRestRatio(stat.totalWorkSeconds.toLong(), stat.totalRestSeconds.toLong())
                )
            }
        }
    }
}

// ---------- Shared pickers and chart ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsMovePicker(
    label: String,
    names: List<Pair<Long, String>>,
    selectedId: Long?,
    onSelect: (Long) -> Unit
) {
    val selectedName = names.firstOrNull { it.first == selectedId }?.second ?: ""
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (names.isNotEmpty()) expanded = it }
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            enabled = names.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = names.isNotEmpty())
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            names.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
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

// ---------- Formatting ----------

private fun formatWeight(value: Double): String {
    return if (value % 1.0 == 0.0) {
        String.format(Locale.US, "%.0f kg", value)
    } else {
        String.format(Locale.US, "%.1f kg", value)
    }
}

private fun formatVolume(value: Double): String {
    return if (value >= 10_000) {
        String.format(Locale.US, "%.1f t", value / 1000.0)
    } else {
        String.format(Locale.US, "%,.0f kg", value)
    }
}

private fun formatWorkRestRatio(workSeconds: Long, restSeconds: Long): String {
    if (restSeconds <= 0) return if (workSeconds > 0) "All work" else "—"
    return String.format(Locale.US, "%.1f : 1", workSeconds.toDouble() / restSeconds)
}

private fun formatDaysAgo(days: Int?): String = when (days) {
    null -> "Unknown"
    0 -> "Today"
    1 -> "1 day ago"
    else -> "$days days ago"
}
