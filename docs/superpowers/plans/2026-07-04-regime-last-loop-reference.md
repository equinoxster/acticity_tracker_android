# Regime "last loop" reference — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When performing a regime strength workout, pre-fill each set's reps/weight from what the user did for the same exercise + set number the last time this slot ran the same template (a previous loop), and show a "Last loop: R × W kg" caption — so they can beat it.

**Architecture:** The regime computes a per-set reference map at launch and hands it to the (otherwise regime-agnostic) workout. Two new nullable columns record which template each session ran, so the lookup is strictly like-for-like: substituted/first-loop/new-exercise → no reference → today's existing template pre-fill is unchanged.

**Tech Stack:** Kotlin, Jetpack Compose (Material3), raw SQLite via `TrainingDbHelper` (no Room), hand-rolled MVVM (`var uiState by mutableStateOf(...)`).

## Global Constraints

- Persistence is raw SQLite. Any schema change bumps `DB_VERSION` (currently 9) and adds an `onUpgrade` branch. — `data/TrainingDbHelper.kt`.
- Repositories are synchronous; ViewModels run them via `viewModelScope.launch { withContext(Dispatchers.IO) { ... } }`.
- ViewModel state is one immutable `data class ...UiState`; mutate only with `uiState = uiState.copy(...)`.
- Commits: no agent attribution, no `Co-Authored-By`, no "Generated with" trailers. Human-author voice. Commit often; do not push.
- Branch: `feature/regime-last-loop-reference` (already created off `development`).
- Scope is **strength only**. HIIT slots, normal template starts, and copy-from-history are untouched.
- Match key is `(move_id, set_no, side)`; reference is scoped to the same slot position + same template; when absent, fall back to the template's planned value.

**Test running:**
- JVM unit tests: `./gradlew :app:testDebugUnitTest --tests "<FQCN>"`
- Compile everything incl. instrumented sources: `./gradlew assembleDebug assembleDebugAndroidTest`
- Instrumented tests (need a connected device/emulator): `./gradlew connectedAndroidTest`. If no device is available, at minimum compile them via `assembleDebugAndroidTest` and note that the run is pending a device.

---

### Task 1: Schema — add template-id columns + v10 migration

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt` (`createRegimeTables` ~227–276, `onUpgrade` ~20–39, `DB_VERSION` 285)
- Test: `app/src/androidTest/java/fi/okko/training_calculator/data/RegimeReferenceInstrumentedTest.kt` (new)

**Interfaces:**
- Consumes: nothing.
- Produces: `active_regime.in_progress_template_id INTEGER` (nullable), `regime_log.fulfilled_template_id INTEGER` (nullable), `DB_VERSION = 10`.

- [ ] **Step 1: Write the failing test** — new file asserting both columns exist on a freshly-created DB.

```kotlin
package fi.okko.training_calculator.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RegimeReferenceInstrumentedTest {

    private lateinit var dbHelper: TrainingDbHelper

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(DB_NAME)
        dbHelper = TrainingDbHelper(context)
    }

    @After
    fun tearDown() {
        dbHelper.close()
    }

    private fun columnNames(table: String): Set<String> {
        val cols = mutableSetOf<String>()
        dbHelper.readableDatabase.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            while (c.moveToNext()) cols += c.getString(nameIdx)
        }
        return cols
    }

    @Test
    fun regime_tables_carry_performed_template_id_columns() {
        assertTrue(columnNames("active_regime").contains("in_progress_template_id"))
        assertTrue(columnNames("regime_log").contains("fulfilled_template_id"))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew connectedAndroidTest --tests "fi.okko.training_calculator.data.RegimeReferenceInstrumentedTest"` (or `assembleDebugAndroidTest` then run on device)
Expected: FAIL — assertion false (columns absent). If no device: it compiles but the run is pending; proceed and re-run after Step 4.

- [ ] **Step 3: Add the columns, migration branch, and version bump**

In `createRegimeTables`, add the column to the `active_regime` CREATE (after `in_progress_hiit_workout_id INTEGER`):

```kotlin
                in_progress_workout_id INTEGER,
                in_progress_hiit_workout_id INTEGER,
                in_progress_template_id INTEGER
```

and to the `regime_log` CREATE (after `hiit_workout_id INTEGER`):

```kotlin
                workout_id INTEGER,
                hiit_workout_id INTEGER,
                fulfilled_template_id INTEGER,
                label TEXT NOT NULL,
```

Add an `onUpgrade` branch after the `oldVersion < 9` block:

```kotlin
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE active_regime ADD COLUMN in_progress_template_id INTEGER")
            db.execSQL("ALTER TABLE regime_log ADD COLUMN fulfilled_template_id INTEGER")
        }
