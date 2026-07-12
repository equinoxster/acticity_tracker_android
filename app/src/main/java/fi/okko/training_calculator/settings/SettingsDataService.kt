package fi.okko.training_calculator.settings

import androidx.core.database.sqlite.transaction
import fi.okko.training_calculator.data.MovementGroup
import fi.okko.training_calculator.data.MovementHeight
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
        DEFAULT_MOVES.forEach { (name, height, group) ->
            val result = moveRepository.addMove(name, height, group)
            if (result is fi.okko.training_calculator.data.MoveSaveResult.Saved) {
                insertedCount++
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
            "body_weights",
            "blood_pressures",
            "body_girths",
            "user_profile",
            "progress_photos"
        )

        private val DEFAULT_MOVES = listOf(
            Triple("Dumbbell one hand row", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Dumbbell row", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Barbell row", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Dumbbell bicep curl", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Dumbbell hammer curl", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Dumbbell Zottman curl", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Dumbbell triceps kickback", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell triceps pullover", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell lying extensions", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell seated extensions", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell bench press", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Barbell bench press", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell flys", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell lateral raise", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell military press", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Barbell overhead press", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell rear delt fly", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Push-ups", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Dumbbell incline bench press", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Barbell incline bench press", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Pull ups", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Dipbar pull up", MovementHeight.UPPER, MovementGroup.PULL),
            Triple("Dips", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Seated dips", MovementHeight.UPPER, MovementGroup.PUSH),
            Triple("Barbell squat", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Barbell split squat", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Barbell bulgarian split squat", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Barbell deadlift", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Barbell stiff legged deadlift", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Barbell lunge", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Dumbbell squat", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Dumbbell split squat", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Dumbbell bulgarian split squat", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Dumbbell deadlift", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Dumbbell stiff legged deadlift", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Dumbbell lunge", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Exercise ball hamstring curl", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Glute bridge", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Hip Thrusts", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Calf raises", MovementHeight.LOWER, MovementGroup.LEGS),
            Triple("Seated calf raises", MovementHeight.LOWER, MovementGroup.LEGS)
        )
    }
}
