# Body Weight Tracking Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Body-weight logging (always stored as integer grams) with per-device kg/lb display, one entry per calendar date, history chart, and LWW sync across app / backend / webapp (contract v3.1).

**Architecture:** A new `body_weights` entity follows the exact pattern of every existing synced entity: SQLite table + repository + tombstones in the app, composite-PK Postgres table + LWW upsert in the Go backend, dataset-store mutations in the webapp. Unit conversion is isolated in one pure helper per client (`WeightUnits` in Kotlin, `weight.js` in the webapp); everything else only ever sees grams.

**Tech Stack:** Kotlin/Compose/vico (app), Go/pgx/goose/testcontainers (backend at `../training-calculator-backup`), Vue3/Quasar/Pinia/vue-echarts/Vitest (webapp at `../training-calculator-web`).

**Spec:** `docs/superpowers/specs/2026-07-12-body-weight-tracking-design.md`.

## Global Constraints

- Weight is **always stored as grams** (integer) — app SQLite, sync JSON, Postgres. kg/lb is display-only, per device (app SharedPreferences; webapp localStorage `tc_weight_unit`). Default unit: kg.
- One entry per calendar date, key `YYYY-MM-DD` (device-local). Re-saving the same date overwrites. Tombstone entity `body_weight`, key = the raw date string (no lowercasing/trimming needed).
- Conversions: kg→g `round(kg*1000)`; lb→g `round(lb*453.59237)`; display one decimal ("84.6 kg" / "186.5 lb"); input accepts `.` and `,`; non-positive/invalid input rejected, never saved.
- App `DB_VERSION` 11 → **12**; backend migration **0005_body_weights.sql**; contract **v3.1** (additive — a missing `body_weights` array means empty and never deletes anything).
- Git rules (all three repos): branch `feature/body-weight` from `development`, merge back when done, do NOT push, do NOT delete branches, NO AI attribution in commit messages. Never commit `AGENTS.md`, `CLAUDE.md`, `TODO_EDIT_WORKOUT.md`, or `docs/dbpw.txt` in the app repo — stage files explicitly, never `git add -A`.
- Verify commands — app: `./gradlew assembleDebug :app:testDebugUnitTest lint`; backend: `go build ./... && go vet ./... && go test ./...` (tests need Docker running, testcontainers); webapp: `npx vitest run && npm run build`.

---

### Task 1: Backend — model, migration 0005, store LWW + tombstones (TDD)

**Repo:** `/home/okko/AndroidStudioProjects/training-calculator-backup`

**Files:**
- Create: `internal/store/migrations/0005_body_weights.sql`
- Modify: `internal/model/model.go` (Dataset struct ~line 129, NewEmptyDataset ~line 141)
- Modify: `internal/store/postgres.go` (new `upsertBodyWeights`, `LoadDataset` block, `UpsertDataset` call, `applyTombstone` case ~line 453)
- Test: `internal/store/postgres_test.go` (`resetDB` TRUNCATE list ~line 62 + new test)

**Interfaces:**
- Produces: `model.BodyWeight{Date string, Grams int64, UpdatedAt int64}` with json tags `date`/`grams`/`updated_at`; `Dataset.BodyWeights []BodyWeight` (json `body_weights`); tombstone entity string `"body_weight"`. No `Store` interface change (dataset-path only), so `fakeStore` in `httpapi` stays untouched.

- [ ] **Step 1: Branch**

```bash
cd /home/okko/AndroidStudioProjects/training-calculator-backup
git checkout development && git checkout -b feature/body-weight
```

- [ ] **Step 2: Write the failing store test** — append to `internal/store/postgres_test.go`:

```go
func TestUpsertBodyWeights_LWWAndTombstones(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	st := New(testPool)

	require.NoError(t, st.UpsertDataset(ctx, 1, model.Dataset{
		BodyWeights: []model.BodyWeight{{Date: "2026-07-10", Grams: 84600, UpdatedAt: 10}},
	}))

	// Older write is ignored (strict LWW).
	require.NoError(t, st.UpsertDataset(ctx, 1, model.Dataset{
		BodyWeights: []model.BodyWeight{{Date: "2026-07-10", Grams: 80000, UpdatedAt: 5}},
	}))
	ds, err := st.LoadDataset(ctx, 1)
	require.NoError(t, err)
	require.Len(t, ds.BodyWeights, 1)
	require.Equal(t, int64(84600), ds.BodyWeights[0].Grams)

	// Strictly newer write wins.
	require.NoError(t, st.UpsertDataset(ctx, 1, model.Dataset{
		BodyWeights: []model.BodyWeight{{Date: "2026-07-10", Grams: 85000, UpdatedAt: 20}},
	}))
	ds, err = st.LoadDataset(ctx, 1)
	require.NoError(t, err)
	require.Equal(t, int64(85000), ds.BodyWeights[0].Grams)

	// A newer tombstone deletes; an older item cannot resurrect.
	require.NoError(t, st.UpsertDataset(ctx, 1, model.Dataset{
		Tombstones: []model.Tombstone{{Entity: "body_weight", Key: "2026-07-10", DeletedAt: 30}},
	}))
	ds, err = st.LoadDataset(ctx, 1)
	require.NoError(t, err)
	require.Empty(t, ds.BodyWeights)

	require.NoError(t, st.UpsertDataset(ctx, 1, model.Dataset{
		BodyWeights: []model.BodyWeight{{Date: "2026-07-10", Grams: 84000, UpdatedAt: 25}},
	}))
	ds, err = st.LoadDataset(ctx, 1)
	require.NoError(t, err)
	require.Empty(t, ds.BodyWeights)

	// Blank date and non-positive grams are skipped.
	require.NoError(t, st.UpsertDataset(ctx, 1, model.Dataset{
		BodyWeights: []model.BodyWeight{{Date: "  ", Grams: 1000, UpdatedAt: 40}, {Date: "2026-07-11", Grams: 0, UpdatedAt: 40}},
	}))
	ds, err = st.LoadDataset(ctx, 1)
	require.NoError(t, err)
	require.Empty(t, ds.BodyWeights)

	// Per-user isolation.
	u, err := st.CreateUser(ctx, "bw-user2", "hash", "user")
	require.NoError(t, err)
	require.NoError(t, st.UpsertDataset(ctx, u.ID, model.Dataset{
		BodyWeights: []model.BodyWeight{{Date: "2026-07-11", Grams: 70000, UpdatedAt: 1}},
	}))
	ds, err = st.LoadDataset(ctx, 1)
	require.NoError(t, err)
	require.Empty(t, ds.BodyWeights)
	ds, err = st.LoadDataset(ctx, u.ID)
	require.NoError(t, err)
	require.Len(t, ds.BodyWeights, 1)
}
```

- [ ] **Step 3: Run it — expect compile failure** (`model.BodyWeight` undefined):

```bash
go test ./internal/store/ -run TestUpsertBodyWeights -v
```
Expected: FAIL (build error: `undefined: model.BodyWeight`).

- [ ] **Step 4: Model.** In `internal/model/model.go` add near the other entity structs:

```go
// BodyWeight is one body-weight log entry: grams, keyed by ISO date (one per day).
type BodyWeight struct {
	Date      string `json:"date"`
	Grams     int64  `json:"grams"`
	UpdatedAt int64  `json:"updated_at"`
}
```

In `Dataset` add after `HiitWorkouts`:
```go
	BodyWeights      []BodyWeight      `json:"body_weights"`
```
In `NewEmptyDataset()` add:
```go
		BodyWeights:      []BodyWeight{},
```