```

Bump the version:

```kotlin
        private const val DB_VERSION = 10
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew connectedAndroidTest --tests "fi.okko.training_calculator.data.RegimeReferenceInstrumentedTest"`
Expected: PASS. (No device: `./gradlew assembleDebugAndroidTest` must succeed; mark the run pending.)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt \
        app/src/androidTest/java/fi/okko/training_calculator/data/RegimeReferenceInstrumentedTest.kt
git commit -m "Add performed-template-id columns to regime tables (DB v10)"
```

---

### Task 2: Reference value types + `WorkoutRepository.getLastLoopSetReference`

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/Models.kt` (after `MoveOverloadHint` ~254)
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt` (near `getWorkoutEntries` ~291)
- Test: `app/src/androidTest/java/fi/okko/training_calculator/data/WorkoutRepositoryInstrumentedTest.kt` (add a test)

**Interfaces:**
- Consumes: `WorkoutRepository.getWorkoutEntries(workoutId): List<WorkoutEntryItem>` (existing), `MoveSide`, `TrackingMode`.
- Produces:
  - `data class LastLoopSet(val reps: Int, val weight: Double)`
  - `data class LastLoopSetKey(val moveId: Long, val setNo: Int, val side: MoveSide)`
  - `fun WorkoutRepository.getLastLoopSetReference(workoutId: Long): Map<LastLoopSetKey, LastLoopSet>`

- [ ] **Step 1: Write the failing test** — add to `WorkoutRepositoryInstrumentedTest` (it already has `createMove`, `moveRepository`, `workoutRepository`, `startWorkout`, `addWorkoutEntry`, `endWorkout`).

```kotlin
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
```

(Add the import `import org.junit.Assert.assertEquals` if not already present — it is, per the file header.)

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew assembleDebugAndroidTest`
Expected: FAIL — unresolved reference `getLastLoopSetReference` / `LastLoopSet` / `LastLoopSetKey` (compile error).

- [ ] **Step 3: Add the types and the repository function**

In `Models.kt`, after the `MoveOverloadHint` data class:

```kotlin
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
```

In `WorkoutRepository.kt`, immediately after `getWorkoutEntries` (after its closing brace ~291):

```kotlin
    /**
     * Builds a lookup of the reps/weight performed in [workoutId], keyed by (move, set number,
     * side), for seeding "what you did last loop" prefill in a later regime workout. Time-tracked
     * entries are skipped (no reps/weight). On the rare duplicate key — the same move used in two
     * groups with the same set number — the later entry wins.
     */
    fun getLastLoopSetReference(workoutId: Long): Map<LastLoopSetKey, LastLoopSet> {
        return getWorkoutEntries(workoutId)
            .filter { it.trackingMode == TrackingMode.WEIGHT }
            .associate { entry ->
                LastLoopSetKey(entry.moveId, entry.setNo, entry.side) to
                    LastLoopSet(entry.reps, entry.weight)
            }
    }
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew connectedAndroidTest --tests "fi.okko.training_calculator.data.WorkoutRepositoryInstrumentedTest.last_loop_reference_maps_move_and_set_to_reps_and_weight"`
Expected: PASS. (No device: `./gradlew assembleDebugAndroidTest` succeeds; run pending.)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/Models.kt \
        app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt \
        app/src/androidTest/java/fi/okko/training_calculator/data/WorkoutRepositoryInstrumentedTest.kt
git commit -m "Add getLastLoopSetReference: per-set reps/weight map for a workout"
```

---

### Task 3: RegimeRepository — persist template id + previous-loop lookup

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/Models.kt` (`ActiveRegime` ~330–345)
- Modify: `app/src/main/java/fi/okko/training_calculator/data/RegimeRepository.kt` (`beginFulfillment` ~239, `advanceFulfilled` ~381, `readActiveRegime` ~440, `ActiveRegimeRow` ~549; add new lookup)
- Modify: `app/src/main/java/fi/okko/training_calculator/regime/RegimeViewModel.kt` (`launchFulfillment` call site ~187 — keep compiling)
- Test: `app/src/androidTest/java/fi/okko/training_calculator/data/RegimeReferenceInstrumentedTest.kt` (add a test)

**Interfaces:**
- Consumes: `RegimeRepository.startRegime`, `upsertRegimeTemplate`, `recordInProgressWorkoutId`, `onWorkoutCompleted` (existing); `WorkoutRepository.upsertTemplate`, `startWorkout`, `addWorkoutEntry`, `endWorkout` (existing); `RegimeSlot(slotIndex, kind, templateId, gapDays)`, `RegimeSlotKind.STRENGTH`.
- Produces:
  - `beginFulfillment(kind: RegimeSlotKind, templateId: Long?, label: String): Boolean` (signature gains `templateId`)
  - `ActiveRegime.inProgressTemplateId: Long?`
  - `fun findPreviousLoopStrengthWorkoutId(templateId: Long): Long?`

- [ ] **Step 1: Write the failing test** — add to `RegimeReferenceInstrumentedTest`. Needs `MoveRepository`, `WorkoutRepository`, `RegimeRepository`. Extend the class `@Before` to build all three (add fields + init), then the test:

Add fields + setup (replace the `setup()` body so the three repos exist):

```kotlin
    private lateinit var moveRepository: MoveRepository
    private lateinit var workoutRepository: WorkoutRepository
    private lateinit var regimeRepository: RegimeRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase(DB_NAME)
        dbHelper = TrainingDbHelper(context)
        moveRepository = MoveRepository(dbHelper)
        workoutRepository = WorkoutRepository(dbHelper)
        regimeRepository = RegimeRepository(dbHelper)
    }
