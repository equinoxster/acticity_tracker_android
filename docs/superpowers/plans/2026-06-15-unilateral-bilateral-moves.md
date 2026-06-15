# Unilateral / Bilateral Moves Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let moves be bilateral (both limbs) or unilateral (one limb at a time, logged left-then-right as one set), and account for it in logging, stats, history, sync, and the Go backup server.

**Architecture:** Add `laterality` to moves and a per-effort `side` column to `workout_entries`. Left/Right efforts of one unilateral set share a `set_no` so a pair counts as one set; strength PRs stay per-entry (per side), volume sums entries (both sides). A new asymmetry view compares sides. Switching a move to unilateral rewrites its history (split each `BOTH` set into L+R). The same fields flow through XML backup, the REST contract, and the Go server (where workout entries are JSONB, so `side` rides along; `moves.laterality` needs a real column).

**Tech Stack:** Kotlin + Jetpack Compose (Material3), raw SQLite (`SQLiteOpenHelper`), manual MVVM; Go (pgx, goose migrations, testcontainers).

**Spec:** `docs/superpowers/specs/2026-06-15-unilateral-bilateral-moves-design.md`

**Build/verify commands:**
- Android compile: `./gradlew assembleDebug`
- Android JVM tests: `./gradlew test`
- Go (in `../training-calculator-backup`): `go build ./...` and `go test ./...`

> **Testing note:** This codebase exercises most repository/DB logic through instrumented tests (need a device/emulator). Where pure logic can be extracted it is unit-tested on the JVM (the set-numbering rule and imbalance math). Otherwise each task verifies via `./gradlew assembleDebug`. Go has real unit/integration tests (testcontainers needs Docker).

---

## Phase 1 — Android data model & migration

### Task 1: Enums and model fields

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/Models.kt`

- [ ] **Step 1: Add enums** near the top of `Models.kt` (after `MovementGroup`):

```kotlin
enum class Laterality { BILATERAL, UNILATERAL }

enum class MoveSide { BOTH, LEFT, RIGHT }
```

- [ ] **Step 2: Add `laterality` to `MoveItem`:**

```kotlin
data class MoveItem(
    val id: Long,
    val name: String,
    val isEnabled: Boolean,
    val isUsed: Boolean,
    val weightNote: String = "",
    val movementHeight: MovementHeight = MovementHeight.LOWER,
    val movementGroup: MovementGroup = MovementGroup.LEGS,
    val laterality: Laterality = Laterality.BILATERAL
)
```

- [ ] **Step 3: Add `side` to `WorkoutEntryItem`:**

```kotlin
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
    val side: MoveSide = MoveSide.BOTH
)
```

- [ ] **Step 4: Add asymmetry models** at the end of `Models.kt`:

```kotlin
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
```

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/Models.kt
git commit -m "Add Laterality/MoveSide enums and model fields"
```

### Task 2: DB schema v7 + migration

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt`

- [ ] **Step 1: Bump version.** Change `private const val DB_VERSION = 6` to `7`.

- [ ] **Step 2: Add columns to `createCoreTables`.** In the `CREATE TABLE moves` block add after `movement_group`:

```sql
                laterality TEXT NOT NULL DEFAULT 'BILATERAL',
```

In the `CREATE TABLE workout_entries` block add after `weight REAL NOT NULL,`:

```sql
                side TEXT NOT NULL DEFAULT 'BOTH',
```

- [ ] **Step 3: Add upgrade branch** in `onUpgrade`, after the `oldVersion < 6` block:

```kotlin
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE moves ADD COLUMN laterality TEXT NOT NULL DEFAULT 'BILATERAL'")
            db.execSQL("ALTER TABLE workout_entries ADD COLUMN side TEXT NOT NULL DEFAULT 'BOTH'")
        }
```

- [ ] **Step 4: Compile** — `./gradlew assembleDebug` (expect BUILD SUCCESSFUL).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt
git commit -m "Add laterality/side columns, bump DB_VERSION to 7"
```

---

## Phase 2 — Move editor (set laterality)

### Task 3: MoveRepository laterality read/write

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/MoveRepository.kt`

- [ ] **Step 1: Read laterality in `getMoves`.** Add to the SELECT list:

```sql
                    COALESCE(m.laterality, 'BILATERAL') as laterality,
```

(place it before `weight_note`; renumber the cursor indices below). After change the column order is: 0 id, 1 name, 2 is_enabled, 3 is_used, 4 movement_height, 5 movement_group, 6 laterality, 7 weight_note. Update the cursor reads accordingly:

```kotlin
                val heightStr = cursor.getString(4)
                val groupStr = cursor.getString(5)
                val lateralityStr = cursor.getString(6)
                val weightNote = cursor.getString(7)
                items += MoveItem(
                    id = cursor.getLong(0),
                    name = cursor.getString(1),
                    isEnabled = cursor.getInt(2) == 1,
                    isUsed = cursor.getInt(3) == 1,
                    weightNote = weightNote,
                    movementHeight = try { MovementHeight.valueOf(heightStr) } catch (_: Exception) { MovementHeight.LOWER },
                    movementGroup = try { MovementGroup.valueOf(groupStr) } catch (_: Exception) { MovementGroup.LEGS },
                    laterality = try { Laterality.valueOf(lateralityStr) } catch (_: Exception) { Laterality.BILATERAL }
                )
