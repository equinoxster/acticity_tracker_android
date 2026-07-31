package fi.okko.training_calculator.settings

import androidx.core.database.sqlite.transaction
import fi.okko.training_calculator.data.MovementGroup
import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.MovementHeight
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.TrainingDbHelper

class SettingsDataService(private val dbHelper: TrainingDbHelper) {

    private val moveRepository = MoveRepository(dbHelper)

    fun clearTrainingData(): Result<Unit> = runCatching {
        val db = dbHelper.writableDatabase
        // PRAGMA foreign_keys is a no-op inside a transaction, so toggle it outside.
        db.execSQL("PRAGMA foreign_keys=OFF")
        try {
            db.transaction {
                TABLES_DELETE_ORDER.forEach { table ->
                    db.delete(table, null, null)
                }
                // A local reset must not act as a synced deletion: without this, stale
                // tombstones could wipe the server's copy on the next sync instead of
                // letting it repopulate this device.
                db.delete("sync_tombstones", null, null)
            }
        } finally {
            db.execSQL("PRAGMA foreign_keys=ON")
        }
    }

    fun insertDefaultMoves(): Result<Int> = runCatching {
        val moveCount = moveRepository.getMoveCount()
        if (moveCount > 0) {
            return@runCatching 0
        }
        
        var insertedCount = 0
        DEFAULT_MOVES.forEach { m ->
            val result = moveRepository.addMove(
                name = m.name,
                movementHeight = m.height,
                movementGroup = m.group,
                weightNote = m.weightNote,
                laterality = m.laterality,
                trackingMode = m.trackingMode
            )
            if (result is fi.okko.training_calculator.data.MoveSaveResult.Saved) {
                insertedCount++
                if (!m.enabled) {
                    moveRepository.getMoveIdByName(m.name)?.let {
                        moveRepository.setMoveEnabled(it, false)
                    }
                }
            }
        }
        insertedCount
    }

    companion object {
        private val TABLES_DELETE_ORDER = listOf(
            "regime_log",
            "active_regime_slots",
            "active_regime",
            "regime_template_slots",
            "regime_templates",
            "workout_entries",
            "workout_sets",
            "workouts",
            "workout_template_entries",
            "workout_templates",
            "hiit_workout_phases",
            "hiit_workouts",
            "hiit_template_rounds",
            "hiit_templates",
            "moves",
            "run_points",
            "run_workouts",
            "run_records",
            "body_weights",
            "blood_pressures",
            "body_girths",
            "user_profile",
            "progress_photos"
        )

        private data class DefaultMove(
            val name: String,
            val height: MovementHeight,
            val group: MovementGroup,
            val weightNote: String,
            val laterality: Laterality,
            val trackingMode: TrackingMode,
            val enabled: Boolean
        )

        // Snapshot of the reference device's move library (2026-07-12).
        private val DEFAULT_MOVES = listOf(
            DefaultMove("Barbell bench press", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell bulgarian split squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell deadlift", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell incline bench press", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell lunge", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell overhead press", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell split squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, false),
            DefaultMove("Barbell squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Barbell stiff legged deadlift", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Calf raises", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dipbar pull up", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dips", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell bench press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell bicep curl", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell bulgarian split squat", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell close grib press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell deadlift", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell floor press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell flyes", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell goblet reverse lunge", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell goblet squat", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell hammer curl", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell incline bench press", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell incline bicep curl", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell incline chest flyes", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell incline chest-supported row", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell lateral raise", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell lunge", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell lying extensions", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell military press", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell one arm row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell one arm seated extensions", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell overhead triceps extension", MovementHeight.UPPER, MovementGroup.PUSH, "use one weight with both hands", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell plie squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell pullover", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell rear delt fly", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell rear lunge", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell reverse grib press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell seated shoulder press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell seated shrug", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell shrugs", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell split squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell step up 20 cm", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell stiff legged deadlift", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell triceps kickback", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell triceps pullover", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Zottman curl", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Exercise ball hamstring curl", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Glute bridge", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Hip Thrusts", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Plank", MovementHeight.CORE, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.TIME, true),
            DefaultMove("Pull ups", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Push-ups", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Running", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Seated calf raises", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Seated dips", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true)
        )
    }
}
