package fi.okko.training_calculator.data

data class RemoteWorkoutEntry(
    val moveName: String,
    val moveIdx: Int,
    val setNo: Int,
    val reps: Int,
    val weight: Double,
    val performedAt: Long,
    val side: String = "BOTH",
    val durationSeconds: Int = 0
)

data class RemoteHiitPhase(
    val phaseIndex: Int,
    val phaseType: String,
    val roundIndex: Int?,
    val moveName: String?,
    val durationSeconds: Int
)

data class RemoteTemplateEntry(
    val moveName: String,
    val moveIdx: Int,
    val setNo: Int,
    val reps: Int,
    val weight: Double,
    val durationSeconds: Int = 0
)

data class RemoteHiitRound(
    val roundIndex: Int,
    val moveName: String,
    val activitySeconds: Int,
    val restSeconds: Int
)