```

- [ ] **Step 2: Add laterality param to `addMove`:**

```kotlin
    fun addMove(
        name: String,
        movementHeight: MovementHeight = MovementHeight.LOWER,
        movementGroup: MovementGroup = MovementGroup.LEGS,
        weightNote: String = "",
        laterality: Laterality = Laterality.BILATERAL
    ): MoveSaveResult {
```

and add to the `ContentValues`: `put("laterality", laterality.name)`.

- [ ] **Step 3: Add laterality param to `updateMove`** (signature mirrors `addMove`) and add `put("laterality", laterality.name)` to its `ContentValues`. **Do not** add the history-rewrite here yet — that is Task 11; for now just persist the column.

- [ ] **Step 4: Add laterality to `addMoveIfNotExists`.** Add param `laterality: String = "BILATERAL"` and `put("laterality", laterality)` to the values.

- [ ] **Step 5: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/MoveRepository.kt
git commit -m "Persist and read move laterality in MoveRepository"
```

### Task 4: Move editor state + UI

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/moves/MovesViewModel.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/moves/MoveManagementScreen.kt`

- [ ] **Step 1: State.** In `MovesUiState` add `val selectedLaterality: Laterality = Laterality.BILATERAL` (import `Laterality`).

- [ ] **Step 2: Handler.** Add to `MovesViewModel`:

```kotlin
    fun onLateralityChange(laterality: Laterality) {
        uiState = uiState.copy(selectedLaterality = laterality)
    }
```

- [ ] **Step 3: Seed selection in `startEditing`** — add `selectedLaterality = move.laterality`.

- [ ] **Step 4: Reset in `showCreateEditor`, `cancelEditing`, and the `MoveSaveResult.Saved`/delete reset branches** — add `selectedLaterality = Laterality.BILATERAL`.

- [ ] **Step 5: Pass to repository in `saveMove`.** Capture `val laterality = uiState.selectedLaterality` and pass as the new argument to `repository.addMove(...)` / `repository.updateMove(...)`.

- [ ] **Step 6: UI.** In `MoveManagementScreen`, after the "Legs, Push, or Pull?" row, add a new callback param `onLateralityChange: (Laterality) -> Unit` and render (import `Laterality`):

```kotlin
            Spacer(modifier = Modifier.height(8.dp))

            Text("Sides?", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = uiState.selectedLaterality == Laterality.BILATERAL,
                        onClick = { onLateralityChange(Laterality.BILATERAL) }
                    )
                    Text("Both at once")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = uiState.selectedLaterality == Laterality.UNILATERAL,
                        onClick = { onLateralityChange(Laterality.UNILATERAL) }
                    )
                    Text("One side at a time")
                }
            }
```

- [ ] **Step 7: Show laterality label in `MoveRow`.** Inside the existing height/group `Row`, add:

```kotlin
                if (move.laterality == Laterality.UNILATERAL) {
                    Text("One side at a time", style = MaterialTheme.typography.bodySmall)
                }
```

- [ ] **Step 8: Wire the callback in `MainActivity`.** Find the `MoveManagementScreen(...)` call and add `onLateralityChange = movesViewModel::onLateralityChange`.

- [ ] **Step 9: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 10: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/moves/ app/src/main/java/fi/okko/training_calculator/MainActivity.kt
git commit -m "Add laterality control to move editor"
```

---

## Phase 3 — Workout logging (side toggle + set numbering)

### Task 5: Side-aware set numbering in the repository

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt`

- [ ] **Step 1: Extend `addWorkoutEntry`** to take a side and compute `set_no` accordingly:

```kotlin
    fun addWorkoutEntry(
        workoutId: Long,
        moveId: Long,
        reps: Int,
        weight: Double,
        side: MoveSide = MoveSide.BOTH
    ) {
        val db = dbHelper.writableDatabase
        val performedAt = System.currentTimeMillis()
        val last = getLastEntryInfoForWorkout(workoutId)
        val setId = if (last != null && last.moveId == moveId) {
            last.setId
        } else {
            createNewWorkoutMove(db, workoutId, moveId)
        }
        val setNo = nextSetNoForSide(db, setId, side)

        val values = ContentValues().apply {
            put("workout_set_id", setId)
            put("set_no", setNo)
            put("reps", reps)
            put("weight", weight)
            put("performed_at", performedAt)
            put("side", side.name)
        }
        db.insertOrThrow("workout_entries", null, values)
    }