- [ ] **Step 5: Migration.** Create `internal/store/migrations/0005_body_weights.sql`:

```sql
-- internal/store/migrations/0005_body_weights.sql
-- +goose Up
CREATE TABLE body_weights (
    user_id           bigint      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    date              text        NOT NULL,
    grams             bigint      NOT NULL,
    client_updated_at bigint      NOT NULL DEFAULT 0,
    updated_at        timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, date)
);
```

- [ ] **Step 6: Store.** In `internal/store/postgres.go`:

Add (near `upsertMoves`):
```go
func upsertBodyWeights(ctx context.Context, q querier, userID int64, weights []model.BodyWeight) error {
	const sql = `
		INSERT INTO body_weights (user_id, date, grams, client_updated_at, updated_at)
		VALUES ($1, $2, $3, $4, now())
		ON CONFLICT (user_id, date) DO UPDATE SET
			grams             = EXCLUDED.grams,
			client_updated_at = EXCLUDED.client_updated_at,
			updated_at        = now()
		WHERE body_weights.client_updated_at < EXCLUDED.client_updated_at`
	for _, w := range weights {
		if strings.TrimSpace(w.Date) == "" || w.Grams <= 0 {
			continue
		}
		if skip, err := tombstonedAfter(ctx, q, userID, "body_weight", w.Date, w.UpdatedAt); err != nil {
			return err
		} else if skip {
			continue
		}
		if _, err := q.Exec(ctx, sql, userID, w.Date, w.Grams, w.UpdatedAt); err != nil {
			return err
		}
	}
	return nil
}
```

In `UpsertDataset`, add before the `upsertRegimeTemplates` call:
```go
		if err := upsertBodyWeights(ctx, q, userID, ds.BodyWeights); err != nil {
			return err
		}
```

In `LoadDataset`, add a read block before the regime-templates block:
```go
	bwRows, err := s.pool.Query(ctx,
		`SELECT date, grams, client_updated_at FROM body_weights WHERE user_id = $1 ORDER BY date`, userID)
	if err != nil {
		return ds, err
	}
	defer bwRows.Close()
	for bwRows.Next() {
		var bw model.BodyWeight
		if err := bwRows.Scan(&bw.Date, &bw.Grams, &bw.UpdatedAt); err != nil {
			return ds, err
		}
		ds.BodyWeights = append(ds.BodyWeights, bw)
	}
	if err := bwRows.Err(); err != nil {
		return ds, err
	}
```

In `applyTombstone`'s `switch t.Entity`, add alongside the name-keyed cases:
```go
	case "body_weight":
		sql = `DELETE FROM body_weights WHERE user_id = $1 AND date = $2 AND client_updated_at < $3`
```
(the default `args` of `[]any{userID, t.Key, t.DeletedAt}` already fits).

In `postgres_test.go`'s `resetDB`, add `body_weights` to the TRUNCATE list:
```go
		`TRUNCATE moves, workouts, hiit_workouts, workout_templates, hiit_templates,
		         regime_templates, active_regime, body_weights, tombstones, auth_tokens`
```

- [ ] **Step 7: Run the test — expect PASS**

```bash
go build ./... && go vet ./... && go test ./internal/store/ -run TestUpsertBodyWeights -v
```
Expected: PASS.

- [ ] **Step 8: Full suite + commit**

```bash
go test ./...
git add internal/model/model.go internal/store/migrations/0005_body_weights.sql internal/store/postgres.go internal/store/postgres_test.go
git commit -m "Add body_weights entity with per-user LWW sync (migration 0005)"
```

---

### Task 2: Backend — contract round-trip + README v3.1 + merge

**Repo:** `/home/okko/AndroidStudioProjects/training-calculator-backup`

**Files:**
- Modify: `internal/httpapi/contract_test.go` (the `push` literal ~line 68 and its assertions)
- Modify: `README.md` (add `### Contract v3.1` after the v3 section, ~line 56)

**Interfaces:**
- Consumes: `model.BodyWeight` from Task 1; wire shape `{"date","grams","updated_at"}`.

- [ ] **Step 1: Extend the round-trip test.** In `TestContract_PushThenPull`, add to the `push` JSON literal (after the `hiit_workouts` array, comma-separated):

```
	  "body_weights":[{"date":"2026-07-10","grams":84600,"updated_at":1717000000000}]
```

and add assertions where the other collections are asserted:
```go
	require.Len(t, got.BodyWeights, 1)
	require.Equal(t, "2026-07-10", got.BodyWeights[0].Date)
	require.Equal(t, int64(84600), got.BodyWeights[0].Grams)
	require.Equal(t, int64(1717000000000), got.BodyWeights[0].UpdatedAt)
```

- [ ] **Step 2: Run it**

```bash
go test ./internal/httpapi/ -run TestContract_PushThenPull -v
```
Expected: PASS (Task 1 already implemented the behavior; this pins the wire contract).

- [ ] **Step 3: README.** After the `### Contract v3` section, add:

```markdown
### Contract v3.1 (migration `0005_body_weights.sql`)

Adds the `body_weights` array to the sync document — body-weight log entries,
always stored in grams, one per calendar date:

    "body_weights": [{"date": "2026-07-12", "grams": 84600, "updated_at": 1770000000000}]

- Key: the `date` string (`YYYY-MM-DD`, device-local), used verbatim as the
  tombstone key for entity `body_weight`. Same strict-LWW rules as every
  other entity.
- Additive: v3 clients that never send the array are unaffected — a missing
  array is treated as empty and never deletes anything (only tombstones do).
```

- [ ] **Step 4: Full suite, commit, merge**

```bash
go test ./...
git add internal/httpapi/contract_test.go README.md
git commit -m "Pin body_weights wire contract; document v3.1"
git checkout development && git merge feature/body-weight
go test ./...
```

---

### Task 3: App — pure helpers `WeightUnits` + `DateKeys` (TDD)

**Repo:** `/home/okko/AndroidStudioProjects/Training_calculator`

**Files:**
- Create: `app/src/main/java/fi/okko/training_calculator/ui/common/WeightUnits.kt`
- Create: `app/src/main/java/fi/okko/training_calculator/data/DateKeys.kt`
- Test: `app/src/test/java/fi/okko/training_calculator/ui/common/WeightUnitsTest.kt`
- Test: `app/src/test/java/fi/okko/training_calculator/data/DateKeysTest.kt`

**Interfaces:**
- Produces: `WeightUnits.kgToGrams(Double): Long`, `lbToGrams(Double): Long`, `gramsToKg(Long): Double`, `gramsToLb(Long): Double`, `format(grams: Long, useKg: Boolean): String`, `parseToGrams(input: String, useKg: Boolean): Long?`; `DateKeys.today(): String`, `DateKeys.fromUtcMillis(Long): String`, `DateKeys.toUtcMillis(String): Long`.
- Consumes: existing `parseDecimalInput(String): Double?` in `ui/common/InputParsers.kt`.

- [ ] **Step 1: Branch**

```bash
cd /home/okko/AndroidStudioProjects/Training_calculator
git checkout development && git checkout -b feature/body-weight
```

- [ ] **Step 2: Failing tests.** Create `WeightUnitsTest.kt`:

```kotlin
package fi.okko.training_calculator.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeightUnitsTest {

    @Test
    fun kg_converts_to_grams_and_back() {
        assertEquals(84600L, WeightUnits.kgToGrams(84.6))
        assertEquals(84.6, WeightUnits.gramsToKg(84600), 1e-9)
    }

    @Test
    fun lb_converts_via_exact_factor() {
        // 186.5 lb * 453.59237 g/lb = 84594.977 g
        assertEquals(84595L, WeightUnits.lbToGrams(186.5))
        assertEquals(186.5, WeightUnits.gramsToLb(84595), 1e-3)
    }

    @Test
    fun formats_one_decimal_with_unit() {
        assertEquals("84.6 kg", WeightUnits.format(84600, useKg = true))
        assertEquals("186.5 lb", WeightUnits.format(84595, useKg = false))
    }

    @Test
    fun parses_comma_and_dot_input_to_grams() {
        assertEquals(84600L, WeightUnits.parseToGrams("84.6", useKg = true))
        assertEquals(84600L, WeightUnits.parseToGrams(" 84,6 ", useKg = true))
        assertEquals(84595L, WeightUnits.parseToGrams("186.5", useKg = false))
    }

    @Test
    fun rejects_invalid_and_non_positive_input() {
        assertNull(WeightUnits.parseToGrams("abc", useKg = true))
        assertNull(WeightUnits.parseToGrams("", useKg = true))
        assertNull(WeightUnits.parseToGrams("0", useKg = true))
        assertNull(WeightUnits.parseToGrams("-5", useKg = false))
    }
}
```

Create `DateKeysTest.kt`:

```kotlin
package fi.okko.training_calculator.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DateKeysTest {

    @Test
    fun utc_millis_round_trip_preserves_the_date() {
        val millis = DateKeys.toUtcMillis("2026-07-12")
        assertEquals("2026-07-12", DateKeys.fromUtcMillis(millis))
    }

    @Test
    fun known_utc_epoch_formats_correctly() {
        // 2026-07-12T00:00:00Z
        assertEquals(1783814400000L, DateKeys.toUtcMillis("2026-07-12"))
        assertEquals("2026-07-12", DateKeys.fromUtcMillis(1783814400000L))
    }

    @Test
    fun keys_sort_chronologically_as_strings() {
        assertTrue("2026-07-02" < "2026-07-12")
        assertTrue("2025-12-31" < "2026-01-01")
    }

    @Test
    fun today_matches_key_format() {
        assertTrue(Regex("""\d{4}-\d{2}-\d{2}""").matches(DateKeys.today()))
    }
}
```

- [ ] **Step 3: Run — expect FAIL (unresolved references)**

```bash
./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.ui.common.WeightUnitsTest" --tests "fi.okko.training_calculator.data.DateKeysTest"
```
Expected: compilation FAILURE (`Unresolved reference: WeightUnits` / `DateKeys`).

*(Verify the epoch constant before trusting the test: `date -u -d 2026-07-12 +%s` → append `000`. If it differs, fix the test constant.)*

- [ ] **Step 4: Implement.** `WeightUnits.kt`:

```kotlin
package fi.okko.training_calculator.ui.common

import java.util.Locale

/** Body-weight unit handling. Storage is ALWAYS integer grams; kg/lb is display-only. */
object WeightUnits {
    const val GRAMS_PER_LB = 453.59237

    fun kgToGrams(kg: Double): Long = Math.round(kg * 1000.0)
    fun lbToGrams(lb: Double): Long = Math.round(lb * GRAMS_PER_LB)
    fun gramsToKg(grams: Long): Double = grams / 1000.0
    fun gramsToLb(grams: Long): Double = grams / GRAMS_PER_LB

    /** "84.6 kg" / "186.5 lb" — one decimal, '.' separator regardless of device locale. */
    fun format(grams: Long, useKg: Boolean): String {
        val value = if (useKg) gramsToKg(grams) else gramsToLb(grams)
        return String.format(Locale.US, "%.1f %s", value, if (useKg) "kg" else "lb")
    }

    /** Parses user input in the selected unit to grams; null when invalid or non-positive. */
    fun parseToGrams(input: String, useKg: Boolean): Long? {
        val value = parseDecimalInput(input) ?: return null
        if (value <= 0.0) return null
        return if (useKg) kgToGrams(value) else lbToGrams(value)
    }
}
```

`DateKeys.kt`:

```kotlin
package fi.okko.training_calculator.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Canonical YYYY-MM-DD date keys for body-weight entries. "Today" is the device-local
 * date; the UTC variants exist for Material3's DatePicker, whose millis are UTC midnights.
 */
object DateKeys {
    private const val PATTERN = "yyyy-MM-dd"

    fun today(): String = SimpleDateFormat(PATTERN, Locale.US).format(Date())

    fun fromUtcMillis(millis: Long): String {
        val fmt = SimpleDateFormat(PATTERN, Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(millis))
    }

    fun toUtcMillis(key: String): Long {
        val fmt = SimpleDateFormat(PATTERN, Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.parse(key)?.time ?: 0L
    }
}
```

- [ ] **Step 5: Run — expect PASS**, then commit

```bash
./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.ui.common.WeightUnitsTest" --tests "fi.okko.training_calculator.data.DateKeysTest"
git add app/src/main/java/fi/okko/training_calculator/ui/common/WeightUnits.kt app/src/main/java/fi/okko/training_calculator/data/DateKeys.kt app/src/test/java/fi/okko/training_calculator/ui/common/WeightUnitsTest.kt app/src/test/java/fi/okko/training_calculator/data/DateKeysTest.kt
git commit -m "Add WeightUnits and DateKeys helpers for body-weight tracking"
```

---

### Task 4: App — DB v12, `BodyWeightRepository`, wipe/backup integration

**Repo:** `/home/okko/AndroidStudioProjects/Training_calculator`

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt` (DB_VERSION ~line 321, onCreate, onUpgrade ~line 44)
- Modify: `app/src/main/java/fi/okko/training_calculator/data/SyncMeta.kt` (entity constant)
- Modify: `app/src/main/java/fi/okko/training_calculator/data/Models.kt` (new DTO)
- Create: `app/src/main/java/fi/okko/training_calculator/data/BodyWeightRepository.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/settings/SettingsDataService.kt` (TABLES_DELETE_ORDER)
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/XmlBackupService.kt` (3 table lists + convertTypes)
- Modify: `app/src/main/java/fi/okko/training_calculator/TrainingApp.kt`
- Test: `app/src/test/java/fi/okko/training_calculator/data/SyncMetaTest.kt`

**Interfaces:**
- Produces: `SyncMeta.BODY_WEIGHT == "body_weight"`; `data class BodyWeightEntry(val dateKey: String, val grams: Long, val updatedAtMillis: Long)`; `BodyWeightRepository(dbHelper)` with `list(): List<BodyWeightEntry>` (ascending by date), `latest(): BodyWeightEntry?`, `upsert(dateKey: String, grams: Long): Boolean`, `delete(dateKey: String)`, `applyRemote(dateKey: String, grams: Long, updatedAtMillis: Long): Boolean`; `TrainingApp.bodyWeightRepository`.
- Note: the repository has no JVM unit test — like `MoveRepository`/`WorkoutRepository` it needs Android SQLite (project convention: pure logic is JVM-tested, DB access is exercised via instrumented/manual paths).

- [ ] **Step 1: Failing test.** In `SyncMetaTest.kt`, extend `entity_constants_match_wire_contract()`:

```kotlin
        assertEquals("body_weight", SyncMeta.BODY_WEIGHT)
```