```

Test:

```kotlin
    private fun createMove(name: String): Long {
        moveRepository.addMove(name)
        return moveRepository.getMoves(includeDisabled = true).first { it.name == name }.id
    }

    @Test
    fun previous_loop_lookup_is_like_for_like_by_template() {
        // A move + two strength templates.
        val squatId = createMove("Back Squat")
        val entries = listOf(WorkoutTemplateEntry(1, 1, squatId, "Back Squat", reps = 5, weight = 60.0))
        val t1 = (workoutRepository.upsertTemplate(null, "Push A", entries) as TemplateUpsertResult.Saved).templateId
        val t2 = (workoutRepository.upsertTemplate(null, "Pull A", entries) as TemplateUpsertResult.Saved).templateId

        // A regime of 2 loops with a single strength slot pointing at t1.
        val regimeId = (regimeRepository.upsertRegimeTemplate(
            id = null, name = "Split", totalLoops = 2, loopGapDays = 1,
            slots = listOf(RegimeSlot(slotIndex = 0, kind = RegimeSlotKind.STRENGTH, templateId = t1, gapDays = 0))
        ) as RegimeTemplateUpsertResult.Saved).regimeTemplateId
        regimeRepository.startRegime(regimeId, startDayMillis = 1_000)

        // Perform loop 1 with the scheduled template t1.
        assertTrue(regimeRepository.beginFulfillment(RegimeSlotKind.STRENGTH, t1, "Push A"))
        val loop1Workout = workoutRepository.startWorkout(startedAtMillis = 2_000)
        regimeRepository.recordInProgressWorkoutId(loop1Workout)
        workoutRepository.addWorkoutEntry(loop1Workout, squatId, reps = 5, weight = 60.0)
        workoutRepository.endWorkout(loop1Workout)
        assertTrue(regimeRepository.onWorkoutCompleted(loop1Workout, completedAtMillis = 3_000))

        // Now on loop 2, slot 0: same template t1 matches, other template t2 does not.
        assertEquals(loop1Workout, regimeRepository.findPreviousLoopStrengthWorkoutId(t1))
        assertNull(regimeRepository.findPreviousLoopStrengthWorkoutId(t2))
    }
```

Add imports at the top of the test file: `import org.junit.Assert.assertEquals`, `import org.junit.Assert.assertNull`.

(`WorkoutRepository.getMoves()` is the existing move reader used to resolve the created move's id; if the exact name differs, use whatever list reader `WorkoutRepositoryInstrumentedTest` uses to get move ids — `moveRepository` returns the id from `addMove`'s result, so alternatively read it from that result.)

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew assembleDebugAndroidTest`
Expected: FAIL — unresolved `findPreviousLoopStrengthWorkoutId`, and `beginFulfillment` arity mismatch (compile error).

- [ ] **Step 3: Persist the template id and add the lookup**

In `Models.kt`, add to `ActiveRegime` (after `inProgressHiitWorkoutId`):

```kotlin
    val inProgressWorkoutId: Long?,
    val inProgressHiitWorkoutId: Long?,
    val inProgressTemplateId: Long?,
    val slots: List<RegimeSlotView>
```

In `RegimeRepository.kt`:

`beginFulfillment` — gain `templateId` and store it (also store null when re-arming is not applicable is fine; store the passed value):

```kotlin
    fun beginFulfillment(kind: RegimeSlotKind, templateId: Long?, label: String): Boolean {
        val db = dbHelper.writableDatabase
        val active = readActiveRegime(db) ?: return false
        if (active.inProgressKind != null && isBoundWorkoutOpen(db, active)) return false
        db.update(
            "active_regime",
            ContentValues().apply {
                put("in_progress_kind", kind.name)
                put("in_progress_label", label)
                if (templateId != null) put("in_progress_template_id", templateId)
                else putNull("in_progress_template_id")
                putNull("in_progress_workout_id")
                putNull("in_progress_hiit_workout_id")
            },
            "id = ?",
            arrayOf(active.id.toString())
        )
        return true
    }
```