```

- [ ] **Step 2: Add the side-aware set-no helper** next to `getNextSetNo`:

```kotlin
    /**
     * A RIGHT effort joins the current set when the latest entry in the group is a lone
     * LEFT (its set_no has no RIGHT yet); otherwise (BOTH/LEFT, or no open LEFT) it
     * starts a new set. This pairs the auto-alternating L,R flow into single sets while
     * letting single-side / out-of-order logging degrade into separate sets.
     */
    private fun nextSetNoForSide(db: SQLiteDatabase, workoutSetId: Long, side: MoveSide): Int {
        if (side == MoveSide.RIGHT) {
            db.rawQuery(
                """
                SELECT set_no, side
                FROM workout_entries
                WHERE workout_set_id = ?
                ORDER BY set_no DESC, id DESC
                LIMIT 1
                """.trimIndent(),
                arrayOf(workoutSetId.toString())
            ).use { cursor ->
                if (cursor.moveToFirst() && cursor.getString(1) == MoveSide.LEFT.name) {
                    val latestSetNo = cursor.getInt(0)
                    val hasRight = hasSideInSet(db, workoutSetId, latestSetNo, MoveSide.RIGHT)
                    if (!hasRight) return latestSetNo
                }
            }
        }
        return getNextSetNo(db, workoutSetId)
    }

    private fun hasSideInSet(db: SQLiteDatabase, workoutSetId: Long, setNo: Int, side: MoveSide): Boolean {
        db.rawQuery(
            "SELECT EXISTS(SELECT 1 FROM workout_entries WHERE workout_set_id = ? AND set_no = ? AND side = ?)",
            arrayOf(workoutSetId.toString(), setNo.toString(), side.name)
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }
```

- [ ] **Step 3: Read `side` in `getWorkoutEntries`.** Add `we.side` to the SELECT (after `we.id`) and parse:

```kotlin
            SELECT ws.move_index, we.set_no, ws.move_id, m.name, COALESCE(m.weight_note, ''), we.reps, we.weight, we.performed_at, we.id, COALESCE(we.side, 'BOTH')
```

then in the row build add:

```kotlin
                    side = try { MoveSide.valueOf(cursor.getString(9)) } catch (_: Exception) { MoveSide.BOTH }
```

- [ ] **Step 4: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt
git commit -m "Side-aware set numbering and side read-back"
```

### Task 6: Logging UX in WorkoutViewModel

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt`

- [ ] **Step 1: State.** In `WorkoutUiState` add `val selectedSide: MoveSide = MoveSide.LEFT` and a derived helper inside the class body:

```kotlin
    val isSelectedMoveUnilateral: Boolean
        get() = moves.firstOrNull { it.id == selectedMoveId }?.laterality == Laterality.UNILATERAL
```

(import `MoveSide`, `Laterality`.)

- [ ] **Step 2: Reset side when selecting a move.** In the move-select handler (`onSelectMove` / wherever `selectedMoveId` is set from the picker), add `selectedSide = MoveSide.LEFT` to the `copy(...)`.

- [ ] **Step 3: Manual override handler:**

```kotlin
    fun onSelectSide(side: MoveSide) {
        uiState = uiState.copy(selectedSide = side)
    }
```

- [ ] **Step 4: Pass side + auto-advance in `addSetEntry`.** Determine the side and pass it; after a successful non-copy log, flip the toggle. Replace the `addWorkoutEntry` call and the trailing reset:

```kotlin
        val side = if (uiState.isSelectedMoveUnilateral) uiState.selectedSide else MoveSide.BOTH

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                workoutRepository.addWorkoutEntry(
                    workoutId = workoutId,
                    moveId = moveId,
                    reps = reps,
                    weight = weight,
                    side = side
                )
            }
            val nextSide = when {
                !uiState.isSelectedMoveUnilateral -> MoveSide.LEFT
                side == MoveSide.LEFT -> MoveSide.RIGHT
                else -> MoveSide.LEFT
            }
            uiState = uiState.copy(
                repsInput = "",
                inlineError = null,
                selectedSide = nextSide
            )
            // ... existing copy-mode handling stays below (see Task 9) ...
            refreshEntries()
        }
```

- [ ] **Step 5: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt
git commit -m "Track and auto-alternate logging side"
```

