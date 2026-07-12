# Body View — Measurements & Photos Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Body bottom-nav destination (Measurements | Photos sub-tabs) with weight (moved from Stats), height + BMI, blood-pressure tracking (morning/evening, optional pulse), gallery photo import — synced via contract v3.2 across app, backend, and webapp (new Measurements page).

**Architecture:** Mirror the body_weights pattern end-to-end: app tables + repositories with strict-LWW `applyRemote` and `"date|slot"` tombstones, additive dataset-doc fields, backend LWW upserts, webapp Pinia dataset mutations. UI: new `BodyViewModel`/`BodyScreen` in the app, `MeasurementsPage.vue` in the webapp.

**Tech Stack:** Kotlin/Compose/vico + raw SQLite; Go/pgx/goose/testcontainers; Vue3/Quasar/Pinia/vue-echarts/Vitest.

## Global Constraints

- Spec: `docs/superpowers/specs/2026-07-12-body-view-measurements-design.md`.
- Git per CLAUDE.md: no AI attribution; small commits; branch from `development`, merge back, **no push**, keep branches; stage files explicitly (never `git add -A`; never stage AGENTS.md/CLAUDE.md/TODO_EDIT_WORKOUT.md/docs/dbpw.txt/.idea).
- Repos/branches: backend `../training-calculator-backup` → `feature/measurements-sync`; app (this repo) → `feature/body-view`; webapp `../training-calculator-web` → `feature/measurements-page`. Execute in that order.
- App DB_VERSION 14 → **15**. Sync contract v3.1 → **v3.2**. Backend migrations **0008**, **0009**.
- Slots are exactly `"morning"` / `"evening"`. BP tombstone entity `"blood_pressure"`, key `"<date>|<slot>"`. Height stored as integer **cm**, nullable. Strict LWW everywhere: strictly newer `updated_at` wins.
- Never commit with red tests. Verify per repo: Go `go test ./... && go vet ./...`; app `./gradlew assembleDebug :app:testDebugUnitTest lint`; webapp `npx vitest run && npm run build` (+ deploy `dist/spa` → `../training-calculator-backup/webapp-dist/`).

---

### Task 1: Backend — migrations + model (branch `feature/measurements-sync`)

**Files:**
- Create: `internal/store/migrations/0008_user_profiles.sql`, `internal/store/migrations/0009_blood_pressures.sql`
- Modify: `internal/model/model.go` (BodyWeight block is at :144–:158; NewDataset init at :174)

**Interfaces produced:** `model.Profile{HeightCm *int; UpdatedAt int64}`, `model.BloodPressure{Date, Slot string; Systolic, Diastolic int; Pulse *int; UpdatedAt int64}`, `Dataset.Profile *Profile` (`json:"profile,omitempty"`), `Dataset.BloodPressures []BloodPressure` (`json:"blood_pressures"`).

- [ ] **Step 1: migrations**

```sql
-- 0008_user_profiles.sql
-- +goose Up
CREATE TABLE user_profiles (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    height_cm INT,
    client_updated_at BIGINT NOT NULL
);
```

```sql
-- 0009_blood_pressures.sql
-- +goose Up
CREATE TABLE blood_pressures (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    date TEXT NOT NULL,
    slot TEXT NOT NULL,
    systolic INT NOT NULL,
    diastolic INT NOT NULL,
    pulse INT,
    client_updated_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, date, slot)
);
```

Match the exact goose header style of `0005_body_weights.sql` (read it first; include `-- +goose Down` only if the existing files do).

- [ ] **Step 2: model types** — add after the BodyWeight block:

```go
// Profile is the single-value user profile (currently just height).
type Profile struct {
	HeightCm  *int  `json:"height_cm"`
	UpdatedAt int64 `json:"updated_at"`
}

// BloodPressure is one reading, keyed by (date, slot). Slot: "morning"|"evening".
type BloodPressure struct {
	Date      string `json:"date"`
	Slot      string `json:"slot"`
	Systolic  int    `json:"systolic"`
	Diastolic int    `json:"diastolic"`
	Pulse     *int   `json:"pulse"`
	UpdatedAt int64  `json:"updated_at"`
}
```

Add `Profile *Profile \`json:"profile,omitempty"\`` and `BloodPressures []BloodPressure \`json:"blood_pressures"\`` to `Dataset`; init `BloodPressures: []BloodPressure{}` in `NewDataset`.