`cancelInProgressFulfillment` — also null the new column (it clears the armed state). Add `putNull("in_progress_template_id")` alongside the other `putNull`s in that function (~294–301).

`advanceFulfilled` — write `fulfilled_template_id` from the active row's `inProgressTemplateId`, and clear `in_progress_template_id` on advance. In the `regime_log` insert `ContentValues` (~399–408) add before `put("label", label)`:

```kotlin
                        if (active.inProgressTemplateId != null)
                            put("fulfilled_template_id", active.inProgressTemplateId)
                        else putNull("fulfilled_template_id")
```

In the same function's `values` block that clears in-progress state (~418–423) add:

```kotlin
                    putNull("in_progress_template_id")
```

`readActiveRegime` — read the new column. Add `in_progress_template_id` to the SELECT list (append after `in_progress_hiit_workout_id`, becoming column index 13):

```kotlin
            SELECT id, name, total_loops, loop_gap_days, started_at, current_loop, current_slot_index,
                   current_slot_due_at, status, in_progress_kind, in_progress_label,
                   in_progress_workout_id, in_progress_hiit_workout_id, in_progress_template_id
            FROM active_regime LIMIT 1
```

Add to the `ActiveRegimeRow(...)` construction (~451–465):

```kotlin
                inProgressHiitWorkoutId = if (cursor.isNull(12)) null else cursor.getLong(12),
                inProgressTemplateId = if (cursor.isNull(13)) null else cursor.getLong(13)
```

Add the field to the private `ActiveRegimeRow` data class (~549–563):

```kotlin
        val inProgressWorkoutId: Long?,
        val inProgressHiitWorkoutId: Long?,
        val inProgressTemplateId: Long?
```

Add to the `ActiveRegime(...)` construction at the end of `readActiveRegime` (~491–506):

```kotlin
            inProgressWorkoutId = base.inProgressWorkoutId,
            inProgressHiitWorkoutId = base.inProgressHiitWorkoutId,
            inProgressTemplateId = base.inProgressTemplateId,
            slots = slots
```

Add the new lookup function (place it near `getRegimeLog`, ~508):

```kotlin
    /**
     * The workout id from the most recent prior loop that fulfilled the current slot with the same
     * template as [templateId]. Returns null when there was no like-for-like prior loop (first loop,
     * a substituted session, or an unguided workout) — the caller then shows no reference.
     */
    fun findPreviousLoopStrengthWorkoutId(templateId: Long): Long? {
        val db = dbHelper.readableDatabase
        val active = readActiveRegime(db) ?: return null
        db.rawQuery(
            """
            SELECT workout_id FROM regime_log
            WHERE active_regime_id = ?
              AND slot_index = ?
              AND fulfilled_kind = 'STRENGTH'
              AND fulfilled_template_id = ?
              AND loop_no < ?
              AND workout_id IS NOT NULL
            ORDER BY loop_no DESC, id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                active.id.toString(),
                active.currentSlotIndex.toString(),
                templateId.toString(),
                active.currentLoop.toString()
            )
        ).use { cursor ->
            return if (cursor.moveToNext()) cursor.getLong(0) else null
        }
    }
```

In `RegimeViewModel.kt`, keep it compiling: update the `beginFulfillment` call in `launchFulfillment` (~187) to pass `templateId`:

```kotlin
            val armed = withContext(Dispatchers.IO) { regimeRepository.beginFulfillment(kind, templateId, label) }
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew connectedAndroidTest --tests "fi.okko.training_calculator.data.RegimeReferenceInstrumentedTest"`
Expected: PASS (both tests). (No device: `./gradlew assembleDebugAndroidTest` succeeds; run pending.)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/Models.kt \
        app/src/main/java/fi/okko/training_calculator/data/RegimeRepository.kt \
        app/src/main/java/fi/okko/training_calculator/regime/RegimeViewModel.kt \
        app/src/androidTest/java/fi/okko/training_calculator/data/RegimeReferenceInstrumentedTest.kt
git commit -m "Track performed template per slot; add previous-loop like-for-like lookup"
```

---

### Task 4: Pure prefill helper + WorkoutViewModel plumbing

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutSetPlanner.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt` (`WorkoutUiState` ~34–107, `clearedStandardSession` ~842, `startWorkoutFromTemplate` ~914, `startCopyModeWorkout` ~932, `addSetEntry` ~1122–1158)
- Test: `app/src/test/java/fi/okko/training_calculator/workout/WorkoutSetPlannerTest.kt` (new, JVM)