Run: `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.data.SyncMetaTest"` — expected: compilation FAILURE (`Unresolved reference: BODY_WEIGHT`).

- [ ] **Step 2: SyncMeta.** Add to the constants in `SyncMeta.kt`:

```kotlin
    const val BODY_WEIGHT = "body_weight"
```

Rerun the test — expected: PASS.

- [ ] **Step 3: Schema.** In `TrainingDbHelper.kt`: bump `private const val DB_VERSION = 12`; add a private creator and call it from `onCreate` (after `createSyncTables(db)`):

```kotlin
    private fun createBodyWeightTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE body_weights (
                date_key TEXT NOT NULL PRIMARY KEY,
                grams INTEGER NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }
```

and append to `onUpgrade` after the `oldVersion < 11` branch:

```kotlin
        if (oldVersion < 12) {
            createBodyWeightTable(db)
        }
```

- [ ] **Step 4: Model + repository.** In `Models.kt` add:

```kotlin
data class BodyWeightEntry(
    val dateKey: String,
    val grams: Long,
    val updatedAtMillis: Long
)
```

Create `BodyWeightRepository.kt`:

```kotlin
package fi.okko.training_calculator.data

/** Body-weight log: one entry per YYYY-MM-DD date key, weight stored as integer grams. */
class BodyWeightRepository(private val dbHelper: TrainingDbHelper) {

    fun list(): List<BodyWeightEntry> {
        val db = dbHelper.readableDatabase
        val result = mutableListOf<BodyWeightEntry>()
        db.rawQuery(
            "SELECT date_key, grams, updated_at FROM body_weights ORDER BY date_key",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += BodyWeightEntry(cursor.getString(0), cursor.getLong(1), cursor.getLong(2))
            }
        }
        return result
    }

    fun latest(): BodyWeightEntry? = list().lastOrNull()

    /** Inserts or overwrites the entry for [dateKey], stamping updated_at now. */
    fun upsert(dateKey: String, grams: Long): Boolean {
        if (dateKey.isBlank() || grams <= 0) return false
        val db = dbHelper.writableDatabase
        db.execSQL(
            """
            INSERT INTO body_weights (date_key, grams, updated_at) VALUES (?, ?, ?)
            ON CONFLICT(date_key) DO UPDATE SET grams = excluded.grams, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any>(dateKey, grams, System.currentTimeMillis())
        )
        return true
    }

    fun delete(dateKey: String) {
        val db = dbHelper.writableDatabase
        val deleted = db.delete("body_weights", "date_key = ?", arrayOf(dateKey))
        if (deleted > 0) {
            SyncMeta.recordTombstone(db, SyncMeta.BODY_WEIGHT, dateKey)
        }
    }

    /** LWW merge of a remote entry: inserts when missing, overwrites only when strictly newer. */
    fun applyRemote(dateKey: String, grams: Long, updatedAtMillis: Long): Boolean {
        if (dateKey.isBlank() || grams <= 0) return false
        val db = dbHelper.writableDatabase
        val localUpdatedAt = db.rawQuery(
            "SELECT updated_at FROM body_weights WHERE date_key = ?",
            arrayOf(dateKey)
        ).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (localUpdatedAt != null && updatedAtMillis <= localUpdatedAt) return false
        db.execSQL(
            """
            INSERT INTO body_weights (date_key, grams, updated_at) VALUES (?, ?, ?)
            ON CONFLICT(date_key) DO UPDATE SET grams = excluded.grams, updated_at = excluded.updated_at
            """.trimIndent(),
            arrayOf<Any>(dateKey, grams, updatedAtMillis)
        )
        return true
    }
}
```

- [ ] **Step 5: Wipe + backup.** In `SettingsDataService.kt` add `"body_weights"` to `TABLES_DELETE_ORDER` (last entry — the table has no foreign keys). In `XmlBackupService.kt`: append `"body_weights"` to `TABLES_FOR_BACKUP`, `TABLES_DELETE_ORDER`, and `TABLES_INSERT_ORDER`; add a branch to `convertTypes`'s `when (table)`:

```kotlin
            "body_weights" -> {
                converted.put("date_key", values.getAsString("date_key") ?: "")
                converted.put("grams", values.getAsString("grams")?.toLongOrNull() ?: 0L)
                // updated_at deliberately omitted (defaults to 0), matching every other
                // table: a restore is a local reset, and the server re-wins on next sync.
            }
```

- [ ] **Step 6: Composition root.** In `TrainingApp.kt` add:

```kotlin
    val bodyWeightRepository: BodyWeightRepository by lazy { BodyWeightRepository(dbHelper) }
```
(+ import `fi.okko.training_calculator.data.BodyWeightRepository`).

- [ ] **Step 7: Build + commit**

```bash
./gradlew assembleDebug :app:testDebugUnitTest
git add app/src/main/java/fi/okko/training_calculator/data/TrainingDbHelper.kt app/src/main/java/fi/okko/training_calculator/data/SyncMeta.kt app/src/main/java/fi/okko/training_calculator/data/Models.kt app/src/main/java/fi/okko/training_calculator/data/BodyWeightRepository.kt app/src/main/java/fi/okko/training_calculator/settings/SettingsDataService.kt app/src/main/java/fi/okko/training_calculator/sync/XmlBackupService.kt app/src/main/java/fi/okko/training_calculator/TrainingApp.kt app/src/test/java/fi/okko/training_calculator/data/SyncMetaTest.kt
git commit -m "Add body_weights table (DB v12) and BodyWeightRepository"
```

---

### Task 5: App — sync contract v3.1 wiring (TDD)

**Repo:** `/home/okko/AndroidStudioProjects/Training_calculator`

**Files:**
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/SyncContract.kt` (DTO ~line 13 area, `SyncDataset` ~line 144, `toJson` ~line 164, `parseSyncDataset` ~line 336)
- Modify: `app/src/main/java/fi/okko/training_calculator/sync/RestApiSyncService.kt` (constructor ~line 65, stats ~line 32, `buildSyncDataset` ~line 268, `applySyncDataset` ~line 393, `applyRemoteTombstone` ~line 584)
- Test: `app/src/test/java/fi/okko/training_calculator/sync/SyncContractTest.kt`

**Interfaces:**
- Consumes: `BodyWeightRepository.list()/applyRemote(...)` and `SyncMeta.BODY_WEIGHT` from Task 4.
- Produces: `SyncBodyWeightDto(date: String, grams: Long, updatedAt: Long)`; `SyncDataset.bodyWeights: List<SyncBodyWeightDto>`; JSON array `body_weights` with fields `date`/`grams`/`updated_at`; `RestImportStats.importedBodyWeights`, `RestUploadStats.uploadedBodyWeights`; `RestApiSyncService` constructor param `bodyWeightRepository: BodyWeightRepository? = null` (appended last).

- [ ] **Step 1: Failing tests.** In `SyncContractTest.kt`: inside `fullDataset()` add to the `SyncDataset(...)` construction a new argument (before `tombstones`):

```kotlin
        bodyWeights = listOf(
            SyncBodyWeightDto(date = "2026-07-10", grams = 84600, updatedAt = 1720000000001)
        ),
```

and add a new test method:

```kotlin
    @Test
    fun missing_body_weights_array_parses_to_empty_list() {
        val parsed = parseSyncDataset(org.json.JSONObject("{}"))
        assertEquals(emptyList<SyncBodyWeightDto>(), parsed.bodyWeights)
    }
