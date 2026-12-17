package fi.okko.training_calculator.data

enum class MovementHeight {
    UPPER, LOWER, CORE
}

enum class MovementGroup {
    LEGS, PUSH, PULL
}

enum class Laterality { BILATERAL, UNILATERAL }

enum class MoveSide { BOTH, LEFT, RIGHT }

enum class TrackingMode { WEIGHT, TIME }

enum class WorkoutMode {
    STANDARD,
    HIIT,
    RUN
}

enum class HiitPhaseType {
    WARMUP,
    WORK,
    REST,
    COOLDOWN
}

enum class DateRange(val label: String, val daysBack: Long?) {
    ALL_TIME("All time", null),
    LAST_30_DAYS("Last 30 days", 30L),
    LAST_90_DAYS("Last 90 days", 90L);

    fun startMillis(nowMillis: Long): Long? {
        val days = daysBack ?: return null
        return nowMillis - days * RegimeSchedule.DAY_MILLIS
    }
}

data class MoveComposition(
    val upperPercentage: Double,
    val lowerPercentage: Double,
    val corePercentage: Double,
    val legsPercentage: Double,
    val pushPercentage: Double,
    val pullPercentage: Double
)

data class MoveItem(
    val id: Long,
    val name: String,
    val isEnabled: Boolean,
    val isUsed: Boolean,
    val weightNote: String = "",
    val movementHeight: MovementHeight = MovementHeight.LOWER,
    val movementGroup: MovementGroup = MovementGroup.LEGS,
    val laterality: Laterality = Laterality.BILATERAL,
    val trackingMode: TrackingMode = TrackingMode.WEIGHT,
    val updatedAtMillis: Long = 0,
    val youtubeUrl: String? = null
)

data class WorkoutSummary(
    val id: Long,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val durationSeconds: Long,
    val moveCount: Int,
    val setCount: Int,
    val composition: MoveComposition? = null,
    val updatedAtMillis: Long = 0,
    val avgHeartRateBpm: Int? = null,
    val maxHeartRateBpm: Int? = null
)

data class WorkoutEntryItem(
    val entryId: Long = 0,
    val moveIdx: Int,
    val setNo: Int,
    val moveId: Long,
    val moveName: String,
    val moveWeightNote: String = "",
    val reps: Int,
    val weight: Double,
    val performedAtMillis: Long,
    val side: MoveSide = MoveSide.BOTH,
    val durationSeconds: Int = 0,
    val trackingMode: TrackingMode = TrackingMode.WEIGHT,
    val isSkipped: Boolean = false
)

data class WorkoutTemplateEntry(
    val moveIdx: Int,
    val setNo: Int,
    val moveId: Long,
    val moveName: String,
    val reps: Int,
    val weight: Double,
    val durationSeconds: Int = 0
)

data class WorkoutTemplate(
    val id: Long,
    val name: String,
    val isHidden: Boolean = false,
    val cloneOwnerActiveRegimeId: Long? = null,
    val sourceTemplateId: Long? = null,
    val isRegimeClone: Boolean = false,
    val createdAtMillis: Long,
    val updatedAtMillis: Long = 0
)

data class WorkoutTemplateItem(
    val template: WorkoutTemplate,
    val entries: List<WorkoutTemplateEntry>
)

/** A move swapped out mid-workout, pending the "keep it in the regime?" question at save time. */
data class PendingMoveSubstitution(
    val fromMoveId: Long,
    val fromMoveName: String,
    val toMoveId: Long,
    val toMoveName: String
)

data class RegimeTemplateWeightUpdatePrompt(
    val templateId: Long,
    val moveId: Long,
    val moveName: String,
    val suggestedWeight: Double
)

data class HiitTemplateRound(
    val roundIndex: Int,
    val moveId: Long,
    val moveName: String,
    val activitySeconds: Int,
    val restSeconds: Int
)

data class HiitTemplate(
    val id: Long,
    val name: String,
    val warmupSeconds: Int,
    val cooldownSeconds: Int,
    val createdAtMillis: Long,
    val updatedAtMillis: Long = 0
)

