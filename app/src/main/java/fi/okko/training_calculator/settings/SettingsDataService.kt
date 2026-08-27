package fi.okko.training_calculator.settings

import androidx.core.database.sqlite.transaction
import fi.okko.training_calculator.data.MovementGroup
import fi.okko.training_calculator.data.Laterality
import fi.okko.training_calculator.data.MovementHeight
import fi.okko.training_calculator.data.TrackingMode
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.TemplateUpsertResult
import fi.okko.training_calculator.data.TrainingDbHelper
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.data.WorkoutTemplateEntry

class SettingsDataService(private val dbHelper: TrainingDbHelper) {

    private val moveRepository = MoveRepository(dbHelper)
    private val workoutRepository = WorkoutRepository(dbHelper)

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
            // Compact the SQLite file after the delete transaction completes. VACUUM
            // cannot run inside an open SQLite transaction.
            db.execSQL("VACUUM")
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
        DEFAULT_MOVES
            .distinctBy { it.name.trim().lowercase() }
            .forEach { m ->
                val existingId = moveRepository.getMoveIdByName(m.name)
                if (existingId != null) {
                    if (!m.enabled) moveRepository.setMoveEnabled(existingId, false)
                    return@forEach
                }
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

        insertDefaultWorkoutTemplates()
        insertedCount
    }

