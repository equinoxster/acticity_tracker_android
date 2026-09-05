package fi.okko.training_calculator.data

import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

@RunWith(AndroidJUnit4::class)
class WorkoutRepositoryInstrumentedTest {

    private lateinit var moveRepository: MoveRepository
    private lateinit var workoutRepository: WorkoutRepository
    private lateinit var dbHelper: TrainingDbHelper

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(DB_NAME)
        dbHelper = TrainingDbHelper(context)
        moveRepository = MoveRepository(dbHelper)
        workoutRepository = WorkoutRepository(dbHelper)
    }

    @Test
    fun move_stats_excludes_bodyweight_from_max_load_metrics() {
        val curlId = createMove("Bicep Curl")
        val pushupId = createMove("Push-up")

        val workout1 = workoutRepository.startWorkout(startedAtMillis = 1_000)
        workoutRepository.addWorkoutEntry(workout1, curlId, reps = 10, weight = 20.0)
        workoutRepository.addWorkoutEntry(workout1, curlId, reps = 8, weight = 22.5)
        workoutRepository.addWorkoutEntry(workout1, pushupId, reps = 15, weight = 0.0)
        workoutRepository.endWorkout(workout1)

        val workout2 = workoutRepository.startWorkout(startedAtMillis = 2_000)
        workoutRepository.addWorkoutEntry(workout2, curlId, reps = 6, weight = 25.0)
        workoutRepository.addWorkoutEntry(workout2, pushupId, reps = 20, weight = 0.0)
        workoutRepository.endWorkout(workout2)

        val statsByName = workoutRepository.getMoveStats().associateBy { it.moveName }

        val curls = statsByName["Bicep Curl"]
        assertNotNull(curls)
        assertEquals(2, curls?.usedInWorkoutsCount)
        assertEquals(3, curls?.totalSets)
        assertEquals(24, curls?.totalReps)
        assertEquals(25.0, curls?.heaviestWeight ?: 0.0, 0.0001)
        assertEquals(200.0, curls?.maxLoadPerSet ?: 0.0, 0.0001)
        assertEquals(0, curls?.bodyweightEntryCount)
        // 10*20.0 + 8*22.5 + 6*25.0
        assertEquals(530.0, curls?.totalVolume ?: 0.0, 0.0001)

        val pushups = statsByName["Push-up"]
        assertNotNull(pushups)
        assertEquals(2, pushups?.usedInWorkoutsCount)
        assertEquals(2, pushups?.totalSets)
        assertEquals(35, pushups?.totalReps)
        assertNull(pushups?.heaviestWeight)
        assertNull(pushups?.maxLoadPerSet)
        assertEquals(2, pushups?.bodyweightEntryCount)
        assertEquals(0.0, pushups?.totalVolume ?: 0.0, 0.0001)
    }

    @Test
    fun move_stats_exclude_skipped_sets_from_use_counts() {
        val curlId = createMove("Bicep Curl")
        val pressId = createMove("Bench Press")

        val workout1 = workoutRepository.startWorkout(startedAtMillis = 1_000)
        workoutRepository.addWorkoutEntry(workout1, curlId, reps = 10, weight = 20.0)
        workoutRepository.addWorkoutEntry(workout1, pressId, reps = 5, weight = 60.0)
        workoutRepository.endWorkout(workout1)

        // Second workout: the press was logged but skipped, so it must not count as used.
        val workout2 = workoutRepository.startWorkout(startedAtMillis = 2_000)
        workoutRepository.addWorkoutEntry(workout2, curlId, reps = 8, weight = 22.5)
        workoutRepository.addWorkoutEntry(workout2, pressId, reps = 0, weight = 0.0, isSkipped = true)
        workoutRepository.endWorkout(workout2)

        val statsByName = workoutRepository.getMoveStats().associateBy { it.moveName }

        assertEquals(2, statsByName["Bicep Curl"]?.usedInWorkoutsCount)
        assertEquals(2, statsByName["Bicep Curl"]?.totalSets)
        // Only workout1 counts for the press; the skipped entry is ignored.
        assertEquals(1, statsByName["Bench Press"]?.usedInWorkoutsCount)
        assertEquals(1, statsByName["Bench Press"]?.totalSets)
    }

    @Test
    fun run_history_and_route_tags_ignore_null_fields_from_older_rows() {
        val runRepository = RunRepository(dbHelper)
        val values = ContentValues().apply {
            put("started_at", 1_000L)
            put("ended_at", 2_000L)
            put("activity_type", "running")
            putNull("route_tag")
            put("distance_m", 1_000.0)
            put("duration_s", 60L)
            put("avg_pace_s_per_km", 300.0)
            put("max_speed_mps", 1.0)
            put("avg_heart_rate_bpm", 150)
            put("max_heart_rate_bpm", 170)
            putNull("splits_json")
            put("updated_at", 3_000L)
        }
        dbHelper.writableDatabase.insertOrThrow("run_workouts", null, values)

        val history = runRepository.getRunHistory(0L, Long.MAX_VALUE)
        assertEquals(1, history.size)
        assertEquals("", history.first().routeTag)
        assertTrue(runRepository.distinctRouteTags().isEmpty())
    }

    @Test
    fun move_weight_note_is_persisted_and_visible_in_workout_entries_and_stats() {
        val saveResult = moveRepository.addMove(
            name = "Dumbbell Press",
            weightNote = "Per hand"
        )
        assertEquals(MoveSaveResult.Saved, saveResult)
        val move = moveRepository.getMoves(includeDisabled = true).first { it.name == "Dumbbell Press" }
        assertEquals("Per hand", move.weightNote)

        val workoutId = workoutRepository.startWorkout(startedAtMillis = 3_000)
        workoutRepository.addWorkoutEntry(workoutId, move.id, reps = 10, weight = 20.0)
        workoutRepository.endWorkout(workoutId)

        val entries = workoutRepository.getWorkoutEntries(workoutId)
        assertEquals(1, entries.size)
        assertEquals("Per hand", entries.first().moveWeightNote)

        val stats = workoutRepository.getMoveStats().first { it.moveId == move.id }
        assertEquals("Per hand", stats.moveWeightNote)
    }

    @Test
    fun workout_stats_respect_date_ranges_and_track_training_volume() {
        val benchId = createMove("Bench Press")
        val squatId = createMove("Squat")
        val pullupId = createMove("Pull-up")

        val now = System.currentTimeMillis()
        val dayMillis = 24L * 60L * 60L * 1000L
        val hourMillis = 60L * 60L * 1000L

        val workout1End = now - 40L * dayMillis
        val workout1Start = workout1End - hourMillis
        val workout1 = workoutRepository.startWorkout(startedAtMillis = workout1Start)
        workoutRepository.addWorkoutEntry(workout1, benchId, reps = 10, weight = 20.0)
        workoutRepository.addWorkoutEntry(workout1, squatId, reps = 5, weight = 100.0)
        workoutRepository.endWorkout(workout1)
        updateWorkoutTimes(workout1, workout1Start, workout1End)

        val workout2End = now - 10L * dayMillis
        val workout2Start = workout2End - hourMillis
        val workout2 = workoutRepository.startWorkout(startedAtMillis = workout2Start)
        workoutRepository.addWorkoutEntry(workout2, benchId, reps = 8, weight = 25.0)
        workoutRepository.addWorkoutEntry(workout2, pullupId, reps = 12, weight = 0.0)
        workoutRepository.endWorkout(workout2)
        updateWorkoutTimes(workout2, workout2Start, workout2End)

        val workout3End = now - 2L * dayMillis
        val workout3Start = workout3End - hourMillis
        val workout3 = workoutRepository.startWorkout(startedAtMillis = workout3Start)
        workoutRepository.addWorkoutEntry(workout3, squatId, reps = 6, weight = 110.0)
        workoutRepository.addWorkoutEntry(workout3, benchId, reps = 6, weight = 20.0)
        workoutRepository.endWorkout(workout3)
        updateWorkoutTimes(workout3, workout3Start, workout3End)

        val allTimeStats = workoutRepository.getWorkoutStats()
        val last30Stats = workoutRepository.getWorkoutStats(DateRange.LAST_30_DAYS)

        assertNotNull(allTimeStats)
        assertEquals(3, allTimeStats?.totalWorkouts)
        assertEquals(2, allTimeStats?.daysSinceLastWorkout)
        assertEquals(19.0, allTimeStats?.avgDaysBetweenWorkouts ?: 0.0, 0.0001)
        assertEquals(1_680.0, allTimeStats?.totalTrainingVolume ?: 0.0, 0.0001)
        assertEquals(560.0, allTimeStats?.avgTrainingVolumePerWorkout ?: 0.0, 0.0001)

        assertNotNull(last30Stats)
        assertEquals(2, last30Stats?.totalWorkouts)
        assertEquals(2, last30Stats?.daysSinceLastWorkout)
        assertEquals(8.0, last30Stats?.avgDaysBetweenWorkouts ?: 0.0, 0.0001)
        assertEquals(980.0, last30Stats?.totalTrainingVolume ?: 0.0, 0.0001)
        assertEquals(490.0, last30Stats?.avgTrainingVolumePerWorkout ?: 0.0, 0.0001)

        val allTimeMoveStats = workoutRepository.getMoveStats().associateBy { it.moveName }
        assertEquals(3, allTimeMoveStats["Bench Press"]?.totalSets)
        assertEquals(2, allTimeMoveStats["Squat"]?.totalSets)
        assertEquals(1, allTimeMoveStats["Pull-up"]?.totalSets)
        assertEquals(520.0, allTimeMoveStats["Bench Press"]?.totalVolume ?: 0.0, 0.0001)
        assertEquals(1_160.0, allTimeMoveStats["Squat"]?.totalVolume ?: 0.0, 0.0001)
        assertEquals(0.0, allTimeMoveStats["Pull-up"]?.totalVolume ?: 0.0, 0.0001)

        val last30MoveStats = workoutRepository.getMoveStats(DateRange.LAST_30_DAYS).associateBy { it.moveName }
        assertEquals(2, last30MoveStats["Bench Press"]?.totalSets)
        assertEquals(1, last30MoveStats["Squat"]?.totalSets)
        assertEquals(1, last30MoveStats["Pull-up"]?.totalSets)
        assertEquals(320.0, last30MoveStats["Bench Press"]?.totalVolume ?: 0.0, 0.0001)
        assertEquals(660.0, last30MoveStats["Squat"]?.totalVolume ?: 0.0, 0.0001)
        assertEquals(0.0, last30MoveStats["Pull-up"]?.totalVolume ?: 0.0, 0.0001)
    }

    @Test
    fun workout_template_entries_recalculate_move_and_set_numbers() {
        val curlId = createMove("Bicep Curl")
        val squatId = createMove("Squat")

        val sourceWorkoutId = workoutRepository.startWorkout(startedAtMillis = 3_000)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, curlId, reps = 10, weight = 12.5)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, curlId, reps = 9, weight = 12.5)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, squatId, reps = 8, weight = 60.0)
        workoutRepository.addWorkoutEntry(sourceWorkoutId, curlId, reps = 7, weight = 15.0)
        workoutRepository.endWorkout(sourceWorkoutId)

        val templateEntries = workoutRepository.getWorkoutTemplateEntries(sourceWorkoutId)

        assertEquals(4, templateEntries.size)
        assertEquals(listOf(1, 1, 2, 3), templateEntries.map { it.moveIdx })
        assertEquals(listOf(1, 2, 1, 1), templateEntries.map { it.setNo })
        assertEquals(listOf(curlId, curlId, squatId, curlId), templateEntries.map { it.moveId })
        assertEquals(listOf(10, 9, 8, 7), templateEntries.map { it.reps })
    }

    @Test
    fun upsert_template_edits_with_full_entry_replacement_and_explicit_order() {
        val curlId = createMove("Bicep Curl")
        val squatId = createMove("Squat")

        val createResult = workoutRepository.upsertTemplate(
            templateId = null,
            templateName = "Pull Day",
            entries = listOf(
                WorkoutTemplateEntry(moveIdx = 1, setNo = 1, moveId = curlId, moveName = "Bicep Curl", reps = 10, weight = 12.5),
                WorkoutTemplateEntry(moveIdx = 2, setNo = 1, moveId = squatId, moveName = "Squat", reps = 8, weight = 60.0)
            )
        )
        assertTrue(createResult is TemplateUpsertResult.Saved)
        val templateId = (createResult as TemplateUpsertResult.Saved).templateId

        val editResult = workoutRepository.upsertTemplate(
            templateId = templateId,
            templateName = "Pull Day Updated",
            entries = listOf(
                WorkoutTemplateEntry(moveIdx = 1, setNo = 1, moveId = squatId, moveName = "Squat", reps = 5, weight = 70.0),
                WorkoutTemplateEntry(moveIdx = 2, setNo = 1, moveId = curlId, moveName = "Bicep Curl", reps = 12, weight = 14.0)
            )
        )
        assertTrue(editResult is TemplateUpsertResult.Saved)

        val updatedTemplate = workoutRepository.getTemplates().firstOrNull { it.id == templateId }
        assertNotNull(updatedTemplate)
        assertEquals("Pull Day Updated", updatedTemplate?.name)

        val entries = workoutRepository.getTemplateEntries(templateId)
        assertEquals(listOf(1, 2), entries.map { it.moveIdx })
        assertEquals(listOf(1, 1), entries.map { it.setNo })
        assertEquals(listOf(squatId, curlId), entries.map { it.moveId })
        assertEquals(listOf(5, 12), entries.map { it.reps })
    }

    @Test
    fun upsert_template_returns_conflict_then_overwrites_when_confirmed() {
        val curlId = createMove("Bicep Curl")
        val squatId = createMove("Squat")

        val first = workoutRepository.upsertTemplate(
            templateId = null,
            templateName = "Upper",
            entries = listOf(
                WorkoutTemplateEntry(moveIdx = 1, setNo = 1, moveId = curlId, moveName = "Bicep Curl", reps = 10, weight = 10.0)
            )
        )
        assertTrue(first is TemplateUpsertResult.Saved)
        val firstTemplateId = (first as TemplateUpsertResult.Saved).templateId

        val conflict = workoutRepository.upsertTemplate(
            templateId = null,
            templateName = "Upper",
            entries = listOf(
                WorkoutTemplateEntry(moveIdx = 1, setNo = 1, moveId = squatId, moveName = "Squat", reps = 8, weight = 55.0)
            ),
            overwriteOnNameConflict = false
        )
        assertTrue(conflict is TemplateUpsertResult.NameConflict)

        val overwrite = workoutRepository.upsertTemplate(
            templateId = null,
            templateName = "Upper",
            entries = listOf(
                WorkoutTemplateEntry(moveIdx = 1, setNo = 1, moveId = squatId, moveName = "Squat", reps = 8, weight = 55.0)
            ),
            overwriteOnNameConflict = true
        )
        assertTrue(overwrite is TemplateUpsertResult.Saved)
        assertEquals(firstTemplateId, (overwrite as TemplateUpsertResult.Saved).templateId)

        val entries = workoutRepository.getTemplateEntries(firstTemplateId)
        assertEquals(1, entries.size)
        assertEquals(squatId, entries.first().moveId)
    }

    @Test
    fun hiit_templates_and_stats_are_tracked_separately() {
        val burpeeId = createMove("Burpee")

        val templateResult = workoutRepository.upsertHiitTemplate(
            templateId = null,
            templateName = "HIIT Starter",
            warmupSeconds = 30,
            cooldownSeconds = 45,
            rounds = listOf(
                HiitTemplateRound(roundIndex = 1, moveId = burpeeId, moveName = "Burpee", activitySeconds = 20, restSeconds = 10)
            )
        )
        assertTrue(templateResult is HiitTemplateUpsertResult.Saved)
        val templateId = (templateResult as HiitTemplateUpsertResult.Saved).templateId
        assertEquals(1, workoutRepository.getHiitTemplates().size)
        assertEquals(1, workoutRepository.getHiitTemplateRounds(templateId).size)

        val workoutId = workoutRepository.startHiitWorkout(templateId, startedAtMillis = 4_000)
        workoutRepository.completeHiitWorkout(
            workoutId = workoutId,
            templateId = templateId,
            startedAtMillis = 4_000,
            endedAtMillis = 9_000,
            phases = listOf(
                WorkoutRepository.HiitWorkoutPhaseRecord(1, HiitPhaseType.WARMUP, null, null, 30),
                WorkoutRepository.HiitWorkoutPhaseRecord(2, HiitPhaseType.WORK, 1, burpeeId, 20),
                WorkoutRepository.HiitWorkoutPhaseRecord(3, HiitPhaseType.REST, 1, burpeeId, 10),
                WorkoutRepository.HiitWorkoutPhaseRecord(4, HiitPhaseType.COOLDOWN, null, null, 45)
            )
        )

        val hiitStats = workoutRepository.getHiitWorkoutStats()
        assertNotNull(hiitStats)
        assertEquals(1, hiitStats?.totalWorkouts)
        assertEquals(1, hiitStats?.maxRoundCount)
        assertEquals(20, hiitStats?.totalActivitySeconds)
        assertEquals(10, hiitStats?.totalRestSeconds)

        val moveStats = workoutRepository.getHiitMoveStats().associateBy { it.moveId }
        assertEquals(1, moveStats[burpeeId]?.totalWorkoutUses)
        assertEquals(1, moveStats[burpeeId]?.totalWorkPhases)
        assertEquals(20, moveStats[burpeeId]?.totalWorkSeconds)
        assertEquals(10, moveStats[burpeeId]?.totalRestSeconds)
    }

    @Test
    fun hiit_history_can_be_filtered_by_calendar_month_and_deleted() {
        val burpeeId = createMove("Burpee")
        val templateResult = workoutRepository.upsertHiitTemplate(
            templateId = null,
            templateName = "HIIT Monthly",
            warmupSeconds = 20,
            cooldownSeconds = 30,
            rounds = listOf(
                HiitTemplateRound(roundIndex = 1, moveId = burpeeId, moveName = "Burpee", activitySeconds = 15, restSeconds = 10)
            )
        )
        assertTrue(templateResult is HiitTemplateUpsertResult.Saved)
        val templateId = (templateResult as HiitTemplateUpsertResult.Saved).templateId

        val currentMonthStart = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val nextMonthStart = Calendar.getInstance().apply {
            timeInMillis = currentMonthStart
            add(Calendar.MONTH, 1)
        }.timeInMillis
        val previousMonthStart = Calendar.getInstance().apply {
            timeInMillis = currentMonthStart
            add(Calendar.MONTH, -1)
        }.timeInMillis

        val previousWorkoutId = workoutRepository.startHiitWorkout(templateId, startedAtMillis = previousMonthStart + 1_000)
        workoutRepository.completeHiitWorkout(
            workoutId = previousWorkoutId,
            templateId = templateId,
            startedAtMillis = previousMonthStart + 1_000,
            endedAtMillis = previousMonthStart + 61_000,
            phases = listOf(
                WorkoutRepository.HiitWorkoutPhaseRecord(1, HiitPhaseType.WARMUP, null, null, 20),
                WorkoutRepository.HiitWorkoutPhaseRecord(2, HiitPhaseType.WORK, 1, burpeeId, 15),
                WorkoutRepository.HiitWorkoutPhaseRecord(3, HiitPhaseType.REST, 1, burpeeId, 10),
                WorkoutRepository.HiitWorkoutPhaseRecord(4, HiitPhaseType.COOLDOWN, null, null, 30)
            )
        )

        val currentWorkoutId = workoutRepository.startHiitWorkout(templateId, startedAtMillis = currentMonthStart + 2_000)
        workoutRepository.completeHiitWorkout(
            workoutId = currentWorkoutId,
            templateId = templateId,
            startedAtMillis = currentMonthStart + 2_000,
            endedAtMillis = currentMonthStart + 62_000,
            phases = listOf(
                WorkoutRepository.HiitWorkoutPhaseRecord(1, HiitPhaseType.WARMUP, null, null, 20),
                WorkoutRepository.HiitWorkoutPhaseRecord(2, HiitPhaseType.WORK, 1, burpeeId, 15),
                WorkoutRepository.HiitWorkoutPhaseRecord(3, HiitPhaseType.REST, 1, burpeeId, 10),
                WorkoutRepository.HiitWorkoutPhaseRecord(4, HiitPhaseType.COOLDOWN, null, null, 30)
            )
        )

        val currentMonthHistory = workoutRepository.getHiitWorkoutHistory(currentMonthStart, nextMonthStart)
        assertEquals(1, currentMonthHistory.size)
        assertEquals(currentWorkoutId, currentMonthHistory.first().id)

        val deleted = workoutRepository.deleteHiitWorkout(currentWorkoutId)
        assertTrue(deleted)
        val deletedAgain = workoutRepository.deleteHiitWorkout(currentWorkoutId)
        assertFalse(deletedAgain)

        val historyAfterDelete = workoutRepository.getHiitWorkoutHistory(currentMonthStart, nextMonthStart)
        assertTrue(historyAfterDelete.isEmpty())
    }

    @Test
    fun last_loop_reference_maps_move_and_set_to_reps_and_weight() {
        val squatId = createMove("Back Squat")
        val workout = workoutRepository.startWorkout(startedAtMillis = 1_000)
        workoutRepository.addWorkoutEntry(workout, squatId, reps = 5, weight = 60.0)
        workoutRepository.addWorkoutEntry(workout, squatId, reps = 5, weight = 62.5)
        workoutRepository.endWorkout(workout)

        val reference = workoutRepository.getLastLoopSetReference(workout)

        assertEquals(LastLoopSet(5, 60.0), reference[LastLoopSetKey(squatId, 1, MoveSide.BOTH)])
        assertEquals(LastLoopSet(5, 62.5), reference[LastLoopSetKey(squatId, 2, MoveSide.BOTH)])
    }

    @Test
    fun regime_template_move_substitution_swaps_planned_move_and_clears_weight() {
        val curlId = createMove("Bicep Curl")
        val squatId = createMove("Squat")
        val legPressId = createMove("Leg Press")

        val sourceResult = workoutRepository.upsertTemplate(
            templateId = null,
            templateName = "Leg Day",
            entries = listOf(
                WorkoutTemplateEntry(moveIdx = 1, setNo = 1, moveId = squatId, moveName = "Squat", reps = 8, weight = 60.0),
                WorkoutTemplateEntry(moveIdx = 1, setNo = 2, moveId = squatId, moveName = "Squat", reps = 8, weight = 60.0),
                WorkoutTemplateEntry(moveIdx = 2, setNo = 1, moveId = curlId, moveName = "Bicep Curl", reps = 10, weight = 12.5)
            )
        )
        assertTrue(sourceResult is TemplateUpsertResult.Saved)
        val sourceTemplateId = (sourceResult as TemplateUpsertResult.Saved).templateId

        val cloneId = workoutRepository.createRegimeTemplateClone(
            activeRegimeId = 1L,
            sourceTemplateId = sourceTemplateId,
            cloneName = "Regime — Leg Day"
        )

        // A flag left over from an earlier "more weight" request must not outlive the swap.
        workoutRepository.flagRegimeTemplateMoveForWeightUpdate(cloneId, squatId)

        assertTrue(workoutRepository.applyRegimeTemplateMoveSubstitution(cloneId, squatId, legPressId))

        val cloneEntries = workoutRepository.getTemplateEntries(cloneId)
        assertEquals(listOf(legPressId, legPressId, curlId), cloneEntries.map { it.moveId })
        assertEquals(listOf(8, 8, 10), cloneEntries.map { it.reps })
        assertEquals(listOf(0.0, 0.0, 12.5), cloneEntries.map { it.weight })
        assertNull(workoutRepository.getPendingRegimeTemplateWeightPrompt(cloneId, squatId))

        // The regime's source template is untouched — only the active regime's clone changes.
        assertEquals(
            listOf(squatId, squatId, curlId),
            workoutRepository.getTemplateEntries(sourceTemplateId).map { it.moveId }
        )
    }

    @Test
    fun regime_template_move_substitution_is_rejected_for_plain_templates() {
        val squatId = createMove("Squat")
        val legPressId = createMove("Leg Press")

        val result = workoutRepository.upsertTemplate(
            templateId = null,
            templateName = "Leg Day",
            entries = listOf(
                WorkoutTemplateEntry(moveIdx = 1, setNo = 1, moveId = squatId, moveName = "Squat", reps = 8, weight = 60.0)
            )
        )
        assertTrue(result is TemplateUpsertResult.Saved)
        val templateId = (result as TemplateUpsertResult.Saved).templateId

        assertFalse(workoutRepository.applyRegimeTemplateMoveSubstitution(templateId, squatId, legPressId))
        assertEquals(
            listOf(squatId),
            workoutRepository.getTemplateEntries(templateId).map { it.moveId }
        )
    }

    private fun createMove(name: String): Long {
        val result = moveRepository.addMove(name)
        assertEquals(MoveSaveResult.Saved, result)
        return moveRepository.getMoves(includeDisabled = true).first { it.name == name }.id
    }

    private fun updateWorkoutTimes(workoutId: Long, startedAtMillis: Long, endedAtMillis: Long) {
        dbHelper.writableDatabase.update(
            "workouts",
            ContentValues().apply {
                put("started_at", startedAtMillis)
                put("ended_at", endedAtMillis)
                put("duration_seconds", ((endedAtMillis - startedAtMillis) / 1000L).coerceAtLeast(0L))
            },
            "id = ?",
            arrayOf(workoutId.toString())
        )
    }

    companion object {
        private const val DB_NAME = "training_tracker.db"
    }
}

