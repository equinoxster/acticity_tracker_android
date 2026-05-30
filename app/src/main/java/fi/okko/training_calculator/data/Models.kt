package fi.okko.training_calculator.data

enum class MovementHeight {
    UPPER, LOWER
}

enum class MovementGroup {
    LEGS, PUSH, PULL
}

enum class DateRange(val label: String, val daysBack: Long?) {
    ALL_TIME("All time", null),
    LAST_30_DAYS("Last 30 days", 30L),
    LAST_90_DAYS("Last 90 days", 90L);

    fun startMillis(nowMillis: Long): Long? {
        val days = daysBack ?: return null
        return nowMillis - days * DAY_MILLIS
    }

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    }
}

data class MoveComposition(
    val upperPercentage: Double,
    val lowerPercentage: Double,
    val legsPercentage: Double,
    val pushPercentage: Double,
    val pullPercentage: Double
)

data class MoveItem(
    val id: Long,
    val name: String,
    val isEnabled: Boolean,
    val isUsed: Boolean,
    val movementHeight: MovementHeight = MovementHeight.LOWER,
    val movementGroup: MovementGroup = MovementGroup.LEGS
)

data class WorkoutSummary(
    val id: Long,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val durationSeconds: Long,
    val moveCount: Int,
    val setCount: Int,
    val composition: MoveComposition? = null
)

data class WorkoutEntryItem(
    val moveIdx: Int,
    val setNo: Int,
    val moveId: Long,
    val moveName: String,
    val reps: Int,
    val weight: Double,
    val performedAtMillis: Long
)

data class WorkoutTemplateEntry(
    val moveIdx: Int,
    val setNo: Int,
    val moveId: Long,
    val moveName: String,
    val reps: Int,
    val weight: Double
)

data class WorkoutTemplate(
    val id: Long,
    val name: String,
    val createdAtMillis: Long
)

data class WorkoutTemplateItem(
    val template: WorkoutTemplate,
    val entries: List<WorkoutTemplateEntry>
)

sealed interface TemplateUpsertResult {
    data class Saved(val templateId: Long) : TemplateUpsertResult
    data class NameConflict(val conflictingTemplateId: Long, val conflictingTemplateName: String) : TemplateUpsertResult
    data object EmptyName : TemplateUpsertResult
    data object EmptyEntries : TemplateUpsertResult
    data object NotFound : TemplateUpsertResult
    data object Failed : TemplateUpsertResult
}

data class MoveStats(
    val moveId: Long,
    val moveName: String,
    val usedInWorkoutsCount: Int,
    val totalSets: Int,
    val totalReps: Int,
    val heaviestWeight: Double?,
    val maxLoadPerSet: Double?,
    val bodyweightEntryCount: Int,
    val totalVolume: Double
)

data class MoveTrendPoint(
    val moveId: Long,
    val performedAtMillis: Long,
    val moveIdx: Int,
    val setNo: Int,
    val reps: Int,
    val weight: Double
)

data class LastEntryInfo(
    val moveId: Long,
    val weight: Double,
    val setId: Long
)

sealed interface MoveSaveResult {
    data object Saved : MoveSaveResult
    data object EmptyName : MoveSaveResult
    data object DuplicateName : MoveSaveResult
}

sealed interface MoveDeleteResult {
    data object Deleted : MoveDeleteResult
    data object UsedCannotDelete : MoveDeleteResult
    data object NotFound : MoveDeleteResult
}

data class WorkoutStats(
    val totalWorkouts: Int,
    val avgDurationSeconds: Long,
    val maxDurationSeconds: Long,
    val avgWeightPerWorkout: Double?,
    val maxWeightPerWorkout: Double?,
    val avgWorkoutMovesPerWorkout: Double,
    val maxWorkoutMovesPerWorkout: Int,
    val minWorkoutMovesPerWorkout: Int,
    val avgMoveSetsPerWorkout: Double,
    val maxMoveSetsPerWorkout: Int,
    val minMoveSetsPerWorkout: Int,
    val avgUniqueMoves: Double,
    val minUniqueMoves: Int,
    val maxUniqueMoves: Int,
    val avgComposition: MoveComposition? = null,
    val totalTrainingVolume: Double,
    val avgTrainingVolumePerWorkout: Double,
    val daysSinceLastWorkout: Int?,
    val avgDaysBetweenWorkouts: Double?
)