### Task 7: Side toggle in WorkoutScreen

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/MainActivity.kt`

- [ ] **Step 1: Add callback param** `onSelectSide: (MoveSide) -> Unit = {}` to `WorkoutScreen` and thread it into `StandardWorkoutContent` (add the same param there). Import `MoveSide`.

- [ ] **Step 2: Render the toggle** in `StandardWorkoutContent`, just before the reps/weight `Row`, gated on unilateral:

```kotlin
    if (uiState.isSelectedMoveUnilateral && !uiState.isCopyModeActive) {
        val sides = listOf(MoveSide.LEFT to "Left", MoveSide.RIGHT to "Right")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            sides.forEachIndexed { index, (s, label) ->
                SegmentedButton(
                    selected = uiState.selectedSide == s,
                    onClick = { onSelectSide(s) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sides.size)
                ) { Text(label) }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
```

- [ ] **Step 3: Dynamic button label.** Change the "Add set" button text:

```kotlin
            Text(
                when {
                    uiState.isCopyModeActive -> "Log set"
                    uiState.isSelectedMoveUnilateral -> "Log ${uiState.selectedSide.name}"
                    else -> "Add set"
                }
            )
```

- [ ] **Step 4: Wire callback in `MainActivity`** — add `onSelectSide = workoutViewModel::onSelectSide` to the `WorkoutScreen(...)` call.

- [ ] **Step 5: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt app/src/main/java/fi/okko/training_calculator/MainActivity.kt
git commit -m "Add Left/Right side toggle to workout logging"
```

---

## Phase 4 — Stats: set counting + asymmetry

### Task 8: Set-count semantics + asymmetry query

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt`

- [ ] **Step 1: Fix `getMoveStats.totalSets`.** Replace the `total_sets` subquery's `COUNT(*)` with a distinct-set count:

```sql
                   COALESCE((
                       SELECT COUNT(DISTINCT ws.id || '-' || we.set_no)
                       FROM workout_entries we
                       INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                       INNER JOIN filtered_workouts fw ON fw.id = ws.workout_id
                       WHERE ws.move_id = m.id
                   ), 0) AS total_sets,
```

- [ ] **Step 2: Fix set counts in `getWorkoutStats`.** Anywhere a per-workout "sets" figure counts `workout_entries` rows, switch to distinct `(workout_set_id, set_no)`. Use the pattern `COUNT(DISTINCT we.workout_set_id || '-' || we.set_no)` in the relevant subqueries (`totalSets`, `avg/max/min MoveSetsPerWorkout`).

- [ ] **Step 3: Fix `WorkoutSummary.setCount` in `getWorkoutHistory`.** Replace the entries `COUNT(*)` subquery with:

```sql
                   COALESCE((
                     SELECT COUNT(DISTINCT we.workout_set_id || '-' || we.set_no)
                     FROM workout_entries we
                     INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
                     WHERE ws.workout_id = w.id
                   ), 0)
```

- [ ] **Step 4: Add `getMoveAsymmetry`.** New method:

```kotlin
    fun getMoveAsymmetry(dateRange: DateRange = DateRange.ALL_TIME): List<MoveAsymmetry> {
        val db = dbHelper.readableDatabase
        val nowMillis = System.currentTimeMillis()
        val (rangeClause, rangeArgs) = dateRangeSql(dateRange, nowMillis)
        val rows = db.rawQuery(
            """
            SELECT m.id, m.name, we.side,
                   COUNT(DISTINCT ws.id || '-' || we.set_no) AS sets,
                   COALESCE(SUM(we.reps), 0) AS reps,
                   MAX(CASE WHEN we.weight > 0 THEN we.weight END) AS heaviest,
                   MAX(CASE WHEN we.weight > 0 THEN we.weight * (1.0 + we.reps / 30.0) END) AS e1rm,
                   COALESCE(SUM(CASE WHEN we.weight > 0 THEN we.reps * we.weight ELSE 0 END), 0) AS volume
            FROM moves m
            INNER JOIN workout_sets ws ON ws.move_id = m.id
            INNER JOIN workout_entries we ON we.workout_set_id = ws.id
            INNER JOIN workouts w ON w.id = ws.workout_id
            WHERE m.laterality = 'UNILATERAL' AND we.side IN ('LEFT','RIGHT')
              AND w.ended_at IS NOT NULL$rangeClause
            GROUP BY m.id, we.side
            ORDER BY m.name COLLATE NOCASE ASC
            """.trimIndent(),
            rangeArgs
        )
        data class Agg(val sets: Int, val reps: Int, val heaviest: Double?, val e1rm: Double?, val volume: Double)
        val byMove = LinkedHashMap<Long, Pair<String, MutableMap<MoveSide, Agg>>>()
        rows.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1)
                val side = try { MoveSide.valueOf(c.getString(2)) } catch (_: Exception) { MoveSide.BOTH }
                if (side == MoveSide.BOTH) continue
                val agg = Agg(
                    sets = c.getInt(3),
                    reps = c.getInt(4),
                    heaviest = if (c.isNull(5)) null else c.getDouble(5),
                    e1rm = if (c.isNull(6)) null else c.getDouble(6),
                    volume = c.getDouble(7)
                )
                byMove.getOrPut(id) { name to mutableMapOf() }.second[side] = agg
            }
        }
        fun sideStats(side: MoveSide, a: Agg?): MoveSideStats =
            MoveSideStats(side, a?.sets ?: 0, a?.reps ?: 0, a?.heaviest, a?.e1rm, a?.volume ?: 0.0)

        return byMove.map { (id, pair) ->
            val (name, sides) = pair
            val left = sideStats(MoveSide.LEFT, sides[MoveSide.LEFT])
            val right = sideStats(MoveSide.RIGHT, sides[MoveSide.RIGHT])
            val bothPresent = left.totalSets > 0 && right.totalSets > 0
            val useWeight = (left.bestEstimatedOneRepMax != null) && (right.bestEstimatedOneRepMax != null)
            val lv = if (useWeight) left.bestEstimatedOneRepMax!! else left.totalReps.toDouble()
            val rv = if (useWeight) right.bestEstimatedOneRepMax!! else right.totalReps.toDouble()
            val stronger: MoveSide?
            val pct: Double?
            if (!bothPresent || lv <= 0.0 || rv <= 0.0) {
                stronger = null; pct = null
            } else if (lv == rv) {
                stronger = null; pct = 0.0
            } else {
                val hi = maxOf(lv, rv); val lo = minOf(lv, rv)
                stronger = if (lv > rv) MoveSide.LEFT else MoveSide.RIGHT
                pct = (hi - lo) / lo * 100.0
            }
            MoveAsymmetry(id, name, left, right, stronger, pct)
        }
    }