data class HiitTemplateItem(
    val template: HiitTemplate,
    val rounds: List<HiitTemplateRound>
)

sealed interface HiitTemplateUpsertResult {
    data class Saved(val templateId: Long) : HiitTemplateUpsertResult
    data class NameConflict(val conflictingTemplateId: Long, val conflictingTemplateName: String) : HiitTemplateUpsertResult
    data object EmptyName : HiitTemplateUpsertResult
    data object EmptyRounds : HiitTemplateUpsertResult
    data object NotFound : HiitTemplateUpsertResult
    data object Failed : HiitTemplateUpsertResult
}

data class HiitWorkoutSummary(
    val id: Long,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val durationSeconds: Long,
    val warmupSeconds: Int,
    val cooldownSeconds: Int,
    val roundCount: Int,
    val totalActivitySeconds: Int,
    val totalRestSeconds: Int,
    val templateName: String,
    val updatedAtMillis: Long = 0,
    val avgHeartRateBpm: Int? = null,
    val maxHeartRateBpm: Int? = null
)

data class HiitMoveStats(
    val moveId: Long,
    val moveName: String,
    val totalWorkPhases: Int,
    val totalWorkSeconds: Int,
    val totalRestSeconds: Int,
    val totalWorkoutUses: Int
)

data class HiitWorkoutStats(
    val totalWorkouts: Int,
    val avgDurationSeconds: Long,
    val maxDurationSeconds: Long,
    val avgRoundCount: Double,
    val maxRoundCount: Int,
    val minRoundCount: Int,
    val avgWarmupSeconds: Double,
    val avgCooldownSeconds: Double,
    val totalActivitySeconds: Long,
    val totalRestSeconds: Long,
    val daysSinceLastWorkout: Int?,
    val avgDaysBetweenWorkouts: Double?
)

data class HiitWorkoutPhaseDetail(
    val phaseIndex: Int,
    val phaseType: HiitPhaseType,
    val roundIndex: Int?,
    val moveName: String?,
    val durationSeconds: Int
)

data class HiitWorkoutMoveTrendPoint(
    val moveId: Long,
    val performedAtMillis: Long,
    val roundIndex: Int,
    val activitySeconds: Int,
    val restSeconds: Int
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
    val moveWeightNote: String = "",
    val usedInWorkoutsCount: Int,
    val totalSets: Int,
    val totalReps: Int,
    val heaviestWeight: Double?,
    val maxLoadPerSet: Double?,
    val bodyweightEntryCount: Int,
    val totalVolume: Double,
    val bestEstimatedOneRepMax: Double? = null,
    val trackingMode: TrackingMode = TrackingMode.WEIGHT,
    val totalDurationSeconds: Int? = null,
    val longestHoldSeconds: Int? = null
)

data class MoveSideStats(
    val side: MoveSide,
    val totalSets: Int,
    val totalReps: Int,
    val heaviestWeight: Double?,
    val bestEstimatedOneRepMax: Double?,
    val totalVolume: Double
)

data class MoveAsymmetry(
    val moveId: Long,
    val moveName: String,
    val left: MoveSideStats,
    val right: MoveSideStats,
    val strongerSide: MoveSide?,
    val imbalancePercent: Double?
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
    val setId: Long,
    val durationSeconds: Int = 0
)

data class MoveOverloadHint(
    val avgSets: Double,
    val avgRepsPerSet: Double,
    val avgWeight: Double?   // null when all recorded entries have weight = 0
)

/** Reps × weight performed for one set, used to seed progressive-overload prefill from a prior loop. */
data class LastLoopSet(
    val reps: Int,
    val weight: Double
)

/** Identifies one performed set within a workout: exercise, set number, and side. */
data class LastLoopSetKey(
    val moveId: Long,
    val setNo: Int,
    val side: MoveSide
)