    private fun insertDefaultWorkoutTemplates(): Int {
        if (workoutRepository.getTemplates(includeHidden = true).isNotEmpty()) {
            return 0
        }

        var insertedCount = 0
        DEFAULT_TEMPLATES.forEach { template ->
            val entries = mutableListOf<WorkoutTemplateEntry>()
            var moveIndex = 0
            template.exercises.forEach { exercise ->
                val moveId = moveRepository.getMoveIdByName(exercise.moveName)
                if (moveId == null) {
                    return@forEach
                }
                for (setNo in 1..exercise.sets.coerceAtLeast(1)) {
                    entries += WorkoutTemplateEntry(
                        moveIdx = moveIndex,
                        setNo = setNo,
                        moveId = moveId,
                        moveName = exercise.moveName,
                        reps = exercise.reps,
                        weight = exercise.weight,
                        durationSeconds = exercise.durationSeconds
                    )
                }
                moveIndex += 1
            }
            if (entries.isEmpty()) return@forEach
            if (workoutRepository.upsertTemplate(null, template.name, entries) is TemplateUpsertResult.Saved) {
                insertedCount += 1
            }
        }
        return insertedCount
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
            DefaultMove("Bent Over Dumbbell Row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Calf raises", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Chest Supported Dumbbell Row", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dipbar pull up", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dips", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Arnold Press", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell bench press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Bent Over Row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell bicep curl", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Bulgarian Split Squat", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Calf Raise", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell close grib press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell deadlift", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell floor press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Flyes", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Frog Squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell goblet reverse lunge", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell goblet squat", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Hammer Curl", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Hamstring Curl", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Hip Thrust", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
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
            DefaultMove("Dumbbell Pinwheel Curl", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell plie squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell pullover", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell rear delt fly", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell rear lunge", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell reverse grib press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Reverse Grip Dumbbell Row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell seated shoulder press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell seated shrug", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell side bend", MovementHeight.CORE, MovementGroup.LEGS, "per hand", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Side Bends", MovementHeight.CORE, MovementGroup.LEGS, "per hand", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell shrugs", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Shoulder Press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell split squat", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Stiff Leg Deadlift", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Step Up 20 cm", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell stiff legged deadlift", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell tricep extension", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Tricep Kickback", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell triceps kickback", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell triceps pullover", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Dumbbell Zottman curl", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Exercise ball hamstring curl", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Glute bridge", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Goblet Squat", MovementHeight.LOWER, MovementGroup.LEGS, "total weight", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Hip Thrusts", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Incline Dumbbell Bench Press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("One Arm Dumbbell Row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("One Arm Dumbbell Rows", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Overhead Dumbbell Tricep Extension", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Plank", MovementHeight.CORE, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.TIME, true),
            DefaultMove("Pull ups", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Push-ups", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Reverse Grip Dumbbell Row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Running", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Seated calf raises", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Seated Dumbbell Calf Raise", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Seated Dumbbell Shrug", MovementHeight.UPPER, MovementGroup.PULL, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Seated dips", MovementHeight.UPPER, MovementGroup.PUSH, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Side Plank", MovementHeight.CORE, MovementGroup.LEGS, "", Laterality.UNILATERAL, TrackingMode.TIME, true),
            DefaultMove("Side Planks", MovementHeight.CORE, MovementGroup.LEGS, "", Laterality.UNILATERAL, TrackingMode.TIME, true),
            DefaultMove("Single leg calf raise", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Standing Dumbbell Calf Raise", MovementHeight.LOWER, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Standing Dumbbell Press", MovementHeight.UPPER, MovementGroup.PUSH, "per hand", Laterality.BILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Tripod Dumbbell Row", MovementHeight.UPPER, MovementGroup.PULL, "", Laterality.UNILATERAL, TrackingMode.WEIGHT, true),
            DefaultMove("Weighted crunch", MovementHeight.CORE, MovementGroup.LEGS, "", Laterality.BILATERAL, TrackingMode.WEIGHT, true)
        )

        private data class DefaultTemplateExercise(
            val moveName: String,
            val sets: Int,
            val reps: Int = 0,
            val weight: Double = 0.0,
            val durationSeconds: Int = 0
        )

        private data class DefaultWorkoutTemplate(
            val name: String,
            val exercises: List<DefaultTemplateExercise>
        )

        private fun rangeMedian(min: Int, max: Int): Int = Math.round((min + max) / 2.0).toInt()

        private fun weightExercise(moveName: String, sets: Int, minReps: Int, maxReps: Int): DefaultTemplateExercise =
            DefaultTemplateExercise(moveName = moveName, sets = sets, reps = rangeMedian(minReps, maxReps))

        private fun timeExercise(moveName: String, sets: Int): DefaultTemplateExercise =
            DefaultTemplateExercise(moveName = moveName, sets = sets, reps = 0, weight = 0.0, durationSeconds = 0)

        private val DEFAULT_TEMPLATES = listOf(
            DefaultWorkoutTemplate(
                name = "Original 4-Day Program - Day 1",
                exercises = listOf(
                    weightExercise("Bent Over Dumbbell Row", 4, 8, 10),
                    weightExercise("Dumbbell Bench Press", 4, 8, 10),
                    weightExercise("Dumbbell Lateral Raise", 3, 8, 12),
                    weightExercise("Dumbbell Pullover", 3, 8, 12),
                    weightExercise("Dumbbell Bicep Curl", 2, 8, 12),
                    weightExercise("Dumbbell Tricep Extension", 2, 8, 12),
                    weightExercise("Dumbbell Shrug", 2, 12, 15)
                )
            ),
            DefaultWorkoutTemplate(
                name = "Original 4-Day Program - Day 2",
                exercises = listOf(
                    weightExercise("Goblet Squat", 4, 8, 10),
                    weightExercise("Dumbbell Stiff Leg Deadlift", 4, 8, 10),
                    weightExercise("Dumbbell Plie Squat", 3, 8, 12),
                    weightExercise("Dumbbell Hamstring Curl", 3, 8, 12),
                    weightExercise("Standing Dumbbell Calf Raise", 3, 8, 12),
                    timeExercise("Plank", 3)
                )
            ),
            DefaultWorkoutTemplate(
                name = "Original 4-Day Program - Day 3",
                exercises = listOf(
                    weightExercise("One Arm Dumbbell Row", 4, 8, 10),
                    weightExercise("Dumbbell Shoulder Press", 4, 8, 10),
                    weightExercise("Incline Dumbbell Bench Press", 3, 8, 12),
                    weightExercise("Chest Supported Dumbbell Row", 3, 8, 12),
                    weightExercise("Dumbbell Hammer Curl", 2, 8, 12),
                    weightExercise("Dumbbell Floor Press", 2, 8, 12),
                    weightExercise("Seated Dumbbell Shrug", 2, 12, 15)
                )
            ),
            DefaultWorkoutTemplate(
                name = "Original 4-Day Program - Day 4",
                exercises = listOf(
                    weightExercise("Dumbbell Stiff Leg Deadlift", 4, 8, 10),
                    weightExercise("Dumbbell Rear Lunge", 4, 8, 10),
                    weightExercise("Dumbbell Hip Thrust", 4, 8, 10),
                    weightExercise("Dumbbell Split Squat", 3, 8, 12),
                    weightExercise("Seated Dumbbell Calf Raise", 3, 8, 12),
                    timeExercise("Plank", 3)
                )
            ),
            DefaultWorkoutTemplate(
                name = "Modified 4-Day Program - Day 1",
                exercises = listOf(
                    weightExercise("Bent Over Dumbbell Row", 4, 8, 10),
                    weightExercise("Dumbbell Bench Press", 4, 8, 10),
                    weightExercise("Dumbbell Lateral Raise", 3, 8, 12),
                    weightExercise("Dumbbell Pullover", 3, 8, 12),
                    weightExercise("Dumbbell Bicep Curl", 3, 8, 12),
                    weightExercise("Dumbbell Tricep Extension", 3, 8, 12),
                    weightExercise("Dumbbell Shrug", 3, 12, 15)
                )
            ),
            DefaultWorkoutTemplate(
                name = "Modified 4-Day Program - Day 2",
                exercises = listOf(
                    weightExercise("Dumbbell Bulgarian Split Squat", 4, 8, 10),
                    weightExercise("Dumbbell Stiff Leg Deadlift", 4, 8, 10),
                    weightExercise("Dumbbell Plie Squat", 3, 8, 12),
                    weightExercise("Dumbbell Hamstring Curl", 3, 8, 12),
                    weightExercise("Standing Dumbbell Calf Raise", 3, 8, 12),
                    weightExercise("Dumbbell Side Bend", 3, 10, 15),
                    timeExercise("Plank", 3)
                )
            ),
            DefaultWorkoutTemplate(
                name = "Modified 4-Day Program - Day 3",
                exercises = listOf(
                    weightExercise("One Arm Dumbbell Row", 4, 8, 10),
                    weightExercise("Dumbbell Shoulder Press", 4, 8, 10),
                    weightExercise("Incline Dumbbell Bench Press", 3, 8, 12),
                    weightExercise("Chest Supported Dumbbell Row", 3, 8, 12),
                    weightExercise("Dumbbell Hammer Curl", 3, 8, 12),
                    weightExercise("Dumbbell Floor Press", 3, 8, 12),
                    weightExercise("Seated Dumbbell Shrug", 3, 12, 15)
                )
            ),
            DefaultWorkoutTemplate(
                name = "Modified 4-Day Program - Day 4",
                exercises = listOf(
                    weightExercise("Dumbbell Stiff Leg Deadlift", 4, 8, 10),
                    weightExercise("Dumbbell Rear Lunge", 4, 8, 10),
                    weightExercise("Hip Thrusts", 4, 8, 10),
                    weightExercise("Dumbbell Split Squat", 3, 8, 12),
                    weightExercise("Seated Dumbbell Calf Raise", 3, 8, 12),
                    timeExercise("Side Plank", 3),
                    weightExercise("Weighted crunch", 3, 10, 15)
                )
            ),
            DefaultWorkoutTemplate(
                name = "5-Day Program - Day 1",
                exercises = listOf(
                    weightExercise("Dumbbell Bench Press", 5, 8, 10),
                    weightExercise("Incline Dumbbell Bench Press", 4, 8, 12),
                    weightExercise("Dumbbell Floor Press", 3, 8, 12),
                    weightExercise("Standing Dumbbell Press", 4, 8, 10),
                    weightExercise("Dumbbell Lateral Raise", 3, 8, 12),
                    weightExercise("Dumbbell Tricep Kickback", 3, 8, 12)
                )
            ),
            DefaultWorkoutTemplate(
                name = "5-Day Program - Day 2",
                exercises = listOf(
                    weightExercise("Dumbbell Goblet Squat", 4, 8, 10),
                    weightExercise("Dumbbell Stiff Leg Deadlift", 4, 8, 10),
                    weightExercise("Dumbbell Rear Lunge", 4, 8, 10),
                    weightExercise("Dumbbell Frog Squat", 3, 8, 12),
                    weightExercise("Dumbbell Calf Raise", 4, 20, 20),
                    weightExercise("Weighted crunch", 3, 20, 20),
                    timeExercise("Side Planks", 3)
                )
            ),
            DefaultWorkoutTemplate(
                name = "5-Day Program - Day 3",
                exercises = listOf(
                    weightExercise("Dumbbell Bent Over Row", 4, 8, 12),
                    weightExercise("Tripod Dumbbell Row", 4, 8, 12),
                    weightExercise("Dumbbell Pullover", 3, 8, 12),
                    weightExercise("Reverse Grip Dumbbell Row", 4, 8, 12),
                    weightExercise("Dumbbell Bicep Curl", 3, 10, 15),
                    weightExercise("Dumbbell Hammer Curl", 3, 10, 15)
                )
            ),
            DefaultWorkoutTemplate(
                name = "5-Day Program - Day 4",
                exercises = listOf(
                    weightExercise("Dumbbell Squat", 4, 8, 10),
                    weightExercise("Dumbbell Deadlift", 4, 8, 10),
                    weightExercise("Dumbbell Split Squat", 3, 8, 12),
                    weightExercise("Dumbbell Hip Thrust", 4, 10, 15),
                    weightExercise("Dumbbell Calf Raise", 4, 20, 20),
                    weightExercise("Dumbbell Side Bends", 3, 15, 15),
                    timeExercise("Plank", 3)
                )
            ),
            DefaultWorkoutTemplate(
                name = "5-Day Program - Day 5",
                exercises = listOf(
                    weightExercise("One Arm Dumbbell Rows", 4, 8, 10),
                    weightExercise("Dumbbell Arnold Press", 4, 8, 10),
                    weightExercise("Incline Dumbbell Bench Press", 4, 8, 12),
                    weightExercise("Chest Supported Dumbbell Row", 3, 8, 12),
                    weightExercise("Dumbbell Pinwheel Curl", 2, 8, 12),
                    weightExercise("Overhead Dumbbell Tricep Extension", 3, 8, 12),
                    weightExercise("Dumbbell Shrug", 3, 12, 15)
                )
            ),
            DefaultWorkoutTemplate(
                name = "3-Day Full Body Dumbbell Workout - Day 1",
                exercises = listOf(
                    weightExercise("Dumbbell Squat", 3, 10, 10),
                    weightExercise("Dumbbell Stiff Legged Deadlift", 3, 10, 10),
                    weightExercise("Bent Over Dumbbell Row", 3, 10, 10),
                    weightExercise("Dumbbell Bench Press", 3, 10, 10),
                    weightExercise("Dumbbell Lateral Raise", 2, 8, 8),
                    weightExercise("Standing Dumbbell Curl", 2, 8, 8),
                    weightExercise("Dumbbell lying extensions", 2, 8, 8)
                )
            ),
            DefaultWorkoutTemplate(
                name = "3-Day Full Body Dumbbell Workout - Day 2",
                exercises = listOf(
                    weightExercise("Dumbbell Lunge", 3, 10, 10),
                    weightExercise("Dumbbell Hamstring Curl", 3, 10, 10),
                    weightExercise("Dumbbell deadlift", 3, 10, 10),
                    weightExercise("Dumbbell military press", 3, 10, 10),
                    weightExercise("Dumbbell Flyes", 2, 8, 8),
                    weightExercise("Dumbbell Hammer Curl", 2, 8, 8),
                    weightExercise("Dumbbell one arm seated extensions", 2, 8, 8)
                )
            ),
            DefaultWorkoutTemplate(
                name = "3-Day Full Body Dumbbell Workout - Day 3",
                exercises = listOf(
                    weightExercise("Dumbbell Step Up 20 cm", 3, 10, 10),
                    weightExercise("Dumbbell Stiff Legged Deadlift", 3, 10, 10),
                    weightExercise("One Arm Dumbbell Row", 3, 10, 10),
                    weightExercise("Dumbbell reverse grib press", 3, 10, 10),
                    weightExercise("Dumbbell rear delt fly", 2, 8, 8),
                    weightExercise("Dumbbell Zottman curl", 2, 8, 8),
                    weightExercise("Dumbbell close grib press", 2, 8, 8)
                )
            )
        )
    }
}