```

- [ ] **Step 5: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt
git commit -m "Count L+R as one set in stats; add asymmetry query"
```

### Task 9: Copy-mode pairing for unilateral

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt`

- [ ] **Step 1: In `addSetEntry`'s copy-mode branch**, only advance the planned entry after the RIGHT side of a unilateral planned move. Determine whether the planned move is unilateral, and guard the `drop(1)`:

```kotlin
            if (uiState.isCopyModeActive) {
                val plannedMoveUnilateral =
                    uiState.moves.firstOrNull { it.id == moveId }?.laterality == Laterality.UNILATERAL
                val advance = !plannedMoveUnilateral || side == MoveSide.RIGHT
                if (!advance) {
                    // Stay on the same planned set; flip to RIGHT, keep planned reps/weight.
                    val planned = uiState.remainingTemplateEntries.first()
                    uiState = uiState.copy(
                        selectedSide = MoveSide.RIGHT,
                        repsInput = planned.reps.toString(),
                        weightInput = planned.weight.toString(),
                        inlineError = null
                    )
                } else {
                    val remaining = uiState.remainingTemplateEntries.drop(1)
                    // ... existing remaining-empty / next-entry handling, but also set
                    // selectedSide = MoveSide.LEFT in each copy(...) below ...
                }
            }
```

Update the existing `remaining.isEmpty()` and `next` branches to also set `selectedSide = MoveSide.LEFT`.

- [ ] **Step 2: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutViewModel.kt
git commit -m "Copy mode waits for both sides on unilateral moves"
```

### Task 10: Stats screen asymmetry cards

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/stats/StatsViewModel.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/stats/StatsScreen.kt`

- [ ] **Step 1: State.** Add `val asymmetries: List<MoveAsymmetry> = emptyList()` to `StatsUiState` (import `MoveAsymmetry`).

- [ ] **Step 2: Load it** in the same place/`withContext(Dispatchers.IO)` block that loads `getMoveStats`, calling `workoutRepository.getMoveAsymmetry(dateRange)` and putting it in the `uiState.copy(...)`.

- [ ] **Step 3: Render cards** in `StatsScreen` where move stats are shown. For each `asymmetry`:

```kotlin
@Composable
private fun AsymmetryCard(a: MoveAsymmetry) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(a.moveName, fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SideColumn("Left", a.left)
                SideColumn("Right", a.right)
            }
            val summary = when {
                a.imbalancePercent == null -> "Not enough data"
                a.strongerSide == null -> "Balanced"
                else -> "${a.strongerSide.name.lowercase().replaceFirstChar { it.uppercase() }} ${"%.0f".format(a.imbalancePercent)}% stronger"
            }
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SideColumn(label: String, s: MoveSideStats) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text("${s.totalSets} sets · ${s.totalReps} reps")
        Text(s.heaviestWeight?.let { "best ${"%.1f".format(it)} kg" } ?: "bodyweight",
            style = MaterialTheme.typography.bodySmall)
    }
}
```

Add a section header ("Left / Right balance") above the list of `AsymmetryCard`s, shown only when `uiState.asymmetries.isNotEmpty()`. Import `MoveSideStats`, `MoveAsymmetry`.

- [ ] **Step 4: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/stats/
git commit -m "Show L/R imbalance cards on Stats screen"
```

---

## Phase 5 — History conversion on laterality switch