**Interfaces:**
- Consumes: `LastLoopSet`, `LastLoopSetKey`, `MoveSide` (Task 2); `WorkoutTemplateEntry`.
- Produces:
  - `WorkoutSetPlanner.lastLoopSetFor(reference: Map<LastLoopSetKey, LastLoopSet>?, moveId: Long, setNo: Int, side: MoveSide): LastLoopSet?`
  - `WorkoutUiState.lastLoopReference: Map<LastLoopSetKey, LastLoopSet>?`
  - `WorkoutUiState.currentLastLoopSet: LastLoopSet?`
  - `startWorkoutFromTemplate(templateId: Long, lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null)`

- [ ] **Step 1: Write the failing test** — new JVM test for the pure helper.

```kotlin
package fi.okko.training_calculator.workout

import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
import fi.okko.training_calculator.data.MoveSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutSetPlannerTest {

    private val reference = mapOf(
        LastLoopSetKey(moveId = 7, setNo = 1, side = MoveSide.BOTH) to LastLoopSet(5, 60.0),
        LastLoopSetKey(moveId = 9, setNo = 1, side = MoveSide.LEFT) to LastLoopSet(8, 12.5)
    )

    @Test
    fun null_reference_returns_null() {
        assertNull(WorkoutSetPlanner.lastLoopSetFor(null, 7, 1, MoveSide.BOTH))
    }

    @Test
    fun bilateral_lookup_matches_both_via_side_fallback() {
        // A bilateral move logs BOTH; the field defaults to LEFT — fallback must still find it.
        assertEquals(LastLoopSet(5, 60.0), WorkoutSetPlanner.lastLoopSetFor(reference, 7, 1, MoveSide.LEFT))
    }

    @Test
    fun unilateral_lookup_prefers_exact_side() {
        assertEquals(LastLoopSet(8, 12.5), WorkoutSetPlanner.lastLoopSetFor(reference, 9, 1, MoveSide.LEFT))
    }

    @Test
    fun missing_set_returns_null() {
        assertNull(WorkoutSetPlanner.lastLoopSetFor(reference, 7, 2, MoveSide.BOTH))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.workout.WorkoutSetPlannerTest"`
Expected: FAIL — unresolved `lastLoopSetFor`.

- [ ] **Step 3: Implement the helper and wire the ViewModel**

Replace `WorkoutSetPlanner.kt` with:

```kotlin
package fi.okko.training_calculator.workout

import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
import fi.okko.training_calculator.data.MoveSide

object WorkoutSetPlanner {
    fun shouldReusePreviousSet(previousMoveId: Long?, selectedMoveId: Long): Boolean {
        return previousMoveId != null && previousMoveId == selectedMoveId
    }

    /**
     * Resolves the previous-loop reference for a planned set: an exact side match first, then a
     * BOTH (bilateral) entry. Returns null when there is no reference (first loop, substituted slot,
     * or a new exercise) so callers keep their existing template prefill.
     */
    fun lastLoopSetFor(
        reference: Map<LastLoopSetKey, LastLoopSet>?,
        moveId: Long,
        setNo: Int,
        side: MoveSide
    ): LastLoopSet? {
        if (reference == null) return null
        return reference[LastLoopSetKey(moveId, setNo, side)]
            ?: reference[LastLoopSetKey(moveId, setNo, MoveSide.BOTH)]
    }
}
```

In `WorkoutViewModel.kt`:

Add imports near the top (with the other `data` imports):

```kotlin
import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
```

Add the field to `WorkoutUiState` (after `moveOverloadHint` at ~86, inside the constructor param list):

```kotlin
    val moveOverloadHint: fi.okko.training_calculator.data.MoveOverloadHint? = null,
    val lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null
```

Add a computed property inside `WorkoutUiState` (next to `isCopyModeActive`, ~101):

```kotlin
    /** Previous-loop performance for the set currently being logged in copy mode, if any. */
    val currentLastLoopSet: LastLoopSet?
        get() {
            val planned = remainingTemplateEntries.firstOrNull() ?: return null
            return WorkoutSetPlanner.lastLoopSetFor(lastLoopReference, planned.moveId, planned.setNo, selectedSide)
        }
```

Add a private prefill helper in the `WorkoutViewModel` class (place near `startCopyModeWorkout`):

```kotlin
    /** Reps/weight strings for [entry], seeded from [reference] when a like-for-like set exists. */
    private fun seededPrefill(
        entry: WorkoutTemplateEntry,
        side: MoveSide,
        reference: Map<LastLoopSetKey, LastLoopSet>?
    ): Pair<String, String> {
        val ref = WorkoutSetPlanner.lastLoopSetFor(reference, entry.moveId, entry.setNo, side)
        return (ref?.reps ?: entry.reps).toString() to (ref?.weight ?: entry.weight).toString()
    }
```

