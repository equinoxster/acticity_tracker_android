package fi.okko.training_calculator.data

data class MoveItem(
    val id: Long,
    val name: String,
    val isEnabled: Boolean,
    val isUsed: Boolean
)

data class WorkoutSummary(
    val id: Long,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val durationSeconds: Long,
    val setCount: Int,
    val entryCount: Int
)

data class WorkoutEntryItem(
    val setIndex: Int,
    val moveId: Long,
    val moveName: String,
    val reps: Int,
    val weight: Double,
    val performedAtMillis: Long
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