### Task 11: Split history on bilateral→unilateral

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/MoveRepository.kt`

- [ ] **Step 1: Detect transition and rewrite** in `updateMove`. Before/after writing the row, read the current laterality and, when moving from BILATERAL to UNILATERAL, split `BOTH` entries. Replace the body of `updateMove` with:

```kotlin
    fun updateMove(
        moveId: Long,
        name: String,
        movementHeight: MovementHeight = MovementHeight.LOWER,
        movementGroup: MovementGroup = MovementGroup.LEGS,
        weightNote: String = "",
        laterality: Laterality = Laterality.BILATERAL
    ): MoveSaveResult {
        val normalized = name.trim()
        if (normalized.isEmpty()) return MoveSaveResult.EmptyName
        val normalizedWeightNote = weightNote.trim()
        val db = dbHelper.writableDatabase
        val previous = currentLaterality(db, moveId)
        return try {
            db.beginTransaction()
            val values = ContentValues().apply {
                put("name", normalized)
                put("movement_height", movementHeight.name)
                put("movement_group", movementGroup.name)
                put("weight_note", normalizedWeightNote)
                put("laterality", laterality.name)
            }
            db.update("moves", values, "id = ?", arrayOf(moveId.toString()))
            if (previous == Laterality.BILATERAL && laterality == Laterality.UNILATERAL) {
                splitBothEntriesIntoSides(db, moveId)
            }
            db.setTransactionSuccessful()
            MoveSaveResult.Saved
        } catch (_: Exception) {
            MoveSaveResult.DuplicateName
        } finally {
            if (db.inTransaction()) db.endTransaction()
        }
    }

    private fun currentLaterality(db: SQLiteDatabase, moveId: Long): Laterality {
        db.rawQuery("SELECT COALESCE(laterality, 'BILATERAL') FROM moves WHERE id = ?", arrayOf(moveId.toString())).use { c ->
            return if (c.moveToFirst()) (try { Laterality.valueOf(c.getString(0)) } catch (_: Exception) { Laterality.BILATERAL })
            else Laterality.BILATERAL
        }
    }

    /**
     * For every BOTH entry of this move, relabel it LEFT and insert a matching RIGHT
     * sibling (same set_no/reps/weight/performed_at). L and R share set_no so the set
     * count is unchanged; volume/reps for this move's history now reflect both sides.
     */
    private fun splitBothEntriesIntoSides(db: SQLiteDatabase, moveId: Long) {
        db.rawQuery(
            """
            SELECT we.id, we.workout_set_id, we.set_no, we.reps, we.weight, we.performed_at
            FROM workout_entries we
            INNER JOIN workout_sets ws ON ws.id = we.workout_set_id
            WHERE ws.move_id = ? AND we.side = 'BOTH'
            """.trimIndent(),
            arrayOf(moveId.toString())
        ).use { c ->
            data class Row(val id: Long, val setId: Long, val setNo: Int, val reps: Int, val weight: Double, val performedAt: Long)
            val rows = mutableListOf<Row>()
            while (c.moveToNext()) {
                rows += Row(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getDouble(4), c.getLong(5))
            }
            rows.forEach { r ->
                db.update("workout_entries", ContentValues().apply { put("side", MoveSide.LEFT.name) },
                    "id = ?", arrayOf(r.id.toString()))
                db.insertOrThrow("workout_entries", null, ContentValues().apply {
                    put("workout_set_id", r.setId)
                    put("set_no", r.setNo)
                    put("reps", r.reps)
                    put("weight", r.weight)
                    put("performed_at", r.performedAt)
                    put("side", MoveSide.RIGHT.name)
                })
            }
        }
    }
```

(Import `SQLiteDatabase` is already present; ensure `MoveSide`/`Laterality` imports exist.)

- [ ] **Step 2: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/MoveRepository.kt
git commit -m "Rewrite history when a move becomes unilateral"
```

### Task 12: Confirmation dialog before switching a used move

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/moves/MovesViewModel.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/moves/MoveManagementScreen.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/MainActivity.kt`

- [ ] **Step 1: State.** Add `val confirmLateralitySwitch: Boolean = false` to `MovesUiState`.

- [ ] **Step 2: Gate `saveMove`.** When editing an existing move that `isUsed`, transitioning from a BILATERAL stored value to UNILATERAL, and not yet confirmed, set `confirmLateralitySwitch = true` and return without saving. After confirmation, proceed. Add:

```kotlin
    fun confirmLateralitySwitch() {
        uiState = uiState.copy(confirmLateralitySwitch = false)
        doSaveMove()
    }

    fun dismissLateralitySwitch() {
        uiState = uiState.copy(confirmLateralitySwitch = false)
    }
```

Refactor the existing save body into `private fun doSaveMove()`, and have `saveMove()` perform the guard:

```kotlin
    fun saveMove() {
        val editing = uiState.moves.firstOrNull { it.id == uiState.editingMoveId }
        val needsConfirm = editing != null && editing.isUsed &&
            editing.laterality == Laterality.BILATERAL &&
            uiState.selectedLaterality == Laterality.UNILATERAL
        if (needsConfirm) {
            uiState = uiState.copy(confirmLateralitySwitch = true)
            return
        }
        doSaveMove()
    }