Clear the reference on every new session — add to `clearedStandardSession()` (~842–862):

```kotlin
        moveOverloadHint = null,
        lastLoopReference = null,
        nowMillis = System.currentTimeMillis()
```

`startWorkoutFromTemplate` — accept and forward the reference:

```kotlin
    fun startWorkoutFromTemplate(templateId: Long, lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null) {
        if (uiState.isAnyWorkoutActive) {
            uiState = uiState.copy(inlineError = "Finish the current workout before starting from template.")
            return
        }

        viewModelScope.launch {
            val templateEntries = withContext(Dispatchers.IO) {
                workoutRepository.getTemplateEntries(templateId)
            }
            if (templateEntries.isEmpty()) {
                uiState = uiState.copy(inlineError = "Selected template has no entries.")
                return@launch
            }
            startCopyModeWorkout(
                templateEntries,
                copiedFromTemplateId = templateId,
                lastLoopReference = lastLoopReference
            )
        }
    }
```

`startCopyModeWorkout` — accept the reference, seed the first entry from it, store it:

```kotlin
    private suspend fun startCopyModeWorkout(
        entries: List<WorkoutTemplateEntry>,
        copiedFromWorkoutId: Long? = null,
        copiedFromTemplateId: Long? = null,
        lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null
    ) {
        val startMillis = System.currentTimeMillis()
        val workoutId = withContext(Dispatchers.IO) { workoutRepository.startWorkout(startMillis) }
        val first = entries.first()
        val (firstReps, firstWeight) = seededPrefill(first, MoveSide.LEFT, lastLoopReference)
        uiState = uiState.clearedStandardSession().copy(
            selectedWorkoutMode = WorkoutMode.STANDARD,
            activeWorkoutId = workoutId,
            workoutStartMillis = startMillis,
            selectedMoveId = first.moveId,
            repsInput = firstReps,
            weightInput = firstWeight,
            durationInput = if (first.durationSeconds > 0) first.durationSeconds.toString() else "",
            copiedFromWorkoutId = copiedFromWorkoutId,
            copiedFromTemplateId = copiedFromTemplateId,
            remainingTemplateEntries = entries,
            lastLoopReference = lastLoopReference
        )
        startTimer()
    }
```

`addSetEntry` — seed the two copy-mode prefill points. In the not-advanced branch (~1126–1132):

```kotlin
                if (!advance) {
                    val planned = uiState.remainingTemplateEntries.first()
                    val (reps, weight) = seededPrefill(planned, uiState.selectedSide, uiState.lastLoopReference)
                    uiState = uiState.copy(
                        repsInput = reps,
                        weightInput = weight,
                        durationInput = if (planned.durationSeconds > 0) planned.durationSeconds.toString() else "",
                        inlineError = null
                    )
                } else {
```

In the advance-to-next branch (~1148–1157):

```kotlin
                    } else {
                        val next = remaining.first()
                        val (reps, weight) = seededPrefill(next, MoveSide.LEFT, uiState.lastLoopReference)
                        uiState = uiState.copy(
                            remainingTemplateEntries = remaining,
                            selectedMoveId = next.moveId,
                            repsInput = reps,
                            weightInput = weight,
                            durationInput = if (next.durationSeconds > 0) next.durationSeconds.toString() else "",
                            selectedSide = MoveSide.LEFT,
                            inlineError = null
                        )
                    }
```

(Leave `addExtraSetInCopyMode` untouched — extra sets fall outside the planned positions and keep template/previous-value behavior.)

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.workout.WorkoutSetPlannerTest"`
Expected: PASS. Then `./gradlew assembleDebug` — Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutSetPlanner.kt \
        app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt \
        app/src/test/java/fi/okko/training_calculator/workout/WorkoutSetPlannerTest.kt
git commit -m "Seed regime workout prefill from a last-loop reference map"
```

---

### Task 5: Wire the reference through the regime launch

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/regime/RegimeViewModel.kt` (`RegimeLaunchRequest` ~29, `launchFulfillment` ~185)
- Modify: `app/src/main/java/fi/okko/training_calculator/MainActivity.kt` (launch effect ~161–167)

**Interfaces:**
- Consumes: `RegimeRepository.findPreviousLoopStrengthWorkoutId` (Task 3), `WorkoutRepository.getLastLoopSetReference` (Task 2), `WorkoutViewModel.startWorkoutFromTemplate(templateId, lastLoopReference)` (Task 4).
- Produces: `RegimeLaunchRequest.lastLoopReference: Map<LastLoopSetKey, LastLoopSet>?`.

- [ ] **Step 1: Extend the launch request and compute the reference**

In `RegimeViewModel.kt`, add imports:

```kotlin
import fi.okko.training_calculator.data.LastLoopSet
import fi.okko.training_calculator.data.LastLoopSetKey
```