```

Run: `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.sync.SyncContractTest"` — expected: compilation FAILURE (`Unresolved reference: SyncBodyWeightDto`).

- [ ] **Step 2: Contract.** In `SyncContract.kt`:

New DTO (next to `SyncMoveDto`):
```kotlin
data class SyncBodyWeightDto(
    val date: String,
    val grams: Long,
    val updatedAt: Long
)
```

`SyncDataset` gains (before `tombstones`):
```kotlin
    val bodyWeights: List<SyncBodyWeightDto>,
```

`toJson()` gains (before the `tombstones` block):
```kotlin
    put("body_weights", JSONArray().also { arr ->
        bodyWeights.forEach { b ->
            arr.put(JSONObject().apply {
                put("date", b.date)
                put("grams", b.grams)
                put("updated_at", b.updatedAt)
            })
        }
    })
```

`parseSyncDataset` gains (before the `return`):
```kotlin
    val bodyWeights = json.optJSONArray("body_weights").mapObjects { b ->
        SyncBodyWeightDto(
            date = b.optString("date"),
            grams = b.optLong("grams", 0),
            updatedAt = b.optLong("updated_at", 0)
        )
    }
```
and the `return SyncDataset(...)` gains `bodyWeights = bodyWeights,`.

- [ ] **Step 3: Service.** In `RestApiSyncService.kt`:

Constructor — append a final parameter:
```kotlin
    private val bodyWeightRepository: BodyWeightRepository? = null
```
(+ import `fi.okko.training_calculator.data.BodyWeightRepository`).

`RestImportStats` gains `val importedBodyWeights: Int = 0`; `RestUploadStats` gains `val uploadedBodyWeights: Int = 0`. Where `syncAll()` builds the pushed stats from `local.<list>.size`, add `uploadedBodyWeights = local.bodyWeights.size`.

`buildSyncDataset()` — before the `return SyncDataset(...)`:
```kotlin
        val bodyWeights = requireNotNull(bodyWeightRepository).list().map { b ->
            SyncBodyWeightDto(date = b.dateKey, grams = b.grams, updatedAt = b.updatedAtMillis)
        }
```
and add `bodyWeights = bodyWeights,` to the returned `SyncDataset(...)`.

`applySyncDataset()` — add a counter `var importedBodyWeights = 0` next to the others, a step after the moves step:
```kotlin
        // Body weights: LWW by date key.
        remote.bodyWeights.forEach { b ->
            if (b.date.isBlank()) return@forEach
            if (SyncMeta.isTombstonedAfter(db, SyncMeta.BODY_WEIGHT, b.date, b.updatedAt)) return@forEach
            if (requireNotNull(bodyWeightRepository).applyRemote(b.date, b.grams, b.updatedAt)) {
                importedBodyWeights++
            }
        }
```
and `importedBodyWeights = importedBodyWeights,` in the returned `RestImportStats(...)`.

`applyRemoteTombstone()` — add a branch to the `when (t.entity)`:
```kotlin
                SyncMeta.BODY_WEIGHT ->
                    db.execSQL(
                        "DELETE FROM body_weights WHERE date_key = ? AND updated_at < ?",
                        arrayOf<Any>(t.key, t.deletedAt)
                    )
```

Fix any other `SyncDataset(...)` construction sites the compiler flags (e.g. in `RestApiSyncServiceTest.kt`, pass `bodyWeights = emptyList()`).

- [ ] **Step 4: Wire the dependency.** In `TrainingApp.kt`, update the service construction:

```kotlin
    val restApiSyncService: RestApiSyncService by lazy {
        RestApiSyncService(
            syncSettingsStore, moveRepository, workoutRepository, regimeRepository, dbHelper,
            bodyWeightRepository
        )
    }
```

- [ ] **Step 5: Run tests — expect PASS — and commit**

```bash
./gradlew :app:testDebugUnitTest
git add app/src/main/java/fi/okko/training_calculator/sync/SyncContract.kt app/src/main/java/fi/okko/training_calculator/sync/RestApiSyncService.kt app/src/main/java/fi/okko/training_calculator/TrainingApp.kt app/src/test/java/fi/okko/training_calculator/sync/SyncContractTest.kt
git commit -m "Sync body weights through contract v3.1"
```
(Also stage `RestApiSyncServiceTest.kt` if it needed the new constructor/dataset argument.)

---

### Task 6: App — Settings kg|lb toggle + Stats "Body weight" section + merge

**Repo:** `/home/okko/AndroidStudioProjects/Training_calculator`