```

- [ ] **Step 3: Dialog.** In `MoveManagementScreen` add params `onConfirmLateralitySwitch: () -> Unit` and `onDismissLateralitySwitch: () -> Unit`, and render when `uiState.confirmLateralitySwitch`:

```kotlin
    if (uiState.confirmLateralitySwitch) {
        AlertDialog(
            onDismissRequest = onDismissLateralitySwitch,
            title = { Text("Switch to one side at a time?") },
            text = { Text("Past sets for this move will be updated so both the left and right side recorded the same reps and weight. This cannot be automatically undone.") },
            confirmButton = { TextButton(onClick = onConfirmLateralitySwitch) { Text("Update history") } },
            dismissButton = { TextButton(onClick = onDismissLateralitySwitch) { Text("Cancel") } }
        )
    }
```

- [ ] **Step 4: Wire callbacks** in `MainActivity`: `onConfirmLateralitySwitch = movesViewModel::confirmLateralitySwitch`, `onDismissLateralitySwitch = movesViewModel::dismissLateralitySwitch`.

- [ ] **Step 5: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/moves/ app/src/main/java/fi/okko/training_calculator/MainActivity.kt
git commit -m "Confirm before rewriting history on laterality switch"
```

---

## Phase 6 — History & edit display

### Task 13: Show side in logged/history cards

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/history/HistoryScreen.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/history/HistoryViewModel.kt`

- [ ] **Step 1: Active-workout card.** Pass `side` into `LoggedSetCard` and prefix the reps×weight line with the side when not `BOTH`:

```kotlin
            Text(
                buildString {
                    if (side != MoveSide.BOTH) append("${side.name.first()} ")
                    append("$reps × $weight kg")
                },
                ...
            )
```

Update the `items(...)` call to pass `side = entry.side` and add the `side: MoveSide` param to `LoggedSetCard`.

- [ ] **Step 2: "Logged sets (N)" header** in `StandardWorkoutContent` — count distinct sets:

```kotlin
    val loggedSetCount = uiState.entries.map { it.moveIdx to it.setNo }.distinct().size
    Text("Logged sets ($loggedSetCount)", ...)
```

- [ ] **Step 3: History detail.** Wherever `HistoryScreen` renders `WorkoutEntryItem` rows (and the edit dialog's per-row label), show the "L"/"R" marker for non-`BOTH` entries. If `HistoryViewModel.EditableWorkoutEntry` does not already carry `side`, add `val side: MoveSide` to it and populate it from the source `WorkoutEntryItem` when building edit rows. Display side as a read-only label; reps/weight edit + delete toggle unchanged.

- [ ] **Step 4: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/workout/WorkoutScreen.kt app/src/main/java/fi/okko/training_calculator/history/
git commit -m "Display left/right side in logged and history views"
```

---

## Phase 7 — Sync (XML + REST)

### Task 14: XML backup import mapping

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/XmlBackupService.kt`

- [ ] **Step 1: moves import.** In `convertTypes`, `"moves"` branch, add:

```kotlin
                converted.put("laterality", values.getAsString("laterality") ?: "BILATERAL")
```

- [ ] **Step 2: workout_entries import.** In the `"workout_entries"` branch add:

```kotlin
                converted.put("side", values.getAsString("side") ?: "BOTH")
```

- [ ] **Step 3: Compile** — `./gradlew assembleDebug`. (Export is `SELECT *`, so no export change needed.)

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/sync/XmlBackupService.kt
git commit -m "Round-trip laterality/side through XML backup"
```

### Task 15: REST upload/pull + RemoteImportModels

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/RemoteImportModels.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/RestApiSyncService.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt`

- [ ] **Step 1: RemoteImportModels.** Add `val side: String = "BOTH"` to `RemoteWorkoutEntry`.

- [ ] **Step 2: Upload entry JSON** (in the per-workout builder, ≈ line 88): add `put("side", e.side.name)`.

- [ ] **Step 3: Upload move JSON** in both spots (≈ lines 154–158 and 203–207): add `put("laterality", move.laterality.name)`.

- [ ] **Step 4: Pull moves** (≈ line 342): pass `laterality = m.optString("laterality", "BILATERAL")` to `addMoveIfNotExists`.

- [ ] **Step 5: Pull entries** (≈ lines 427–432): add `side = e.optString("side", "BOTH")` to the `RemoteWorkoutEntry(...)`.

- [ ] **Step 6: Persist side in `insertWorkoutFromRemote`.** Add `put("side", entry.side)` to the `workout_entries` `ContentValues` insert.

- [ ] **Step 7: Compile** — `./gradlew assembleDebug`.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/fi/okko/training_calculator/data/RemoteImportModels.kt app/src/main/java/fi/okko/training_calculator/sync/RestApiSyncService.kt app/src/main/java/fi/okko/training_calculator/data/WorkoutRepository.kt
git commit -m "Send/receive laterality and entry side over REST"
```

### Task 16: Android README REST contract

**Files:**
- Modify: `README.md`