Extend `RegimeLaunchRequest`:

```kotlin
/** One-shot request to start today's workout; consumed by MainActivity when handled. */
data class RegimeLaunchRequest(
    val kind: RegimeSlotKind,
    val templateId: Long?,
    val lastLoopReference: Map<LastLoopSetKey, LastLoopSet>? = null
)
```

Rewrite `launchFulfillment` to compute the reference in the same IO block (only for strength with a real template):

```kotlin
    private fun launchFulfillment(kind: RegimeSlotKind, templateId: Long?, label: String) {
        viewModelScope.launch {
            val (armed, reference) = withContext(Dispatchers.IO) {
                val didArm = regimeRepository.beginFulfillment(kind, templateId, label)
                val ref = if (didArm && kind == RegimeSlotKind.STRENGTH && templateId != null) {
                    regimeRepository.findPreviousLoopStrengthWorkoutId(templateId)
                        ?.let { workoutRepository.getLastLoopSetReference(it) }
                } else {
                    null
                }
                didArm to ref
            }
            uiState = if (armed) {
                uiState.copy(
                    pendingLaunch = RegimeLaunchRequest(kind, templateId, reference),
                    launchWorkoutVersion = uiState.launchWorkoutVersion + 1,
                    isSubstitutePickerOpen = false
                )
            } else {
                // The slot workout is already running; re-arming would sever its binding.
                uiState.copy(
                    message = "Finish or discard the active workout first.",
                    isSubstitutePickerOpen = false
                )
            }
        }
    }
```

- [ ] **Step 2: Pass the reference into the workout launch**

In `MainActivity.kt`, update the strength branch of the launch effect (~164):

```kotlin
                    launch.kind == RegimeSlotKind.HIIT && launch.templateId != null ->
                        workoutViewModel.startHiitWorkoutFromTemplate(launch.templateId)
                    launch.templateId != null ->
                        workoutViewModel.startWorkoutFromTemplate(launch.templateId, launch.lastLoopReference)
                    else -> workoutViewModel.startWorkout()
```

- [ ] **Step 3: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/regime/RegimeViewModel.kt \
        app/src/main/java/fi/okko/training_calculator/MainActivity.kt
git commit -m "Compute and thread last-loop reference from regime launch to workout"
```

---

### Task 6: Show the "Last loop" caption by the input fields

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt` (~423–451, the reps/weight input area)

**Interfaces:**
- Consumes: `WorkoutUiState.currentLastLoopSet` (Task 4), `formatWeightKg` (already imported/used at ~390).
- Produces: UI only.

- [ ] **Step 1: Add the caption above the reps/weight row**

Insert immediately before the `Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ... reps/weight ... }` inside the `else` branch of `if (uiState.isSelectedMoveTimeTracked)` (~432):

```kotlin
    } else {
        val lastLoop = uiState.currentLastLoopSet
        if (lastLoop != null) {
            Text(
                "Last loop: ${lastLoop.reps} × ${formatWeightKg(lastLoop.weight)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
```

(The caption renders only in copy mode with a real reference, since `currentLastLoopSet` requires a planned entry and a non-null map.)

- [ ] **Step 2: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt
git commit -m "Show last-loop reps/weight caption by the workout input fields"
```

---

### Task 7: Round-trip the new columns through XML backup

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/XmlBackupService.kt` (`convertTypes`: `active_regime` ~289–308, `regime_log` ~320–330)
- Test: `app/src/androidTest/java/fi/okko/training_calculator/data/RegimeReferenceInstrumentedTest.kt` (add a test)

**Interfaces:**
- Consumes: `XmlBackupService.exportToBytes(): Result<ByteArray>`, `importFromBytes(bytes): Result<Unit>` (existing).
- Produces: `regime_log.fulfilled_template_id` survives export→import; `active_regime.in_progress_template_id` is intentionally cleared on import (like the other in-progress fields).

- [ ] **Step 1: Write the failing test** — add to `RegimeReferenceInstrumentedTest` (extends the Task 3 setup; also needs an `XmlBackupService`). Add a field and build it in `setup()`:

```kotlin
    private lateinit var backupService: fi.okko.training_calculator.sync.XmlBackupService
    // in setup() (the `context` local is already there):
    //   backupService = fi.okko.training_calculator.sync.XmlBackupService(context, dbHelper)
```

Test — reuse the Task 3 scenario to produce a `regime_log` row carrying `fulfilled_template_id`, then round-trip and assert it survives:

```kotlin
    @Test
    fun backup_round_trip_preserves_fulfilled_template_id() {
        val moveId = createMove("Deadlift")
        val entries = listOf(WorkoutTemplateEntry(1, 1, moveId, "Deadlift", reps = 3, weight = 100.0))
        val t1 = (workoutRepository.upsertTemplate(null, "Legs", entries) as TemplateUpsertResult.Saved).templateId
        val regimeId = (regimeRepository.upsertRegimeTemplate(
            id = null, name = "Solo", totalLoops = 2, loopGapDays = 1,
            slots = listOf(RegimeSlot(0, RegimeSlotKind.STRENGTH, t1, gapDays = 0))
        ) as RegimeTemplateUpsertResult.Saved).regimeTemplateId
        regimeRepository.startRegime(regimeId, startDayMillis = 1_000)
        regimeRepository.beginFulfillment(RegimeSlotKind.STRENGTH, t1, "Legs")
        val w = workoutRepository.startWorkout(startedAtMillis = 2_000)
        regimeRepository.recordInProgressWorkoutId(w)
        workoutRepository.addWorkoutEntry(w, moveId, reps = 3, weight = 100.0)
        workoutRepository.endWorkout(w)
        regimeRepository.onWorkoutCompleted(w, completedAtMillis = 3_000)

        val bytes = backupService.exportToBytes().getOrThrow()
        backupService.importFromBytes(bytes).getOrThrow()

        // After restore, the active regime is on loop 2 again; the like-for-like lookup only
        // works if fulfilled_template_id round-tripped.
        assertEquals(w, regimeRepository.findPreviousLoopStrengthWorkoutId(t1))
    }
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew connectedAndroidTest --tests "fi.okko.training_calculator.data.RegimeReferenceInstrumentedTest.backup_round_trip_preserves_fulfilled_template_id"`
Expected: FAIL — `findPreviousLoopStrengthWorkoutId` returns null because `regime_log.fulfilled_template_id` was dropped on import. (No device: skip to Step 3 and verify after.)

- [ ] **Step 3: Preserve/clear the columns in `convertTypes`**

In the `"active_regime"` branch, alongside the other cleared in-progress fields (~304–307), add:

```kotlin
                converted.putNull("in_progress_workout_id")
                converted.putNull("in_progress_hiit_workout_id")
                converted.putNull("in_progress_template_id")
```

In the `"regime_log"` branch, after `hiit_workout_id` (~327):

```kotlin
                converted.put("hiit_workout_id", values.getAsString("hiit_workout_id")?.toLongOrNull())
                converted.put("fulfilled_template_id", values.getAsString("fulfilled_template_id")?.toLongOrNull())
```

(Export needs no change — `writeTable` dumps all columns via `SELECT *`. `toLongOrNull()` yields null for old backups missing the column, matching the "no reference for pre-v10 data" behavior.)

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew connectedAndroidTest --tests "fi.okko.training_calculator.data.RegimeReferenceInstrumentedTest.backup_round_trip_preserves_fulfilled_template_id"`
Expected: PASS. (No device: `./gradlew assembleDebugAndroidTest` succeeds; run pending.)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/sync/XmlBackupService.kt \
        app/src/androidTest/java/fi/okko/training_calculator/data/RegimeReferenceInstrumentedTest.kt
git commit -m "Round-trip fulfilled_template_id through XML backup"
```

---

## Final verification

- [ ] `./gradlew :app:testDebugUnitTest` — all JVM unit tests pass.
- [ ] `./gradlew assembleDebug assembleDebugAndroidTest` — main + instrumented sources compile.
- [ ] `./gradlew lint` — no new errors introduced by the change.
- [ ] If a device/emulator is available: `./gradlew connectedAndroidTest` — `RegimeReferenceInstrumentedTest` + `WorkoutRepositoryInstrumentedTest` pass. If not, record that instrumented runs are pending a device.
- [ ] Manual smoke (device): start a 2-loop regime with a strength slot; complete loop 1 with some reps/weight; on loop 2 the fields pre-fill from loop 1 and show "Last loop: R × W kg". Substitute the slot on loop 2 → no caption, template pre-fill. First loop → no caption.

## Self-review notes

- **Spec coverage:** §2 schema → Task 1; §3 lookup → Task 3 (+ Task 2 map); §4 wiring → Task 5; §5 prefill/caption → Tasks 4 & 6; §4.2 backup → Task 7; §8 tests → Tasks 1–4, 7. All covered.
- **Type consistency:** `getLastLoopSetReference`, `findPreviousLoopStrengthWorkoutId`, `lastLoopSetFor`, `lastLoopReference`, `currentLastLoopSet`, `seededPrefill`, `RegimeLaunchRequest.lastLoopReference`, `beginFulfillment(kind, templateId, label)` — names match across tasks.
- **Known limitation (spec §7):** same move used twice in one template with the same set number collides on `(move_id, set_no, side)`; `associate` keeps the later entry. Accepted.