**Files:**
- Create: `app/src/main/java/fi/okko/training_calculator/settings/DisplayPrefs.kt`
- Modify: `app/src/main/java/fi/okko/training_calculator/settings/SettingsViewModel.kt` (uiState, init, new action)
- Modify: `app/src/main/java/fi/okko/training_calculator/settings/SettingsScreen.kt` (Units card + new param)
- Modify: `app/src/main/java/fi/okko/training_calculator/stats/StatsViewModel.kt` (constructor, uiState, actions)
- Modify: `app/src/main/java/fi/okko/training_calculator/stats/StatsScreen.kt` (BodyWeightSection + params)
- Modify: `app/src/main/java/fi/okko/training_calculator/AppViewModelFactory.kt` (both ViewModel branches + constructor)
- Modify: `app/src/main/java/fi/okko/training_calculator/MainActivity.kt` (factory construction + both screens' call sites)
- Modify: `README.md` (feature note)

**Interfaces:**
- Consumes: `WeightUnits`, `DateKeys` (Task 3), `BodyWeightRepository`, `BodyWeightEntry`, `TrainingApp.bodyWeightRepository` (Task 4).
- Produces: `DisplayPrefs(context)` with `useKg(): Boolean` (default true) / `setUseKg(Boolean)`; `TrainingApp.displayPrefs`; `SettingsViewModel.onWeightUnitChanged(Boolean)` + `SettingsUiState.useKg`; `StatsViewModel(workoutRepository, bodyWeightRepository, displayPrefs)` with `StatsUiState.bodyWeights/useKg/weightInput/weightInputError/weightDateKey` and actions `onWeightInputChanged(String)`, `onWeightDateSelected(Long)` (UTC millis), `saveBodyWeight()`, `deleteBodyWeight(String)`.

- [ ] **Step 1: DisplayPrefs.** Create `settings/DisplayPrefs.kt`:

```kotlin
package fi.okko.training_calculator.settings

import android.content.Context
import android.content.SharedPreferences

/** Non-secret, per-device display preferences (plain SharedPreferences). */
class DisplayPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("display_prefs", Context.MODE_PRIVATE)

    fun useKg(): Boolean = prefs.getBoolean(KEY_WEIGHT_UNIT_KG, true)

    fun setUseKg(useKg: Boolean) {
        prefs.edit().putBoolean(KEY_WEIGHT_UNIT_KG, useKg).apply()
    }

    companion object {
        private const val KEY_WEIGHT_UNIT_KG = "weight_unit_kg"
    }
}
```

In `TrainingApp.kt` add:
```kotlin
    val displayPrefs: DisplayPrefs by lazy { DisplayPrefs(this) }
```

- [ ] **Step 2: Settings toggle.** `SettingsViewModel.kt`: constructor gains `private val displayPrefs: DisplayPrefs`; `SettingsUiState` gains `val useKg: Boolean = true`; in `init` (where other state is loaded) add `uiState = uiState.copy(useKg = displayPrefs.useKg())`; new action:

```kotlin
    fun onWeightUnitChanged(useKg: Boolean) {
        displayPrefs.setUseKg(useKg)
        uiState = uiState.copy(useKg = useKg)
    }
```

`SettingsScreen.kt`: add parameter `onWeightUnitChanged: (Boolean) -> Unit` and a Units card (place it above the Backup and Restore card), mirroring the existing Card pattern:

```kotlin
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Units", style = MaterialTheme.typography.titleSmall)
                Text("Body weight is shown and entered in this unit.")
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = uiState.useKg,
                        onClick = { onWeightUnitChanged(true) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) { Text("kg") }
                    SegmentedButton(
                        selected = !uiState.useKg,
                        onClick = { onWeightUnitChanged(false) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) { Text("lb") }
                }
            }
        }
```
(imports: `androidx.compose.material3.SegmentedButton`, `SegmentedButtonDefaults`, `SingleChoiceSegmentedButtonRow`).

- [ ] **Step 3: StatsViewModel.** Constructor becomes:

```kotlin
class StatsViewModel(
    private val repository: WorkoutRepository,
    private val bodyWeightRepository: BodyWeightRepository,
    private val displayPrefs: DisplayPrefs
) : ViewModel() {
```

`StatsUiState` gains:
```kotlin
    val bodyWeights: List<BodyWeightEntry> = emptyList(),
    val useKg: Boolean = true,
    val weightInput: String = "",
    val weightInputError: String? = null,
    val weightDateKey: String = DateKeys.today(),
```

Inside `refreshStats()`'s existing `withContext(Dispatchers.IO)` block, also load `val bodyWeights = bodyWeightRepository.list()` and include `bodyWeights = bodyWeights, useKg = displayPrefs.useKg()` in the final `uiState = uiState.copy(...)`. New actions:

```kotlin
    fun onWeightInputChanged(value: String) {
        uiState = uiState.copy(weightInput = value, weightInputError = null)
    }

    fun onWeightDateSelected(utcMillis: Long) {
        uiState = uiState.copy(weightDateKey = DateKeys.fromUtcMillis(utcMillis))
    }

    fun saveBodyWeight() {
        val grams = WeightUnits.parseToGrams(uiState.weightInput, uiState.useKg)
        if (grams == null) {
            uiState = uiState.copy(weightInputError = "Enter a weight like 84.6")
            return
        }
        val dateKey = uiState.weightDateKey
        viewModelScope.launch {
            withContext(Dispatchers.IO) { bodyWeightRepository.upsert(dateKey, grams) }
            val entries = withContext(Dispatchers.IO) { bodyWeightRepository.list() }
            uiState = uiState.copy(
                bodyWeights = entries,
                weightInput = "",
                weightDateKey = DateKeys.today()
            )
        }
    }

    fun deleteBodyWeight(dateKey: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { bodyWeightRepository.delete(dateKey) }
            val entries = withContext(Dispatchers.IO) { bodyWeightRepository.list() }
            uiState = uiState.copy(bodyWeights = entries)
        }
    }
```
(imports: `fi.okko.training_calculator.data.BodyWeightRepository`, `BodyWeightEntry`, `DateKeys`, `fi.okko.training_calculator.settings.DisplayPrefs`, `fi.okko.training_calculator.ui.common.WeightUnits`).

- [ ] **Step 4: Stats UI.** In `StatsScreen.kt`, add parameters `onWeightInputChanged: (String) -> Unit`, `onWeightDateSelected: (Long) -> Unit`, `onSaveWeight: () -> Unit`, `onDeleteWeight: (String) -> Unit`; render `BodyWeightSection(...)` as the FIRST child of the screen's top-level content Column (above the tab selector). Add:

```kotlin
private val BODY_WEIGHT_SERIES_COLOR = Color(0xFF1E88E5)

@Composable
private fun BodyWeightSection(
    uiState: StatsUiState,
    onWeightInputChanged: (String) -> Unit,
    onWeightDateSelected: (Long) -> Unit,
    onSaveWeight: () -> Unit,
    onDeleteWeight: (String) -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    val unitLabel = if (uiState.useKg) "kg" else "lb"

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Body weight", style = MaterialTheme.typography.titleSmall)
            uiState.bodyWeights.lastOrNull()?.let { latest ->
                Text("Current: ${WeightUnits.format(latest.grams, uiState.useKg)} (${latest.dateKey})")
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = uiState.weightInput,
                    onValueChange = onWeightInputChanged,
                    label = { Text("Weight ($unitLabel)") },
                    isError = uiState.weightInputError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showDatePicker = true }) { Text(uiState.weightDateKey) }
                Button(onClick = onSaveWeight) { Text("Save") }
            }
            uiState.weightInputError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (uiState.bodyWeights.size >= 2) {
                BodyWeightChart(uiState.bodyWeights, uiState.useKg)
            }
            if (uiState.bodyWeights.isNotEmpty()) {
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(if (showHistory) "Hide history" else "Show history (${uiState.bodyWeights.size})")
                }
            }
            if (showHistory) {
                uiState.bodyWeights.asReversed().forEach { entry ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${entry.dateKey}   ${WeightUnits.format(entry.grams, uiState.useKg)}",
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { pendingDelete = entry.dateKey }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete entry")
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateKeys.toUtcMillis(uiState.weightDateKey)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let(onWeightDateSelected)
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancel") } }
        ) { DatePicker(state = pickerState) }
    }

    pendingDelete?.let { dateKey ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete entry?") },
            text = { Text("Remove the weight logged on $dateKey?") },
            confirmButton = {
                TextButton(onClick = { onDeleteWeight(dateKey); pendingDelete = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun BodyWeightChart(entries: List<BodyWeightEntry>, useKg: Boolean) {
    val series = remember(entries, useKg) {
        entries.mapIndexed { index, entry ->
            val value = if (useKg) WeightUnits.gramsToKg(entry.grams) else WeightUnits.gramsToLb(entry.grams)
            FloatEntry(index.toFloat(), value.toFloat())
        }
    }
    val model = remember(series) { entryModelOf(series) }
    Chart(
        chart = lineChart(lines = listOf(lineSpec(lineColor = BODY_WEIGHT_SERIES_COLOR))),
        model = model,
        startAxis = rememberStartAxis(),
        bottomAxis = rememberBottomAxis(),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
    )
}
```
(reuse the vico imports already present in `StatsScreen.kt`; add `DatePicker`, `DatePickerDialog`, `rememberDatePickerState`, `AlertDialog`, `Icons.Default.Delete`, `KeyboardOptions`, `KeyboardType` imports as needed; imports for `WeightUnits`, `DateKeys`, `BodyWeightEntry`.)

- [ ] **Step 5: Wiring.** `AppViewModelFactory.kt`: constructor gains `private val bodyWeightRepository: BodyWeightRepository` and `private val displayPrefs: DisplayPrefs`; branches become:

```kotlin
            modelClass.isAssignableFrom(StatsViewModel::class.java) ->
                StatsViewModel(workoutRepository, bodyWeightRepository, displayPrefs) as T
```
and add `displayPrefs = displayPrefs,` to the `SettingsViewModel(...)` branch. `MainActivity.kt`: pass `app.bodyWeightRepository` and `app.displayPrefs` where the factory is constructed; add `onWeightUnitChanged = settingsViewModel::onWeightUnitChanged` to the `SettingsScreen(...)` call; add the four new callbacks to the `StatsScreen(...)` call (`statsViewModel::onWeightInputChanged`, `statsViewModel::onWeightDateSelected`, `statsViewModel::saveBodyWeight`, `statsViewModel::deleteBodyWeight`). No new refresh wiring is needed: the Stats tab's `LaunchedEffect(Unit)` and the `dataReloadVersion` observer both call `refreshStats()`, which now loads body weights too.

- [ ] **Step 6: README.** In the app `README.md` feature list, add a bullet:

```markdown
- **Body weight tracking** — log your weight (one entry per day) on the Stats tab, view the trend chart, and switch kg/lb in Settings. Stored in grams; synced via contract v3.1 (`body_weights` array).
```

- [ ] **Step 7: Verify, merge**

```bash
./gradlew assembleDebug :app:testDebugUnitTest lint
git add app/src/main/java/fi/okko/training_calculator/settings/DisplayPrefs.kt app/src/main/java/fi/okko/training_calculator/settings/SettingsViewModel.kt app/src/main/java/fi/okko/training_calculator/settings/SettingsScreen.kt app/src/main/java/fi/okko/training_calculator/stats/StatsViewModel.kt app/src/main/java/fi/okko/training_calculator/stats/StatsScreen.kt app/src/main/java/fi/okko/training_calculator/AppViewModelFactory.kt app/src/main/java/fi/okko/training_calculator/MainActivity.kt app/src/main/java/fi/okko/training_calculator/TrainingApp.kt README.md
git commit -m "Add body-weight section to Stats and kg/lb unit setting"
git checkout development && git merge feature/body-weight
./gradlew :app:testDebugUnitTest
```

---

### Task 7: Webapp — weight helpers + dataset-store mutations (TDD)

**Repo:** `/home/okko/AndroidStudioProjects/training-calculator-web`

**Files:**
- Create: `src/weight.js`
- Modify: `src/sync/contract.js` (ENTITY + emptyDataset)
- Modify: `src/stores/dataset.js` (two mutations)
- Modify: `src/charts.js` (bodyWeightSeries)
- Test: `src/__tests__/weight.test.js` (create)
- Test: `src/stores/__tests__/dataset.test.js` (extend)

**Interfaces:**
- Produces: `weight.js` exports `kgToGrams/lbToGrams/gramsToKg/gramsToLb/formatWeight(grams, useKg)/parseToGrams(input, useKg)`; `ENTITY.BODY_WEIGHT === 'body_weight'`; dataset store `upsertBodyWeight(date, grams)` / `deleteBodyWeight(date)`; `bodyWeightSeries(bodyWeights, sinceMs)` → sorted `[timestampMs, grams]` pairs.

- [ ] **Step 1: Branch**

```bash
cd /home/okko/AndroidStudioProjects/training-calculator-web
git checkout development && git checkout -b feature/body-weight
```

- [ ] **Step 2: Failing tests.** Create `src/__tests__/weight.test.js`:

```js
import { describe, expect, it } from 'vitest'
import { kgToGrams, lbToGrams, gramsToKg, gramsToLb, formatWeight, parseToGrams } from '../weight'

describe('weight helpers', () => {
  it('converts kg and lb to grams', () => {
    expect(kgToGrams(84.6)).toBe(84600)
    expect(lbToGrams(186.5)).toBe(84595)
  })

  it('converts grams back to display units', () => {
    expect(gramsToKg(84600)).toBeCloseTo(84.6, 9)
    expect(gramsToLb(84595)).toBeCloseTo(186.5, 3)
  })

  it('formats one decimal with unit', () => {
    expect(formatWeight(84600, true)).toBe('84.6 kg')
    expect(formatWeight(84595, false)).toBe('186.5 lb')
  })

  it('parses dot and comma input to grams', () => {
    expect(parseToGrams('84.6', true)).toBe(84600)
    expect(parseToGrams(' 84,6 ', true)).toBe(84600)
    expect(parseToGrams('186.5', false)).toBe(84595)
  })

  it('rejects invalid and non-positive input', () => {
    expect(parseToGrams('abc', true)).toBeNull()
    expect(parseToGrams('', true)).toBeNull()
    expect(parseToGrams('0', true)).toBeNull()
    expect(parseToGrams('-5', false)).toBeNull()
  })
})
```

Extend `src/stores/__tests__/dataset.test.js` with:

```js
  it('stamps body-weight upserts and overwrites the same date', () => {
    const store = useDatasetStore()
    vi.setSystemTime(1720000000000)
    store.upsertBodyWeight('2026-07-10', 84600)
    store.upsertBodyWeight('2026-07-10', 85000)
    expect(store.data.body_weights).toHaveLength(1)
    expect(store.data.body_weights[0]).toEqual({ date: '2026-07-10', grams: 85000, updated_at: 1720000000000 })
    expect(store.dirty).toBe(true)
  })

  it('tombstones body-weight deletes by raw date key', () => {
    const store = useDatasetStore()
    vi.setSystemTime(42)
    store.upsertBodyWeight('2026-07-10', 84600)
    store.deleteBodyWeight('2026-07-10')
    expect(store.data.body_weights).toHaveLength(0)
    expect(store.data.tombstones).toEqual([{ entity: 'body_weight', key: '2026-07-10', deleted_at: 42 }])
  })
```

Run: `npx vitest run` — expected: FAIL (missing module `../weight`, `upsertBodyWeight` is not a function).

- [ ] **Step 3: Implement.** Create `src/weight.js`:

```js
// Body-weight unit helpers. Storage is ALWAYS integer grams; kg/lb is display-only.
export const GRAMS_PER_LB = 453.59237

export const kgToGrams = (kg) => Math.round(kg * 1000)
export const lbToGrams = (lb) => Math.round(lb * GRAMS_PER_LB)
export const gramsToKg = (g) => g / 1000
export const gramsToLb = (g) => g / GRAMS_PER_LB

/** "84.6 kg" / "186.5 lb" — one decimal. */
export function formatWeight(grams, useKg) {
  const value = useKg ? gramsToKg(grams) : gramsToLb(grams)
  return `${value.toFixed(1)} ${useKg ? 'kg' : 'lb'}`
}

/** Parses user input in the selected unit to grams; null when invalid or non-positive. */
export function parseToGrams(input, useKg) {
  const trimmed = String(input).trim().replace(',', '.')
  if (!trimmed) return null
  const value = Number(trimmed)
  if (!Number.isFinite(value) || value <= 0) return null
  return useKg ? kgToGrams(value) : lbToGrams(value)
}
```

In `src/sync/contract.js`: add `BODY_WEIGHT: 'body_weight',` to `ENTITY` and `body_weights: [],` to `emptyDataset()`.

In `src/stores/dataset.js` add after the moves mutations:

```js
    // ── body weights ──
    upsertBodyWeight(date, grams) {
      upsertStamped(this.data.body_weights, (b) => b.date === date, { date, grams }, Date.now())
      this._markDirty()
    },
    deleteBodyWeight(date) {
      this.data.body_weights = this.data.body_weights.filter((b) => b.date !== date)
      recordTombstone(this.data.tombstones, ENTITY.BODY_WEIGHT, date, Date.now())
      this._markDirty()
    },
```

In `src/charts.js` add:

```js
/** Body weight over time: sorted [timestampMs, grams] pairs for a time-axis line. */
export function bodyWeightSeries(bodyWeights, sinceMs) {
  return bodyWeights
    .map((b) => [Date.parse(b.date), b.grams])
    .filter(([t]) => Number.isFinite(t) && (!sinceMs || t >= sinceMs))
    .sort((a, b) => a[0] - b[0])
}
```

- [ ] **Step 4: Run — expect PASS — and commit**

```bash
npx vitest run
git add src/weight.js src/sync/contract.js src/stores/dataset.js src/charts.js src/__tests__/weight.test.js src/stores/__tests__/dataset.test.js
git commit -m "Add body-weight helpers and dataset-store mutations"
```

---

### Task 8: Webapp — Stats card + admin chart + deploy + merge

**Repo:** `/home/okko/AndroidStudioProjects/training-calculator-web`

**Files:**
- Modify: `src/api.js` (unit-pref localStorage key)
- Modify: `src/pages/StatsPage.vue` (Body weight card)
- Modify: `src/pages/AdminUserDataPage.vue` (weight chart, kg only)
- Deploy: build output → `/home/okko/AndroidStudioProjects/training-calculator-backup/webapp-dist/`

**Interfaces:**
- Consumes: `weight.js` helpers, `dataset.upsertBodyWeight/deleteBodyWeight`, `bodyWeightSeries` (Task 7); existing StatsPage `axisStyle`, `AQUA` (#1baf7a), `sinceMs`, `use([...])` registration (LineChart already registered).
- Produces: `WEIGHT_UNIT_KEY = 'tc_weight_unit'` in `src/api.js` (values `'kg'` / `'lb'`).

- [ ] **Step 1: Unit key.** In `src/api.js`, next to the other `tc_*` constants:

```js
export const WEIGHT_UNIT_KEY = 'tc_weight_unit'
```

- [ ] **Step 2: Stats card.** In `src/pages/StatsPage.vue` script setup, add imports:

```js
import { useQuasar } from 'quasar'
import { WEIGHT_UNIT_KEY } from '../api'
import { gramsToKg, gramsToLb, parseToGrams, formatWeight } from '../weight'
import { bodyWeightSeries } from '../charts'   // merge into the existing ../charts import
```

and state/logic (after the existing range/select code):

```js
const $q = useQuasar()
const unit = ref(localStorage.getItem(WEIGHT_UNIT_KEY) === 'lb' ? 'lb' : 'kg')
watch(unit, (u) => localStorage.setItem(WEIGHT_UNIT_KEY, u))
const useKg = computed(() => unit.value === 'kg')

const weightInput = ref('')
const weightDate = ref(new Date().toISOString().slice(0, 10))

function addWeight() {
  const grams = parseToGrams(weightInput.value, useKg.value)
  if (!grams || !weightDate.value) return
  dataset.upsertBodyWeight(weightDate.value, grams)
  weightInput.value = ''
}

function removeWeight(entry) {
  $q.dialog({
    title: 'Delete entry?',
    message: `Remove the weight logged on ${entry.date}?`,
    cancel: true,
  }).onOk(() => dataset.deleteBodyWeight(entry.date))
}

const weightPairs = computed(() => bodyWeightSeries(dataset.data.body_weights, sinceMs.value))
const weightHistory = computed(() =>
  [...dataset.data.body_weights].sort((a, b) => (a.date < b.date ? 1 : -1)))

const bodyWeightOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  grid: { left: 60, right: 16, top: 16, bottom: 28 },
  xAxis: { type: 'time', ...axisStyle },
  yAxis: { type: 'value', scale: true, ...axisStyle },
  series: [{
    type: 'line',
    data: weightPairs.value.map(([t, g]) => [t, +(useKg.value ? gramsToKg(g) : gramsToLb(g)).toFixed(1)]),
    color: AQUA,
    lineStyle: { width: 2 },
    symbolSize: 8,
  }],
}))
```

Template — add this card as the FIRST column inside the page's `row q-col-gutter-md` div:

```html
<div class="col-12 col-md-6">
  <q-card flat bordered>
    <q-card-section>
      <div class="row items-center q-mb-sm">
        <div class="text-subtitle2">Body weight</div>
        <q-space />
        <q-btn-toggle
          v-model="unit" dense unelevated toggle-color="primary"
          :options="[{ label: 'kg', value: 'kg' }, { label: 'lb', value: 'lb' }]"
        />
      </div>
      <div class="row q-gutter-sm items-center q-mb-sm">
        <q-input v-model="weightInput" dense outlined :label="`Weight (${unit})`" style="width: 130px"
          @keyup.enter="addWeight" />
        <q-input v-model="weightDate" dense outlined type="date" style="width: 160px" />
        <q-btn color="primary" label="Save" @click="addWeight" />
      </div>
      <v-chart v-if="weightPairs.length >= 2" :option="bodyWeightOption" autoresize style="height: 220px" />
      <q-expansion-item v-if="weightHistory.length" dense :label="`History (${weightHistory.length})`">
        <q-list dense>
          <q-item v-for="entry in weightHistory" :key="entry.date">
            <q-item-section>{{ entry.date }}</q-item-section>
            <q-item-section>{{ formatWeight(entry.grams, useKg) }}</q-item-section>
            <q-item-section side>
              <q-btn flat dense round icon="delete" @click="removeWeight(entry)" />
            </q-item-section>
          </q-item>
        </q-list>
      </q-expansion-item>
    </q-card-section>
  </q-card>
</div>
```

- [ ] **Step 3: Admin browse chart.** In `src/pages/AdminUserDataPage.vue`: import `bodyWeightSeries` from `../charts` and `gramsToKg` from `../weight`; ensure `LineChart` and `GridComponent`/`TooltipComponent` are in that page's `use([...])` (add if missing); add a computed:

```js
const bodyWeightOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  grid: { left: 60, right: 16, top: 16, bottom: 28 },
  xAxis: { type: 'time' },
  yAxis: { type: 'value', scale: true },
  series: [{
    type: 'line',
    data: bodyWeightSeries(data.value?.body_weights || [], null)
      .map(([t, g]) => [t, +gramsToKg(g).toFixed(1)]),
    lineStyle: { width: 2 },
    symbolSize: 8,
  }],
}))
```
(`data` = whatever ref that page already stores the fetched dataset in — match its existing name), and a card in the template shown when `(data?.body_weights || []).length >= 2`:

```html
<q-card flat bordered v-if="(data?.body_weights || []).length >= 2">
  <q-card-section>
    <div class="text-subtitle2">Body weight (kg)</div>
    <v-chart :option="bodyWeightOption" autoresize style="height: 220px" />
  </q-card-section>
</q-card>
```

- [ ] **Step 4: Verify, deploy, merge**

```bash
npx vitest run && npm run build
rm -rf ../training-calculator-backup/webapp-dist/* && cp -r dist/* ../training-calculator-backup/webapp-dist/
git add src/api.js src/pages/StatsPage.vue src/pages/AdminUserDataPage.vue
git commit -m "Add body-weight card to Stats and admin data browse"
git checkout development && git merge feature/body-weight
npx vitest run
```

- [ ] **Step 5: E2E checklist (manual, against the live stack)**

1. `cd ../training-calculator-backup && docker compose up -d --build` (applies migration 0005 and serves the new webapp).
2. Phone: log weight on Stats tab → Settings → Sync now → webapp Stats shows the entry/chart.
3. Webapp: add a weight for a past date → phone sync (relaunch or Sync now) → phone chart shows it.
4. Webapp: delete an entry → phone sync → gone on phone (tombstone).
5. Toggle kg/lb on each client independently — values re-render, stored grams unchanged.
