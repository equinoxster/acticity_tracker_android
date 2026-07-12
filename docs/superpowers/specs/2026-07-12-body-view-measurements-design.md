# Body View — Measurements (Weight, Height, BMI, Blood Pressure) & Photos — Design

Date: 2026-07-12
Repos: app (this repo), backend `../training-calculator-backup`, webapp `../training-calculator-web`
Supersedes: the height-only spec (`2026-07-12-height-bmi-measurements-design.md`, removed).

## Goal

A dedicated **Body** destination in the app's bottom ribbon holding all body measurements — weight (moved from Stats), height + BMI, and new **blood pressure** tracking (morning/evening per day) — plus the progress-photo grid (moved from its own top-bar-launched screen). Webapp gets a matching **Measurements** page. Everything syncs via the existing dataset mechanism.

## Decisions (user-approved)

- Blood pressure reading = date + slot (**morning | evening**) + systolic + diastolic + **optional pulse**. One reading per slot per day; re-saving a slot overwrites it.
- Body view uses **sub-tabs: Measurements | Photos**.
- Top-bar camera icon and the standalone Photos route are **removed**; photos live only in Body → Photos.
- Photos can also be **picked from the phone's gallery** (not just captured). Picked photos are dated from **EXIF `DateTimeOriginal` when present, else today**.
- Webapp gets a new **Measurements page** in the drawer; its Stats page drops the weight card. Webapp Photos page stays separate.
- Height: single current value in integer **cm**; per-device cm | ft/in display toggle; BMI = latest weight (kg) / (height m)² with WHO category (< 18.5 Underweight, < 25 Normal, < 30 Overweight, else Obese).

## App

### Navigation

- `Route.BODY = "body"`; bottom bar becomes Workout | Templates | Moves | History | Stats | **Body** (icon from the icon set already in use, e.g. `MonitorHeart`).
- `MainActivity`: remove the top-bar `PhotoCamera` action and the `Route.PHOTOS` composable; add `Route.BODY` with the usual `LaunchedEffect(Unit)` refresh (refreshes `BodyViewModel` and `PhotosViewModel`, and runs `retryPending()` for queued photo uploads).
- `MainActivity` `LaunchedEffect` watchers: `dataReloadVersion` (sync pull / XML import / reset) now also refreshes `BodyViewModel`.

### BodyScreen

`PrimaryTabRow` with two sub-tabs:

1. **Measurements** — LazyColumn of cards:
   - **BMI card**: value to one decimal + category; hint "Add weight and height to see BMI." when either is missing.
   - **Weight card**: the existing `BodyWeightSection` (input + date picker + vico chart + history with delete confirm) moved verbatim from `StatsScreen`.
   - **Height card**: unit-aware input (single cm field, or ft + in integer fields) prefilled from current value + Save.
   - **Blood pressure card**: date picker (default today) + Morning/Evening segmented row (preselected by wall clock: before 12:00 → Morning) + systolic / diastolic / pulse number fields (pulse optional) + Save (enabled when systolic and diastolic parse as positive integers); vico chart with two lines (systolic, diastolic) over readings ordered by date then slot (morning before evening); history list ("12.7.2026 · Morning — 128/82, pulse 65") with per-row delete + confirm dialog.
