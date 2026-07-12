# Height, BMI & Body Tab — Design

Date: 2026-07-12
Repos: app (this repo), backend `../training-calculator-backup`, webapp `../training-calculator-web`

## Goal

Track the user's height as a single current value (stored in **cm**), show it and a computed **BMI** in a new **Body** tab on the Stats screen alongside the existing weight tracking, with a per-device cm | ft/in display unit toggle. Height syncs across devices via the existing dataset sync.

## Decisions (user-approved)

- Height is a **single current value**, not dated history. Stored as integer centimetres.
- Display/input unit is per-device: **cm** or **feet + inches** (two integer fields in ft/in mode). Default cm.
- BMI = latest body weight (kg) / (height in m)², shown with WHO category.
- The existing weight input/chart/history moves from above the Stats tabs into the new Body tab.
- Full webapp parity (height input + BMI on StatsPage).

## App

### Storage — DB v14 → 15

New single-row table:

```sql
CREATE TABLE user_profile (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    height_cm INTEGER,            -- NULL = not set
    updated_at INTEGER NOT NULL DEFAULT 0
);
```

`onUpgrade` branch `if (oldVersion < 15)` creates it. `SettingsDataService` local-reset wipes it.

### ProfileRepository (new, small)

- `getProfile(): Profile?` → `Profile(heightCm: Int?, updatedAtMillis: Long)`
- `setHeightCm(heightCm: Int?)` — upsert row id=1, stamps `updated_at = now`.
- `applyRemote(heightCm: Int?, updatedAtMillis: Long)` — strict LWW: apply only if remote `updated_at` strictly newer than local (missing local row counts as 0).
- `exportProfile(): Profile?` — for sync gather; null when no row / `updated_at == 0`.

### HeightUnits (new, `ui/common/`, pure — JVM-testable)

- `CM_PER_INCH = 2.54`
- `cmToFeetInches(cm: Int): Pair<Int, Int>` — total inches = round(cm / 2.54), ft = total / 12, in = total % 12.
- `feetInchesToCm(feet: Int, inches: Int): Int` — round((feet*12 + inches) * 2.54).
- `formatHeight(cm: Int, useCm: Boolean): String` — `"178 cm"` / `"5 ft 10 in"`.
- `bmi(weightGrams: Long, heightCm: Int): Double` — kg / m². Callers format to one decimal.
- `bmiCategory(bmi: Double): String` — `< 18.5` Underweight, `< 25` Normal, `< 30` Overweight, else Obese.

### Settings

`DisplayPrefs` gains `useCm(): Boolean` (default true) + `setUseCm(...)` (key `height_unit_cm`). Settings screen gets a "Height unit" cm | ft/in segmented row directly under the weight-unit row, same style.

### Stats screen — Body tab

- `StatsTab` gains `BODY`; tab row becomes Workouts | Moves | HIIT | Run | **Body** (fixed `PrimaryTabRow`, short label).
- The "no statistics yet" early-return currently hides the whole tab row; that check moves into the workout-related tab contents so Body is reachable with zero workouts.
- Body tab content (LazyColumn of `SectionCard`s):
  1. **BMI card** — value to one decimal + category. When weight or height missing: hint "Add weight and height to see BMI."
  2. **Height card** — unit-aware input (one cm field, or ft + in fields) prefilled from current value + Save button. Saving stores cm, re-renders BMI.
  3. **Weight section** — the existing `BodyWeightSection` (input + date picker + vico chart + history with delete) moved here unchanged.
- `StatsViewModel`: height input state, `saveHeight()`, profile loaded in `refresh()`. No cross-screen version counter needed (height is only shown on Stats; sync pull already triggers `dataReloadVersion` refresh).

### XML backup

Export a `<profile height_cm="..."/>` element (omitted when unset). Import is full-overwrite like all other tables: XML with no profile element clears the row. `updated_at` handling mirrors the body_weights convention already in `XmlBackupService`.

### Sync client

`RestApiSyncService` gathers `profile` into the dataset doc and applies the server copy via `ProfileRepository.applyRemote`.

## Sync contract — v3.1 → v3.2 (additive)

Dataset document gains one optional object:

```json
"profile": { "height_cm": 178, "updated_at": 1783900000000 }
```

- `height_cm` may be null (height cleared). `updated_at` epoch ms, required.
- Merge rule: strictly newer `updated_at` wins (same as every other entity). Absent `profile` = no change.
- No tombstones — clearing is a null value with a newer timestamp.

## Backend

- Migration `0008_user_profiles.sql`:

```sql
CREATE TABLE user_profiles (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    height_cm INT,
    updated_at BIGINT NOT NULL
);
```

- `model.Profile { HeightCm *int, UpdatedAt int64 }`; dataset save upserts with strict-LWW guard; dataset load includes `profile` when the row exists. User deletion cascades.
- Contract test: round-trip, older-loses, newer-wins, null-clears.
- README contract section bumped to v3.2.

## Webapp

- `dataset.js`: profile read helper + `setProfileHeight(heightCm)` stamping `Date.now()`, included in the uploaded doc.
- StatsPage: height input + BMI (value + category) in the measurements/weight card area; cm | ft/in toggle persisted as `localStorage tc_height_unit` (same pattern as `tc_weight_unit`).
- Vitest: dataset profile mutation + a heightUnits/bmi helper test (shared `src/height.js` with the same conversion/BMI/category functions).
- AdminUserDataPage unchanged.

## Testing

- App JVM: `HeightUnitsTest` — cm↔ft/in round-trips (edge: 30 cm, 182 cm, inch-rollover like 183 cm → 6 ft 0 in), BMI math, categories.
- Backend: contract test as above (testcontainers).
- Webapp: Vitest for `height.js` + dataset profile LWW-stamp behavior.
- Manual on device: toggle units, save height, BMI updates, sync to server, webapp shows same height.

## Out of scope

- Height history/chart, BMI trends, admin-page height display, imperial weight-stones.