sealed interface MoveSaveResult {
    data object Saved : MoveSaveResult
    data object EmptyName : MoveSaveResult
    data object DuplicateName : MoveSaveResult
    data object TrackingModeLocked : MoveSaveResult
    data object Failed : MoveSaveResult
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
    val avgDaysBetweenWorkouts: Double?,
    val totalDurationSeconds: Long = 0,
    val totalSets: Int = 0,
    val totalReps: Int = 0,
    val workoutsPerWeek: Double? = null
)

// ---- Regime / calendar ----

enum class RegimeSlotKind { STRENGTH, HIIT }
enum class RegimeStatus { ACTIVE, COMPLETED }

data class RegimeSlot(
    val slotIndex: Int,
    val kind: RegimeSlotKind,
    val templateId: Long,
    val gapDays: Int
)

data class RegimeTemplate(
    val id: Long,
    val name: String,
    val totalLoops: Int,
    val loopGapDays: Int,
    val createdAtMillis: Long
)

data class RegimeTemplateItem(
    val template: RegimeTemplate,
    val slots: List<RegimeSlot>
)

/** A slot snapshotted into an active regime. [templateId] is null if the source template was later deleted. */
data class RegimeSlotView(
    val slotIndex: Int,
    val kind: RegimeSlotKind,
    val templateId: Long?,
    val templateName: String,
    val gapDays: Int,
    val sourceTemplateId: Long? = null,
    val sourceTemplateName: String? = null,
    val isRegimeClone: Boolean = false
)

data class ActiveRegime(
    val id: Long,
    val regimeTemplateId: Long?,
    val name: String,
    val totalLoops: Int,
    val loopGapDays: Int,
    val startedAtMillis: Long,
    val currentLoop: Int,
    val currentSlotIndex: Int,
    val currentSlotDueAtMillis: Long,
    val status: RegimeStatus,
    val inProgressKind: RegimeSlotKind?,
    val inProgressLabel: String?,
    val inProgressWorkoutId: Long?,
    val inProgressHiitWorkoutId: Long?,
    val inProgressTemplateId: Long?,
    val slots: List<RegimeSlotView>
)

data class RegimeLogEntry(
    val id: Long,
    val loopNo: Int,
    val slotIndex: Int,
    val fulfilledKind: RegimeSlotKind,
    val workoutId: Long?,
    val hiitWorkoutId: Long?,
    val label: String,
    val completedAtMillis: Long
)

/** A current or upcoming slot with its (possibly projected) due date, for the timeline. */
data class ProjectedSlot(
    val loopNo: Int,
    val slotIndex: Int,
    val kind: RegimeSlotKind,
    val templateName: String,
    val templateId: Long?,
    val launchLabel: String? = null,
    val projectedDueAtMillis: Long
)

data class RegimeTimeline(
    val activeRegime: ActiveRegime,
    val completed: List<RegimeLogEntry>,
    val current: ProjectedSlot?,
    val upcoming: List<ProjectedSlot>
)

sealed interface RegimeTemplateUpsertResult {
    data class Saved(val regimeTemplateId: Long) : RegimeTemplateUpsertResult
    data class NameConflict(val conflictingId: Long, val conflictingName: String) : RegimeTemplateUpsertResult
    data object EmptyName : RegimeTemplateUpsertResult
    data object EmptySlots : RegimeTemplateUpsertResult
    data object NotFound : RegimeTemplateUpsertResult
    data object Failed : RegimeTemplateUpsertResult
}

sealed interface StartRegimeResult {
    data class Started(val activeRegimeId: Long) : StartRegimeResult
    data object AlreadyActive : StartRegimeResult
    data object TemplateNotFound : StartRegimeResult
    data object Failed : StartRegimeResult
}


data class BodyWeightEntry(
    val dateKey: String,
    val grams: Long,
    val updatedAtMillis: Long
)

data class ProgressPhoto(
    val localId: Long,
    val serverId: Long?,
    val takenAtMillis: Long,
    val fileName: String,
    val pendingUpload: Boolean
)