- [ ] **Step 3:** `go build ./...` green. Commit: `Add profile and blood-pressure model + migrations`.

### Task 2: Backend — store LWW wiring + contract tests

**Files:**
- Modify: `internal/store/postgres.go` (`upsertBodyWeights` :148, LoadDataset body_weights read :312, SaveDataset call :541, `applyTombstone` `case "body_weight"` :581)
- Test: `internal/httpapi/contract_test.go`

**Interfaces produced:** dataset docs round-trip `profile` and `blood_pressures` with strict LWW; tombstone `blood_pressure` with key `date|slot`.

- [ ] **Step 1: failing contract tests.** Read the existing body-weight contract tests first and mirror their helpers exactly. Cases:
  - `TestContract_Profile`: upload `profile{height_cm:178, updated_at:1000}` → load returns it; upload `{height_cm:180, updated_at:500}` → still 178; `{height_cm:180, updated_at:2000}` → 180; `{height_cm:null, updated_at:3000}` → null height (row kept, LWW timestamp 3000).
  - `TestContract_BloodPressures`: upload reading (2026-07-12, morning, 128/82, pulse 65, t=1000) → round-trips; older overwrite (t=500) loses, newer (t=2000, 130/85, pulse null) wins; tombstone `{entity:"blood_pressure", key:"2026-07-12|morning", deleted_at:3000}` deletes it; re-upload with t=2500 stays deleted (tombstonedAfter), with t=3500 resurrects.
- [ ] **Step 2:** run `go test ./internal/httpapi/ -run 'Profile|BloodPressure' -count=1` — FAIL (fields dropped).
- [ ] **Step 3: store implementation.**

```go
func upsertProfile(ctx context.Context, q querier, userID int64, p *model.Profile) error {
	if p == nil {
		return nil
	}
	_, err := q.Exec(ctx, `
		INSERT INTO user_profiles (user_id, height_cm, client_updated_at)
		VALUES ($1, $2, $3)
		ON CONFLICT (user_id) DO UPDATE
		SET height_cm = EXCLUDED.height_cm, client_updated_at = EXCLUDED.client_updated_at
		WHERE user_profiles.client_updated_at < EXCLUDED.client_updated_at`,
		userID, p.HeightCm, p.UpdatedAt)
	return err
}

func upsertBloodPressures(ctx context.Context, q querier, userID int64, readings []model.BloodPressure) error {
	const sql = `
		INSERT INTO blood_pressures (user_id, date, slot, systolic, diastolic, pulse, client_updated_at)
		VALUES ($1, $2, $3, $4, $5, $6, $7)
		ON CONFLICT (user_id, date, slot) DO UPDATE
		SET systolic = EXCLUDED.systolic, diastolic = EXCLUDED.diastolic,
		    pulse = EXCLUDED.pulse, client_updated_at = EXCLUDED.client_updated_at
		WHERE blood_pressures.client_updated_at < EXCLUDED.client_updated_at`
	for _, r := range readings {
		if skip, err := tombstonedAfter(ctx, q, userID, "blood_pressure", r.Date+"|"+r.Slot, r.UpdatedAt); err != nil {
			return err
		} else if skip {
			continue
		}
		if _, err := q.Exec(ctx, sql, userID, r.Date, r.Slot, r.Systolic, r.Diastolic, r.Pulse, r.UpdatedAt); err != nil {
			return err
		}
	}
	return nil
}
```

SaveDataset: call both right after the `upsertBodyWeights` call. LoadDataset: read the single profile row (`SELECT height_cm, client_updated_at FROM user_profiles WHERE user_id = $1` → set `ds.Profile` when found) and `SELECT date, slot, systolic, diastolic, pulse, client_updated_at FROM blood_pressures WHERE user_id = $1 ORDER BY date, slot DESC` — **note:** `slot DESC` yields evening-after-morning? No: `'morning' > 'evening'` alphabetically is false — `'evening' < 'morning'`, so plain `ORDER BY date, slot` gives evening,morning. Use `ORDER BY date, CASE slot WHEN 'morning' THEN 0 ELSE 1 END`. applyTombstone gains:

```go
	case "blood_pressure":
		parts := strings.SplitN(key, "|", 2)
		if len(parts) != 2 {
			return nil
		}
		_, err := q.Exec(ctx,
			`DELETE FROM blood_pressures
			 WHERE user_id = $1 AND date = $2 AND slot = $3 AND client_updated_at < $4`,
			userID, parts[0], parts[1], deletedAt)
		return err
```

(adapt to the function's actual variable names/flow; `strings` may need importing).

- [ ] **Step 4:** targeted tests pass, then `go test ./... && go vet ./...` green. Commit: `Sync profile and blood pressures with LWW and tombstones`.

### Task 3: Backend — README v3.2 + merge

- [ ] Update `README.md` contract section: v3.2, `profile` object (nullable `height_cm`, no tombstone, absent = no change), `blood_pressures` array (nullable `pulse`, tombstone entity `blood_pressure`, key `date|slot`), migrations 0008/0009.
- [ ] Commit `Document contract v3.2`; merge `feature/measurements-sync` → `development` (`git checkout development && git merge feature/measurements-sync`), re-run `go test ./...` on the result. Do not delete the branch.

### Task 4: App — DB v15, entities, repositories, HeightUnits (branch `feature/body-view`)

**Files:**
- Modify: `data/TrainingDbHelper.kt` (DB_VERSION :391 → 15; onUpgrade tail :62–65), `data/SyncMeta.kt` (add `const val BLOOD_PRESSURE = "blood_pressure"`), `settings/SettingsDataService.kt` (TABLES_DELETE_ORDER :49 — add `"blood_pressures"`, `"user_profile"` next to `"body_weights"` :67)
- Create: `data/ProfileRepository.kt`, `data/BloodPressureRepository.kt`, `ui/common/HeightUnits.kt`
- Test: `app/src/test/java/fi/okko/training_calculator/ui/common/HeightUnitsTest.kt`

**Interfaces produced:**
- `UserProfile(heightCm: Int?, updatedAtMillis: Long)`; `ProfileRepository.getProfile(): UserProfile?`, `setHeightCm(heightCm: Int?)`, `applyRemote(heightCm: Int?, updatedAtMillis: Long): Boolean`
- `BloodPressureEntry(dateKey: String, slot: String, systolic: Int, diastolic: Int, pulse: Int?, updatedAtMillis: Long)`; `BloodPressureRepository.list(): List<BloodPressureEntry>` (date asc, morning before evening), `upsert(dateKey, slot, systolic, diastolic, pulse: Int?): Boolean`, `delete(dateKey, slot)`, `applyRemote(entry fields + updatedAt): Boolean`
- `HeightUnits.cmToFeetInches(cm: Int): Pair<Int, Int>`, `feetInchesToCm(feet: Int, inches: Int): Int`, `formatHeight(cm: Int, useCm: Boolean): String`, `bmi(weightGrams: Long, heightCm: Int): Double`, `bmiCategory(bmi: Double): String`

- [ ] **Step 1: failing HeightUnitsTest** (JVM, plain JUnit4 like `RunTrackerTest`):

```kotlin
class HeightUnitsTest {
    @Test fun cm_to_feet_inches_rounds() {
        assertEquals(5 to 10, HeightUnits.cmToFeetInches(178))
        assertEquals(6 to 0, HeightUnits.cmToFeetInches(183))   // 72.05 in -> 72 -> 6'0"
    }
    @Test fun feet_inches_to_cm_round_trips() {
        assertEquals(178, HeightUnits.feetInchesToCm(5, 10))
        assertEquals(183, HeightUnits.feetInchesToCm(6, 0))
    }
    @Test fun format_height() {
        assertEquals("178 cm", HeightUnits.formatHeight(178, useCm = true))
        assertEquals("5 ft 10 in", HeightUnits.formatHeight(178, useCm = false))
    }
    @Test fun bmi_and_category() {
        assertEquals(26.2, HeightUnits.bmi(83_000, 178), 0.05)   // 83 kg / 1.78m^2
        assertEquals("Underweight", HeightUnits.bmiCategory(18.4))
        assertEquals("Normal", HeightUnits.bmiCategory(18.5))
        assertEquals("Overweight", HeightUnits.bmiCategory(25.0))
        assertEquals("Obese", HeightUnits.bmiCategory(30.0))
    }
}
```

- [ ] **Step 2:** `./gradlew :app:testDebugUnitTest --tests "fi.okko.training_calculator.ui.common.HeightUnitsTest"` — FAIL (unresolved).
- [ ] **Step 3: HeightUnits** (pure object, `kotlin.math.roundToInt`):

```kotlin
object HeightUnits {
    const val CM_PER_INCH = 2.54

    fun cmToFeetInches(cm: Int): Pair<Int, Int> {
        val totalInches = (cm / CM_PER_INCH).roundToInt()
        return totalInches / 12 to totalInches % 12
    }

    fun feetInchesToCm(feet: Int, inches: Int): Int =
        ((feet * 12 + inches) * CM_PER_INCH).roundToInt()

    fun formatHeight(cm: Int, useCm: Boolean): String =
        if (useCm) "$cm cm" else cmToFeetInches(cm).let { (ft, inch) -> "$ft ft $inch in" }

    fun bmi(weightGrams: Long, heightCm: Int): Double {
        val meters = heightCm / 100.0
        return (weightGrams / 1000.0) / (meters * meters)
    }

    fun bmiCategory(bmi: Double): String = when {
        bmi < 18.5 -> "Underweight"
        bmi < 25.0 -> "Normal"
        bmi < 30.0 -> "Overweight"
        else -> "Obese"
    }
}
```

- [ ] **Step 4:** test passes.
- [ ] **Step 5: schema + repositories.** `TrainingDbHelper`: `DB_VERSION = 15`; new `createBodyMeasurementTables(db)` with the two CREATE TABLEs from the spec (`user_profile` id=1 CHECK; `blood_pressures` PK(date, slot), slot CHECK), called from `onCreate` and `if (oldVersion < 15)`. Repositories mirror `BodyWeightRepository.kt` exactly (upsert stamps `System.currentTimeMillis()`; `delete` records tombstone `SyncMeta.recordTombstone(db, SyncMeta.BLOOD_PRESSURE, "$dateKey|$slot")`; `applyRemote` strictly-newer guard; profile has **no** tombstone — `setHeightCm(null)` keeps the row with null height and a fresh stamp). BP `list()` ordering: `ORDER BY date, CASE slot WHEN 'morning' THEN 0 ELSE 1 END`. BP `upsert` validates: systolic/diastolic in 1..400, pulse null or 1..400, slot in ("morning","evening") — else return false.
- [ ] **Step 6:** `./gradlew assembleDebug` green. Commit: `Add user_profile and blood_pressures storage (DB v15)`.

### Task 5: App — sync plumbing (contract v3.2 + XML backup)

**Files:**
- Modify: `sync/SyncContract.kt` (DTOs after `SyncBodyWeightDto` :162; `SyncDataset` :168; `toJson` body_weights block :366; parse :564 + result :572), `sync/RestApiSyncService.kt` (constructor deps :78 area; gather :403; apply :477; tombstone-apply branch :709; counters like `importedBodyWeights`/`uploadedBodyWeights` — add BP+profile equivalents), `sync/XmlBackupService.kt` (import branch :201; table lists :382/:406/:425 + a blood_pressures/user_profile convertTypes branch), `MainActivity.kt` (:102 area — pass new repositories to the sync service), `AppViewModelFactory.kt` if it constructs RestApiSyncService.

**Interfaces produced:** `SyncProfileDto(heightCm: Int?, updatedAt: Long)`, `SyncBloodPressureDto(date: String, slot: String, systolic: Int, diastolic: Int, pulse: Int?, updatedAt: Long)`, `SyncDataset.profile: SyncProfileDto?`, `SyncDataset.bloodPressures: List<SyncBloodPressureDto>`.

- [ ] **Step 1: SyncContract.** DTOs + dataset fields. JSON out:

```kotlin
    profile?.let { p ->
        put("profile", JSONObject().apply {
            put("height_cm", p.heightCm ?: JSONObject.NULL)
            put("updated_at", p.updatedAt)
        })
    }
    put("blood_pressures", JSONArray().also { arr ->
        bloodPressures.forEach { b ->
            arr.put(JSONObject().apply {
                put("date", b.date); put("slot", b.slot)
                put("systolic", b.systolic); put("diastolic", b.diastolic)
                put("pulse", b.pulse ?: JSONObject.NULL)
                put("updated_at", b.updatedAt)
            })
        }
    })
```

Parse: `json.optJSONObject("profile")?.let { SyncProfileDto(heightCm = if (it.isNull("height_cm")) null else it.optInt("height_cm"), updatedAt = it.optLong("updated_at", 0)) }`; BP via `mapObjects` with `pulse = if (b.isNull("pulse")) null else b.optInt("pulse")`.
- [ ] **Step 2: RestApiSyncService.** Constructor gains `profileRepository: ProfileRepository? = null`, `bloodPressureRepository: BloodPressureRepository? = null` (nullable-with-default like `bodyWeightRepository` :78). Gather (at :403): profile from `profileRepository.getProfile()` → DTO; BP list → DTOs. Apply (at :477): BP mirrors body weights incl. `SyncMeta.isTombstonedAfter(db, SyncMeta.BLOOD_PRESSURE, "${b.date}|${b.slot}", b.updatedAt)`; profile: `remote.profile?.let { profileRepository.applyRemote(it.heightCm, it.updatedAt) }`. Tombstone-apply branch (:709):

```kotlin
                SyncMeta.BLOOD_PRESSURE -> {
                    val parts = t.key.split("|", limit = 2)
                    if (parts.size == 2) db.execSQL(
                        "DELETE FROM blood_pressures WHERE date = ? AND slot = ? AND updated_at < ?",
                        arrayOf<Any>(parts[0], parts[1], t.deletedAt)
                    )
                }
```

Add import/upload counters mirroring the body-weight ones so the sync summary stays truthful. Update every construction site of `RestApiSyncService` (MainActivity; any test fakes).
- [ ] **Step 3: XmlBackupService.** Add `"user_profile"` and `"blood_pressures"` to the export list (:382), import wipe list (:406), and convertTypes registry (:425); add an import branch at :201 mirroring `body_weights` (ints for systolic/diastolic/pulse/height_cm; same updated_at convention as body_weights — read that branch first and copy its handling).
- [ ] **Step 4:** `./gradlew assembleDebug :app:testDebugUnitTest` green (fix `SmbSyncServiceTest`/any fake if the constructor change breaks compilation). Commit: `Sync profile and blood pressures (contract v3.2) + XML backup`.

### Task 6: App — DisplayPrefs.useCm + Settings toggle

**Files:** Modify `settings/DisplayPrefs.kt`, `settings/SettingsViewModel.kt` (mirror `useKg` state/action), `settings/SettingsScreen.kt` (Units card :97–:111).

- [ ] Add `useCm()`/`setUseCm` (key `"height_unit_cm"`, default true) to DisplayPrefs; `useCm` to Settings uiState + `onHeightUnitChanged(useCm: Boolean)` action; below the kg|lb row add text `"Height is shown and entered in this unit."` + segmented cm | ft/in row (same `SingleChoiceSegmentedButtonRow` shape calls). Wire the callback through MainActivity's Settings composable.
- [ ] Build green. Commit: `Add height unit (cm | ft/in) display preference`.

### Task 7: App — BodyViewModel

**Files:** Create `body/BodyViewModel.kt`; Modify `AppViewModelFactory.kt`, `MainActivity.kt` (resolve VM), `stats/StatsViewModel.kt` (REMOVE weight: uiState fields :49–:53, constructor dep :63, load :88/:124, actions :174–:209), `stats/StatsScreen.kt` (remove `BodyWeightSection` call :108–:114 — the section composable itself MOVES in Task 8).

**Interfaces produced:** `BodyUiState(bodyWeights: List<BodyWeightEntry>, weightInput: String, weightInputError: String?, weightDateKey: String, useKg: Boolean, heightCm: Int?, heightCmInput: String, heightFeetInput: String, heightInchesInput: String, heightError: String?, useCm: Boolean, latestWeightGrams: Long?, bloodPressures: List<BloodPressureEntry>, bpDateKey: String, bpSlot: String, bpSystolicInput: String, bpDiastolicInput: String, bpPulseInput: String, bpError: String?)`; `BodyViewModel` actions: `refresh()`, weight trio moved verbatim from StatsViewModel (`onWeightInputChanged`, `onWeightDateSelected`, `saveBodyWeight`, `deleteBodyWeight`), `onHeightCmChanged/onHeightFeetChanged/onHeightInchesChanged/saveHeight()`, `onBpDateSelected(utcMillis)`, `onBpSlotChanged(slot)`, `onBpFieldChanged(...)`, `saveBloodPressure()`, `deleteBloodPressure(dateKey, slot)`.

- [ ] **Step 1:** `BodyViewModel(bodyWeightRepository, profileRepository, bloodPressureRepository, displayPrefs)`. `refresh()` loads all three + `useKg`/`useCm` and prefills height inputs from `heightCm` (`cmToFeetInches` for ft/in fields). `saveHeight()`: cm mode parses `heightCmInput` as Int in 50..272 (else `heightError = "Enter height in cm"`); ft/in mode parses feet 1..8 / inches 0..11 → `feetInchesToCm`. Blank cm input → `setHeightCm(null)` (clears). `bpSlot` default: `if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < 12) "morning" else "evening"`. `saveBloodPressure()` parses ints, `pulse = bpPulseInput.toIntOrNull()`, on repo-false sets `bpError = "Enter systolic and diastolic (e.g. 128 / 82)"`, on success clears inputs, keeps slot/date defaults fresh. All repo calls inside `viewModelScope.launch { withContext(Dispatchers.IO) { ... } }`.
- [ ] **Step 2:** Factory + MainActivity wiring: construct the two new repositories in `TrainingTrackerApp` next to `bodyWeightRepository` (:102 area), register `BodyViewModel` in `AppViewModelFactory`, resolve it in MainActivity. Strip weight from Stats VM/screen call sites (Stats composable :466 loses the four weight callbacks).
- [ ] **Step 3:** build green. Commit: `Add BodyViewModel; move weight state out of StatsViewModel`.

### Task 8: App — BodyScreen + navigation + Stats cleanup

**Files:** Create `body/BodyScreen.kt`; Modify `navigation/Route.kt` (`const val BODY = "body"`, remove `PHOTOS` after call sites are gone), `MainActivity.kt` (bottomBarDestinations :545, title map :555, remove `Route.PHOTOS` composable :486 + `onPhotosClick` :247 + AppTopBar camera icon :602–:630, add `Route.BODY` composable, `dataReloadVersion` watcher += `bodyViewModel.refresh()`), `stats/StatsScreen.kt` (delete `BodyWeightSection` + its date-picker/history internals :867 onward — moved), `photos/PhotosScreen.kt` (extract embeddable `PhotosContent`).

- [ ] **Step 1: PhotosScreen refactor.** Extract everything inside `PhotosScreen`'s scaffold body into `@Composable fun PhotosContent(uiState: PhotosUiState, onCaptureRequested/…all existing callbacks…)` in the same file; `PhotosScreen` becomes a thin wrapper (kept only if still referenced — otherwise delete it and `Route.PHOTOS`).
- [ ] **Step 2: BodyScreen.** Signature:

```kotlin
@Composable
fun BodyScreen(
    uiState: BodyUiState,
    onWeightInputChanged: (String) -> Unit, onWeightDateSelected: (Long) -> Unit,
    onSaveWeight: () -> Unit, onDeleteWeight: (String) -> Unit,
    onHeightCmChanged: (String) -> Unit, onHeightFeetChanged: (String) -> Unit,
    onHeightInchesChanged: (String) -> Unit, onSaveHeight: () -> Unit,
    onBpDateSelected: (Long) -> Unit, onBpSlotChanged: (String) -> Unit,
    onBpSystolicChanged: (String) -> Unit, onBpDiastolicChanged: (String) -> Unit,
    onBpPulseChanged: (String) -> Unit, onSaveBloodPressure: () -> Unit,
    onDeleteBloodPressure: (String, String) -> Unit,
    photosContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
)
```

`PrimaryTabRow` (Measurements | Photos, local `remember` index). Measurements = `LazyColumn` of Cards: **BMI** (`HeightUnits.bmi(latestWeightGrams, heightCm)` → "26.2 · Overweight", or the missing-data hint); **Weight** = `BodyWeightSection` moved verbatim from StatsScreen (adapt its `uiState: StatsUiState` param to `BodyUiState` — field names are identical); **Height** (unit-aware fields per `useCm`, current value caption via `formatHeight`, Save); **Blood pressure** (date row reusing the same `DatePickerDialog` pattern as the weight card, Morning|Evening segmented row, three `OutlinedTextField`s with number keyboard — pulse labeled "Pulse (optional)", Save enabled when systolic+diastolic non-blank, error text, two-line vico chart (`rememberCartesianChart` with two `lineSeries` — copy the weight chart's builder and add a second series; systolic `Color(0xFFE53935)`, diastolic `Color(0xFF1E88E5)`), history rows `"12.7.2026 · Morning — 128/82, pulse 65"` (formatter: split dateKey, capitalize slot, omit pulse when null) each with delete icon → confirm `AlertDialog` like the weight one). Photos tab = `photosContent()`.
- [ ] **Step 3: MainActivity.** `TopLevelDestination(Route.BODY, "Body", Icons.Filled.MonitorHeart)` appended (7 items); title map += `Route.BODY to "Body"`, remove PHOTOS entry; new composable:

```kotlin
composable(Route.BODY) {
    LaunchedEffect(Unit) { bodyViewModel.refresh(); photosViewModel.refresh() }
    BodyScreen(
        uiState = bodyViewModel.uiState, /* …callbacks… */
        photosContent = { PhotosContent(uiState = photosViewModel.uiState, /* existing callbacks + gallery cb from Task 9 */) }
    )
}
```

Remove the AppTopBar camera action (delete `onPhotosClick` param, icon block, `Route.PHOTOS` composable + Route constant). Add `bodyViewModel.refresh()` wherever `dataReloadVersion` currently fans out refreshes.
- [ ] **Step 4:** `./gradlew assembleDebug lint` green; fix stale imports in StatsScreen (vico stays — other charts use it; `WeightUnits`/`DateKeys` imports likely removable). Commit: `Add Body destination with measurements and embedded photos`.

### Task 9: App — gallery photo import with EXIF date

**Files:** Modify `photos/PhotoStorage.kt` (+`copyFromUri`), `photos/PhotosViewModel.kt` (+`onPhotoImported`), `photos/PhotosScreen.kt` (`PhotosContent` gains "Add from gallery" button + `PickVisualMedia` launcher), MainActivity call site.

- [ ] **Step 1: PhotoStorage.copyFromUri:**

```kotlin
    /** Copies picked content into local storage; returns null when the stream can't be opened. */
    fun copyFromUri(uri: Uri): File? {
        val dest = File(dir(), "import_${System.currentTimeMillis()}.jpg")
        return try {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { input.copyTo(it) }
                dest
            }
        } catch (_: Exception) {
            dest.delete(); null
        }
    }
```

- [ ] **Step 2: PhotosViewModel.onPhotoImported(uri: Uri):** copy → EXIF date → downscale → insert → upload (mirrors `onPhotoCaptured`; extract the shared insert+upload tail into a private `ingest(file: File, takenAtMillis: Long)`).

```kotlin
    private fun exifTakenAtMillis(file: File): Long? = try {
        val raw = androidx.exifinterface.media.ExifInterface(file.absolutePath)
            .getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL)
        raw?.take(10)?.split(":")?.takeIf { it.size == 3 }?.let { (y, m, d) ->
            java.util.Calendar.getInstance().apply {
                clear(); set(y.toInt(), m.toInt() - 1, d.toInt(), 12, 0, 0)
            }.timeInMillis
        }
    } catch (_: Exception) { null }
```

`takenAt = exifTakenAtMillis(file) ?: System.currentTimeMillis()` — EXIF read happens **before** `PhotoProcessor.downscaleJpeg` (re-encode drops metadata). Status message on null copy: `"Couldn't read the selected image."`.
- [ ] **Step 3: UI.** In `PhotosContent`, next to the capture button: `val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onPhotoPicked) }`; `OutlinedButton(onClick = { pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Add from gallery") }`; new `onPhotoPicked: (Uri) -> Unit` param wired to `photosViewModel::onPhotoImported`.
- [ ] **Step 4:** build green. Commit: `Import progress photos from the gallery with EXIF dates`.

### Task 10: App — full verification + merge

- [ ] `./gradlew assembleDebug :app:testDebugUnitTest lint` — all green (HeightUnitsTest + all pre-existing tests).
- [ ] Merge `feature/body-view` → `development`; re-run the three commands on the merge result. Keep the branch.

### Task 11: Webapp — height helper + sync mutations (branch `feature/measurements-page`)

**Files:**
- Create: `src/height.js`; Test: `src/__tests__/height.test.js`, extend `src/stores/__tests__/dataset` tests + `src/__tests__/charts.test.js`
- Modify: `src/sync/contract.js` (ENTITY :12 + empty doc :30 — add `blood_pressures: []`, `profile: null`), `src/stores/dataset.js` (mirror `upsertBodyWeight`/`deleteBodyWeight` :101–:106), `src/charts.js` (after `bodyWeightSeries` :116)

**Interfaces produced:** `height.js`: `cmToFeetInches(cm) -> {feet, inches}`, `feetInchesToCm(feet, inches) -> cm`, `formatHeight(cm, useCm)`, `bmi(grams, cm)`, `bmiCategory(bmi)`. `dataset.js` actions: `setProfileHeight(heightCm)`, `upsertBloodPressure(date, slot, systolic, diastolic, pulse)`, `deleteBloodPressure(date, slot)`. `charts.js`: `bloodPressureSeries(bloodPressures, sinceMs) -> {labels, systolic, diastolic}` (date asc, morning before evening, filtered by `Date.parse(date) >= sinceMs`; label `"2026-07-12 am"`/`"pm"`).

- [ ] **Step 1:** failing Vitest for all three modules (mirror `photos.test.js`/existing dataset tests style; BP series test: two dates × two slots + one filtered-out old date → labels order `['07-11 pm','07-12 am','07-12 pm']`-style, systolic/diastolic arrays aligned; dataset test: upsert stamps `updated_at`, same-key upsert replaces, delete removes + records `{entity:'blood_pressure', key:'2026-07-12|morning'}` tombstone; profile: `setProfileHeight(178)` → `data.profile.height_cm === 178` with stamp, `setProfileHeight(null)` keeps object with null).
- [ ] **Step 2:** run — FAIL. Implement (`upsertStamped` matcher `(b) => b.date === date && b.slot === slot`; follow whatever push/dirty call `upsertBodyWeight` makes). `npx vitest run` green.
- [ ] **Step 3:** Commit: `Add height helpers and profile/blood-pressure dataset mutations`.

### Task 12: Webapp — Measurements page + cleanup + deploy + merge

**Files:** Create `src/pages/MeasurementsPage.vue`; Modify `src/router.js` (+`{ path: 'measurements', component: () => import('./pages/MeasurementsPage.vue') }`), `src/layouts/` main layout (drawer item "Measurements", icon `monitor_heart`, above Photos), `src/pages/StatsPage.vue` (remove the Body weight card template :12–:35-ish + its script block :195 onward — move to MeasurementsPage).

- [ ] **Step 1: MeasurementsPage.vue** — three cards:
  1. **Body weight**: template+script moved from StatsPage (imports from `../weight`, `bodyWeightSeries`, `tc_weight_unit` toggle — all as-is).
  2. **Height & BMI**: `q-btn-toggle` cm|ft/in persisted to `localStorage tc_height_unit`; cm mode one `q-input`, ft/in mode two; Save → `dataset.setProfileHeight(cm)`; BMI line `26.2 · Overweight` from latest weight + height via `bmi`/`bmiCategory`, hint when either missing.
  3. **Blood pressure**: date `q-input type="date"` (default today) + `q-btn-toggle` Morning|Evening (default by `new Date().getHours() < 12`) + three numeric `q-input`s (pulse optional) + Save → `upsertBloodPressure`; `v-chart` from `bloodPressureSeries` (two line series, sys red `#E53935` / dia blue `#1E88E5`) when ≥ 2 readings; history `q-expansion-item` rows `"2026-07-12 · Morning — 128/82, pulse 65"` with delete btn + `$q.dialog` confirm → `deleteBloodPressure`.
- [ ] **Step 2:** StatsPage weight card removed (drop now-unused imports); router + drawer wired.
- [ ] **Step 3:** `npx vitest run` green; `npm run build`; deploy: `rm -rf ../training-calculator-backup/webapp-dist/* && cp -r dist/spa/* ../training-calculator-backup/webapp-dist/`. Commit webapp changes (`Add Measurements page (weight, height, BMI, blood pressure)`), commit the deployed `webapp-dist` in the backend repo on its `development` branch (`Deploy webapp with Measurements page`).
- [ ] **Step 4:** merge `feature/measurements-page` → `development`, re-run vitest. Keep branch.