2. **Photos** — the existing photo grid content (camera capture, month groups, fullscreen viewer, delete). `PhotosScreen`'s body is refactored into an embeddable composable; `PhotosViewModel` reused, extended with `importFromGallery(uri)`.
   - New **"Add from gallery"** action beside the capture button, using the androidx Photo Picker (`ActivityResultContracts.PickVisualMedia`, image-only — no storage permission; androidx falls back to the system picker on pre-picker devices, minSdk 24 covered).
   - Import pipeline: read EXIF `DateTimeOriginal` from the picked content for `taken_at` (date at 12:00 local, the webapp's convention; fall back to now), then run the existing `PhotoProcessor` (downscale to 2048 px, EXIF-rotate, JPEG q85) into local storage as a pending-upload row — from there the normal upload/sync/delete flow applies unchanged.

### ViewModel changes

- New `BodyViewModel` (+ `AppViewModelFactory`/`MainActivity` wiring): owns weight input state (moved from `StatsViewModel`), height input state, BP input state, and the lists/latest values needed for BMI. Repository calls via `viewModelScope.launch { withContext(Dispatchers.IO) { ... } }` as everywhere else.
- `StatsViewModel`/`StatsScreen`: weight state, callbacks, and `BodyWeightSection` removed; Stats tabs stay Workouts | Moves | HIIT | Run.

### Storage — DB v14 → 15 (one bump, two tables)

```sql
CREATE TABLE user_profile (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    height_cm INTEGER,            -- NULL = not set
    updated_at INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE blood_pressures (
    date TEXT NOT NULL,           -- yyyy-MM-dd, same convention as body_weights
    slot TEXT NOT NULL CHECK (slot IN ('morning','evening')),
    systolic INTEGER NOT NULL,
    diastolic INTEGER NOT NULL,
    pulse INTEGER,                -- NULL = not entered
    updated_at INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (date, slot)
);
```

`onUpgrade` branch `if (oldVersion < 15)` creates both. `SettingsDataService` local-reset wipes both.

### Repositories (new, mirroring `BodyWeightRepository`)

- `ProfileRepository`: `getProfile(): Profile?` (`heightCm: Int?`, `updatedAtMillis`), `setHeightCm(Int?)` (upsert id=1, stamps now), `applyRemote(heightCm, updatedAt)` strict LWW, `exportProfile()`.
- `BloodPressureRepository`: `upsert(date, slot, systolic, diastolic, pulse?)` stamps now; `getAll()` ordered date asc, morning before evening; `delete(date, slot)` removes row + writes tombstone (entity `blood_pressure`, key `"date|slot"`); `applyRemote(...)` strict LWW honoring tombstones; `exportAll()`.

### Units & BMI helpers (`ui/common/HeightUnits.kt`, pure, JVM-tested)

- `CM_PER_INCH = 2.54`; `cmToFeetInches(cm)` (total inches = round(cm/2.54), ft = /12, in = %12); `feetInchesToCm(ft, in)` = round((ft*12+in)*2.54); `formatHeight(cm, useCm)`.
- `bmi(weightGrams, heightCm): Double`; `bmiCategory(bmi): String`.
- `DisplayPrefs.useCm()` (default true, key `height_unit_cm`) + Settings screen "Height unit" cm | ft/in segmented row under the weight-unit row.

### XML backup & sync client

- `XmlBackupService`: export `<profile height_cm="..."/>` (omitted when unset) and a `blood_pressures` list; import is full-overwrite like all tables; `updated_at` follows the existing body_weights convention.
- `RestApiSyncService`: gathers `profile` + `blood_pressures` into the dataset doc; applies server copies via the repositories' `applyRemote`; delete flows emit tombstones like body weights.

## Sync contract — v3.1 → v3.2 (additive)

```json
"profile": { "height_cm": 178, "updated_at": 1783900000000 },
"blood_pressures": [
  { "date": "2026-07-12", "slot": "morning", "systolic": 128,
    "diastolic": 82, "pulse": 65, "updated_at": 1783900000000 }
]
```

- `profile`: optional object; `height_cm` nullable (null = cleared); strictly newer `updated_at` wins; no tombstone.
- `blood_pressures`: optional array; `pulse` nullable; strict LWW per (date, slot); tombstone entity `blood_pressure`, key `"date|slot"` (e.g. `"2026-07-12|morning"`).
- Absent field = no change (v3.1 additive convention).

## Backend

- Migration `0008_user_profiles.sql`: `user_profiles(user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, height_cm INT, updated_at BIGINT NOT NULL)`.
- Migration `0009_blood_pressures.sql`: `blood_pressures(user_id BIGINT REFERENCES users(id) ON DELETE CASCADE, date TEXT NOT NULL, slot TEXT NOT NULL, systolic INT NOT NULL, diastolic INT NOT NULL, pulse INT, updated_at BIGINT NOT NULL, PRIMARY KEY (user_id, date, slot))`.
- `model.Profile { HeightCm *int, UpdatedAt int64 }`, `model.BloodPressure { Date, Slot string, Systolic, Diastolic int, Pulse *int, UpdatedAt int64 }`.
- Dataset save: strict-LWW upserts for both; tombstone `case "blood_pressure"` splits key on `"|"`. Dataset load includes both.
- Contract tests: profile round-trip/older-loses/null-clears; BP round-trip/LWW/tombstone. README contract section → v3.2.

## Webapp

- Router + drawer: `/measurements` "Measurements" page.
- `MeasurementsPage.vue`: weight card moved from `StatsPage` (chart + input + history, kg|lb toggle `tc_weight_unit`); height + BMI card (cm|ft-in toggle `tc_height_unit`); blood pressure card (date input, Morning/Evening toggle, sys/dia/pulse inputs + save, vue-echarts systolic/diastolic chart, history list with `$q.dialog` delete confirm).
- `StatsPage`: weight card removed.
- `src/height.js`: cm↔ft/in + `bmi` + `bmiCategory` (mirrors app helper).
- `dataset.js`: `setProfileHeight(heightCm)`, `upsertBloodPressure(...)`, `deleteBloodPressure(date, slot)` (tombstone) — all stamping `Date.now()`. `contract.js`: `ENTITY.BLOOD_PRESSURE = 'blood_pressure'`. `charts.js`: `bloodPressureSeries(readings)` → systolic + diastolic series in date+slot order.
- Vitest: `height.js`, dataset profile/BP mutations + tombstones, `bloodPressureSeries`.

## Testing

- App JVM: `HeightUnitsTest` (round-trips incl. inch rollover 183 cm → 6 ft 0 in, BMI math, categories).
- Backend: contract tests above (testcontainers).
- Webapp: Vitest suites above; production build deployed to `../training-calculator-backup/webapp-dist/`.
- Manual on device: save morning + evening readings same day, overwrite a slot, delete one, sync both directions, webapp Measurements shows the same data; photos reachable via Body → Photos, capture + delete still work; pick an old gallery photo → it lands at its EXIF date and uploads; Stats no longer shows weight.

## Out of scope

- Height/BMI history charts, BP reminders/notifications, pulse-only readings, medication notes, admin-page measurements display, more than two slots per day.