- [ ] **Step 1:** In the REST contract section, document `laterality` (`"BILATERAL"|"UNILATERAL"`, default `BILATERAL`) on the move object and `side` (`"BOTH"|"LEFT"|"RIGHT"`, default `BOTH`) on the workout entry object. Note both default when omitted.

- [ ] **Step 2: Commit**

```bash
git add README.md
git commit -m "Document laterality/side in REST contract"
```

---

## Phase 8 — Go backup server (`../training-calculator-backup`)

> Run all Go commands from `/home/okko/AndroidStudioProjects/training-calculator-backup`.

### Task 17: Model fields + migration

**Files:**
- Modify: `internal/model/model.go`
- Create: `internal/store/migrations/0002_laterality.sql`

- [ ] **Step 1:** Add to `Move`: `Laterality string \`json:"laterality"\``. Add to `WorkoutEntry`: `Side string \`json:"side"\``.

- [ ] **Step 2:** Create the migration:

```sql
-- internal/store/migrations/0002_laterality.sql
-- +goose Up
ALTER TABLE moves ADD COLUMN laterality text NOT NULL DEFAULT 'BILATERAL';

-- +goose Down
ALTER TABLE moves DROP COLUMN laterality;
```

- [ ] **Step 3: Build** — `go build ./...`.

- [ ] **Step 4: Commit** (in the Go repo)

```bash
git add internal/model/model.go internal/store/migrations/0002_laterality.sql
git commit -m "Add move laterality and entry side fields"
```

### Task 18: Postgres upsert/scan

**Files:**
- Modify: `internal/store/postgres.go`

- [ ] **Step 1:** In the moves upsert, add `laterality` to the column list, the parameter placeholders, the args passed to `Exec`, and the `ON CONFLICT ... DO UPDATE SET laterality = EXCLUDED.laterality` clause.

- [ ] **Step 2:** In the moves SELECT, add `laterality` and add `&m.Laterality` to `rows.Scan(...)`.

- [ ] **Step 3: Build** — `go build ./...`.

- [ ] **Step 4: Commit**

```bash
git add internal/store/postgres.go
git commit -m "Persist move laterality in postgres store"
```

### Task 19: Go tests + README

**Files:**
- Modify: `internal/model/model_test.go`, `internal/httpapi/handlers_test.go`, `internal/httpapi/contract_test.go`, `internal/store/postgres_test.go`, `README.md`

- [ ] **Step 1:** Add `laterality` to move fixtures and `side` to entry fixtures; add assertions that both survive a POST→GET round-trip, including defaults applied when the field is omitted in input.

- [ ] **Step 2:** Run tests — `go test ./...` (Postgres store/contract tests require Docker for testcontainers; model/handler tests run without). Expect PASS where runnable.

- [ ] **Step 3:** Update the Go repo `README.md` contract section with the new fields.

- [ ] **Step 4: Commit**

```bash
git add internal/ README.md
git commit -m "Cover laterality/side in tests and README"
```

---

## Phase 9 — Backup-server plan docs

### Task 20: Update design/implementation plan docs

**Files:**
- Modify: `docs/backup-server-design.md`
- Modify: `docs/backup-server-implementation-plan.md`

- [ ] **Step 1:** Reflect the `moves.laterality` column, the `0002_laterality` migration, and the `side` field inside the workout-entries JSON in both documents (schema sections, model definitions, and contract examples).

- [ ] **Step 2: Commit** (in the Android repo)

```bash
git add docs/backup-server-design.md docs/backup-server-implementation-plan.md
git commit -m "Update backup-server plans for laterality/side"
```

---

## Phase 10 — Final verification

### Task 21: Full build + finish

- [ ] **Step 1:** `./gradlew assembleDebug` (Android) and `go build ./...` + `go test ./...` (Go) — report results honestly, including any tests skipped for lack of an emulator/Docker.
- [ ] **Step 2:** Manual smoke (if a device is available, via the `run`/`verify` skill): create a unilateral move; log L then R; confirm one set in history with L/R rows; check the asymmetry card; switch a used bilateral move to unilateral and confirm the history split.
- [ ] **Step 3:** Use `superpowers:finishing-a-development-branch` to decide merge/PR.

---

## Self-review notes

- **Spec coverage:** data model (T1–2), editor (T3–4), logging UX + numbering (T5–7), set-count semantics (T8), asymmetry (T8, T10), copy mode (T9), history rewrite + confirm (T11–12), history/edit display (T13), XML (T14), REST (T15–16), Go (T17–19), plan docs (T20). All spec sections mapped.
- **Type consistency:** `Laterality`, `MoveSide`, `MoveSideStats`, `MoveAsymmetry`, `addWorkoutEntry(..., side)`, `getMoveAsymmetry`, `splitBothEntriesIntoSides`, `nextSetNoForSide` used consistently across tasks.
- **Known constraint:** consecutive-same-move grouping means logging L, switching moves, then R later starts a new group; the auto-alternating flow logs L then R back-to-back so normal use is unaffected (documented in spec §17).
